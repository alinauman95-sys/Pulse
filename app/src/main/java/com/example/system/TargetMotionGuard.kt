package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Base64
import androidx.core.content.ContextCompat
import com.example.model.CameraLensOption
import com.example.model.GuardSensitivity
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lightweight on-device Camera2 motion detector for PulseLink Target Guard Mode.
 * Samples luminance at ~700ms intervals over a 32x24 grid and sends a compressed JPEG alert
 * with a 20-second cooldown whenever significant motion occurs.
 */
class TargetMotionGuard(
    private val context: Context,
    private val onMotionDetected: (scorePct: Int, lens: CameraLensOption, base64Jpeg: String?, sirenEnabled: Boolean) -> Unit,
    private val onGuardStatusChanged: (armed: Boolean, lens: CameraLensOption, message: String) -> Unit,
    private val onMotionClipBurst: ((clipId: String, frameIndex: Int, totalFrames: Int, lens: CameraLensOption, jpegBytes: ByteArray) -> Unit)? = null
) {
    private val active = AtomicBoolean(false)
    private val lock = Any()

    private var currentLens: CameraLensOption = CameraLensOption.BACK
    private var currentSensitivity: GuardSensitivity = GuardSensitivity.MEDIUM
    private var currentSirenEnabled: Boolean = false
    private var currentNightFlash: Boolean = false
    private var torchEnabled: Boolean = false
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var imageReader: ImageReader? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: android.view.Surface? = null

    val isArmed: Boolean
        get() = active.get()

    @SuppressLint("MissingPermission")
    fun start(
        lens: CameraLensOption,
        sensitivity: GuardSensitivity = GuardSensitivity.MEDIUM,
        sirenEnabled: Boolean = false,
        nightFlash: Boolean = false
    ): Pair<Boolean, String> {
        synchronized(lock) {
            stopLocked(emitStatus = false, reason = "")
            currentLens = lens
            currentSensitivity = sensitivity
            currentSirenEnabled = sirenEnabled
            currentNightFlash = nightFlash

            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                val msg = "Camera permission denied on Target device"
                onGuardStatusChanged(false, lens, msg)
                return false to msg
            }

            val camManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            if (camManager == null) {
                val msg = "CameraManager unavailable"
                onGuardStatusChanged(false, lens, msg)
                return false to msg
            }

            val desiredFacing = if (lens == CameraLensOption.FRONT) {
                CameraCharacteristics.LENS_FACING_FRONT
            } else {
                CameraCharacteristics.LENS_FACING_BACK
            }
            val camId = camManager.cameraIdList.firstOrNull { id ->
                camManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == desiredFacing
            } ?: camManager.cameraIdList.firstOrNull()

            if (camId == null) {
                val msg = "No camera hardware found"
                onGuardStatusChanged(false, lens, msg)
                return false to msg
            }

            val sensorOrientation = runCatching {
                camManager.getCameraCharacteristics(camId).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            }.getOrDefault(0)

            active.set(true)
            val thread = HandlerThread("PulseMotionGuard").apply { start() }
            cameraThread = thread
            val handler = Handler(thread.looper)
            cameraHandler = handler

            val reader = ImageReader.newInstance(320, 240, ImageFormat.YUV_420_888, 2)
            imageReader = reader

            var lastSampleMs = 0L
            var lastAlertMs = 0L
            var warmupFrames = 0
            var prevGrid: IntArray? = null
            var flashCapturePending = false
            var flashPulseStartMs = 0L
            var pendingScorePct = 0
            var activeBurstClipId = ""
            var burstRemaining = 0
            var burstNextIndex = 0
            var lastBurstFrameMs = 0L

            reader.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    if (!active.get()) return@setOnImageAvailableListener
                    val now = SystemClock.elapsedRealtime()

                    if (burstRemaining > 0 && now - lastBurstFrameMs >= BURST_INTERVAL_MS) {
                        lastBurstFrameMs = now
                        val frameBytes = encodeYuvToJpeg(image, 58, sensorOrientation)
                        val frameIdx = burstNextIndex
                        burstNextIndex++
                        burstRemaining--
                        if (frameBytes != null) {
                            onMotionClipBurst?.invoke(
                                activeBurstClipId,
                                frameIdx,
                                BURST_TOTAL_FRAMES,
                                lens,
                                frameBytes
                            )
                        }
                        if (burstRemaining == 0) {
                            lastSampleMs = now
                        }
                        return@setOnImageAvailableListener
                    }

                    if (flashCapturePending) {
                        if (now - flashPulseStartMs < FLASH_SETTLE_MS) return@setOnImageAvailableListener
                        flashCapturePending = false
                        lastAlertMs = now
                        lastSampleMs = now
                        val jpegBytes = encodeYuvToJpeg(image, 68, sensorOrientation)
                        val b64 = jpegBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                        synchronized(lock) {
                            applyFlashModeLocked(torchEnabled && lens == CameraLensOption.BACK)
                        }
                        prevGrid = sampleLumaGrid(image, GRID_W, GRID_H)
                        onMotionDetected(pendingScorePct, lens, b64, sirenEnabled)
                        if (jpegBytes != null && onMotionClipBurst != null) {
                            activeBurstClipId = "mc_${System.currentTimeMillis()}"
                            onMotionClipBurst.invoke(activeBurstClipId, 0, BURST_TOTAL_FRAMES, lens, jpegBytes)
                            burstRemaining = BURST_TOTAL_FRAMES - 1
                            burstNextIndex = 1
                            lastBurstFrameMs = now
                        }
                        return@setOnImageAvailableListener
                    }

                    if (now - lastSampleMs < SAMPLE_INTERVAL_MS) return@setOnImageAvailableListener
                    lastSampleMs = now

                    val grid = sampleLumaGrid(image, GRID_W, GRID_H) ?: return@setOnImageAvailableListener
                    val baseline = prevGrid
                    prevGrid = grid

                    if (baseline == null || warmupFrames < 2) {
                        warmupFrames++
                        return@setOnImageAvailableListener
                    }

                    val scorePct = computeMotionScorePct(baseline, grid, sensitivity.pixelDeltaThreshold)
                    if (scorePct >= sensitivity.motionPctThreshold && now - lastAlertMs >= ALERT_COOLDOWN_MS) {
                        val avgLuma = grid.average()
                        val shouldPulseFlash = nightFlash &&
                            lens == CameraLensOption.BACK &&
                            !torchEnabled &&
                            avgLuma < DARK_LUMA_THRESHOLD
                        if (shouldPulseFlash) {
                            val pulsed = synchronized(lock) { applyFlashModeLocked(true) }
                            if (pulsed) {
                                flashCapturePending = true
                                flashPulseStartMs = now
                                pendingScorePct = scorePct
                                return@setOnImageAvailableListener
                            }
                        }
                        lastAlertMs = now
                        val jpegBytes = encodeYuvToJpeg(image, 62, sensorOrientation)
                        val b64 = jpegBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                        onMotionDetected(scorePct, lens, b64, sirenEnabled)
                        if (jpegBytes != null && onMotionClipBurst != null) {
                            activeBurstClipId = "mc_${System.currentTimeMillis()}"
                            onMotionClipBurst.invoke(activeBurstClipId, 0, BURST_TOTAL_FRAMES, lens, jpegBytes)
                            burstRemaining = BURST_TOTAL_FRAMES - 1
                            burstNextIndex = 1
                            lastBurstFrameMs = now
                        }
                    }
                } finally {
                    image.close()
                }
            }, handler)

            try {
                camManager.openCamera(camId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        val surface = synchronized(lock) {
                            if (!active.get()) {
                                runCatching { camera.close() }
                                return
                            }
                            cameraDevice = camera
                            imageReader?.surface
                        } ?: return

                        @Suppress("DEPRECATION")
                        runCatching {
                            camera.createCaptureSession(
                                listOf(surface),
                                object : CameraCaptureSession.StateCallback() {
                                    override fun onConfigured(session: CameraCaptureSession) {
                                        val shouldRun = synchronized(lock) {
                                            if (!active.get() || cameraDevice !== camera) {
                                                runCatching { session.close() }
                                                false
                                            } else {
                                                captureSession = session
                                                previewSurface = surface
                                                true
                                            }
                                        }
                                        if (!shouldRun) return
                                        runCatching {
                                            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                                addTarget(surface)
                                                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                                                set(
                                                    CaptureRequest.FLASH_MODE,
                                                    if (torchEnabled && lens == CameraLensOption.BACK) {
                                                        CaptureRequest.FLASH_MODE_TORCH
                                                    } else {
                                                        CaptureRequest.FLASH_MODE_OFF
                                                    }
                                                )
                                            }.build()
                                            session.setRepeatingRequest(req, null, handler)
                                            val sirenTag = if (sirenEnabled) " • Siren" else ""
                                            val flashTag = if (nightFlash && lens == CameraLensOption.BACK) " • Flash" else ""
                                            onGuardStatusChanged(true, lens, "Motion Guard armed (${lens.label} • ${sensitivity.label}$sirenTag$flashTag)")
                                        }.onFailure { err ->
                                            failAndStopLocked("Guard camera preview error: ${err.localizedMessage}")
                                        }
                                    }

                                    override fun onConfigureFailed(session: CameraCaptureSession) {
                                        failAndStopLocked("Guard camera session configuration failed")
                                    }
                                },
                                handler
                            )
                        }.onFailure { err ->
                            failAndStopLocked("Unable to start guard session: ${err.localizedMessage}")
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        synchronized(lock) {
                            runCatching { camera.close() }
                            if (cameraDevice === camera) cameraDevice = null
                            if (active.get()) {
                                failAndStopLocked("Guard camera disconnected")
                            }
                        }
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        synchronized(lock) {
                            runCatching { camera.close() }
                            if (cameraDevice === camera) cameraDevice = null
                            if (active.get()) {
                                failAndStopLocked("Guard camera stopped (error $error)")
                            }
                        }
                    }
                }, handler)
            } catch (se: SecurityException) {
                val msg = "Background camera blocked by OS until Target app is foregrounded"
                stopLocked(emitStatus = false, reason = "")
                onGuardStatusChanged(false, lens, msg)
                return false to msg
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Unable to start Motion Guard"
                stopLocked(emitStatus = false, reason = "")
                onGuardStatusChanged(false, lens, msg)
                return false to msg
            }

            return true to "Motion Guard arming (${lens.label} • ${sensitivity.label})..."
        }
    }

    fun setTorchEnabled(enabled: Boolean): Boolean {
        synchronized(lock) {
            if (!active.get()) return false
            torchEnabled = enabled
            if (cameraDevice == null || captureSession == null || previewSurface == null) return true
            return applyFlashModeLocked(enabled && currentLens == CameraLensOption.BACK)
        }
    }

    private fun applyFlashModeLocked(flashOn: Boolean): Boolean {
        val cam = cameraDevice ?: return false
        val session = captureSession ?: return false
        val surface = previewSurface ?: return false
        val handler = cameraHandler ?: return false
        return runCatching {
            val req = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(
                    CaptureRequest.FLASH_MODE,
                    if (flashOn && currentLens == CameraLensOption.BACK) {
                        CaptureRequest.FLASH_MODE_TORCH
                    } else {
                        CaptureRequest.FLASH_MODE_OFF
                    }
                )
            }.build()
            session.setRepeatingRequest(req, null, handler)
            true
        }.getOrDefault(false)
    }

    fun stop(reason: String = "Motion Guard disarmed"): Pair<Boolean, String> {
        synchronized(lock) {
            return stopLocked(emitStatus = true, reason = reason)
        }
    }

    private fun failAndStopLocked(reason: String) {
        synchronized(lock) {
            val lens = currentLens
            stopLocked(emitStatus = false, reason = "")
            onGuardStatusChanged(false, lens, reason)
        }
    }

    private fun stopLocked(emitStatus: Boolean, reason: String): Pair<Boolean, String> {
        val wasActive = active.getAndSet(false)
        torchEnabled = false
        previewSurface = null
        runCatching { captureSession?.stopRepeating() }
        runCatching { captureSession?.close() }
        captureSession = null

        runCatching { cameraDevice?.close() }
        cameraDevice = null

        runCatching { imageReader?.close() }
        imageReader = null

        runCatching { cameraThread?.quitSafely() }
        cameraThread = null
        cameraHandler = null

        val msg = reason.ifBlank { "Motion Guard disarmed" }
        if (emitStatus && wasActive) {
            onGuardStatusChanged(false, currentLens, msg)
        }
        return true to msg
    }

    private fun sampleLumaGrid(image: Image, gridW: Int, gridH: Int): IntArray? {
        val yPlane = image.planes.getOrNull(0) ?: return null
        val buffer = yPlane.buffer
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        val width = image.width.coerceAtLeast(1)
        val height = image.height.coerceAtLeast(1)
        val grid = IntArray(gridW * gridH)
        var idx = 0
        for (gy in 0 until gridH) {
            val y = ((gy + 0.5f) * height / gridH).toInt().coerceIn(0, height - 1)
            val rowOffset = y * rowStride
            for (gx in 0 until gridW) {
                val x = ((gx + 0.5f) * width / gridW).toInt().coerceIn(0, width - 1)
                val offset = rowOffset + x * pixelStride
                val luma = if (offset in 0 until buffer.limit()) buffer.get(offset).toInt() and 0xFF else 0
                grid[idx++] = luma
            }
        }
        return grid
    }

    private fun computeMotionScorePct(prev: IntArray, curr: IntArray, pixelDeltaThreshold: Int): Int {
        if (prev.size != curr.size || prev.isEmpty()) return 0
        var changedCells = 0
        var totalDelta = 0L
        for (i in prev.indices) {
            val diff = abs(curr[i] - prev[i])
            totalDelta += diff
            if (diff >= pixelDeltaThreshold) {
                changedCells++
            }
        }
        val changedPct = (changedCells * 100f) / prev.size
        val avgDelta = totalDelta.toFloat() / prev.size
        return maxOf(changedPct.roundToInt(), (avgDelta * 2f).roundToInt()).coerceIn(0, 100)
    }

    private fun encodeYuvToJpeg(image: Image, quality: Int, sensorOrientation: Int): ByteArray? {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val uvSize = width * height / 4
        val nv21 = ByteArray(ySize + uvSize * 2)

        val yPlane = image.planes.getOrNull(0) ?: return null
        val uPlane = image.planes.getOrNull(1) ?: return null
        val vPlane = image.planes.getOrNull(2) ?: return null

        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        var pos = 0
        for (row in 0 until height) {
            val rowOffset = row * yRowStride
            for (col in 0 until width) {
                val off = rowOffset + col * yPixelStride
                nv21[pos++] = if (off in 0 until yBuffer.limit()) yBuffer.get(off) else 0
            }
        }
        val chromaH = height / 2
        val chromaW = width / 2
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride
        for (row in 0 until chromaH) {
            for (col in 0 until chromaW) {
                val vIdx = row * vRowStride + col * vPixelStride
                val uIdx = row * uRowStride + col * uPixelStride
                nv21[pos++] = if (vIdx in 0 until vBuffer.limit()) vBuffer.get(vIdx) else 128.toByte()
                nv21[pos++] = if (uIdx in 0 until uBuffer.limit()) uBuffer.get(uIdx) else 128.toByte()
            }
        }

        val rawJpeg = ByteArrayOutputStream().use { out ->
            val yuv = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            if (!yuv.compressToJpeg(Rect(0, 0, width, height), quality, out)) return null
            out.toByteArray()
        }

        val rotation = ((sensorOrientation % 360) + 360) % 360
        if (rotation == 0) return rawJpeg

        val bmp = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size) ?: return rawJpeg
        var rotated: Bitmap? = null
        return try {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            ByteArrayOutputStream().use { out ->
                rotated.compress(Bitmap.CompressFormat.JPEG, quality, out)
                out.toByteArray()
            }
        } finally {
            if (rotated != null && rotated !== bmp) rotated.recycle()
            bmp.recycle()
        }
    }

    private companion object {
        const val SAMPLE_INTERVAL_MS = 700L
        const val ALERT_COOLDOWN_MS = 20_000L
        const val FLASH_SETTLE_MS = 280L
        const val BURST_INTERVAL_MS = 450L
        const val BURST_TOTAL_FRAMES = 4
        const val DARK_LUMA_THRESHOLD = 48.0
        const val GRID_W = 32
        const val GRID_H = 24
    }
}
