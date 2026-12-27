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
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Base64
import androidx.core.content.ContextCompat
import com.example.model.CameraLensOption
import com.example.model.RemoteStreamStatus
import com.example.model.StreamAudioState
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.mqtt.G711UlawCodec
import com.example.mqtt.LiveAudioNoiseReducer
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Streams live Camera2 preview frames (JPEG) + optional AudioRecord microphone audio (G.711 mu-law)
 * inside RemoteTargetService with automatic hardware cleanup on stop, error, or service shutdown.
 */
class TargetLiveStreamer(
    private val context: Context,
    private val onVideoFrame: (seq: Long, lens: CameraLensOption, quality: StreamQuality, base64Jpeg: String) -> Unit,
    private val onAudioChunk: (seq: Long, sampleRateHz: Int, base64Ulaw: String) -> Unit,
    private val onStatusChanged: (RemoteStreamStatus) -> Unit
) {
    private val active = AtomicBoolean(false)
    private val videoSeq = AtomicLong(0L)
    private val audioSeq = AtomicLong(0L)
    private val lock = Any()

    private var currentLens: CameraLensOption = CameraLensOption.BACK
    private var currentQuality: StreamQuality = StreamQuality.LOW
    private var currentAudioState: StreamAudioState = StreamAudioState.IDLE
    private var currentAutoStopMin: Int = 5
    private var currentZoomRatio: Float = 1.0f
    private var maxZoomRatio: Float = 3.0f
    private var minZoomRatio: Float = 1.0f
    private var activeArraySize: Rect? = null

    @Volatile
    private var torchEnabled: Boolean = false

    @Volatile
    private var noiseCancellationEnabled: Boolean = true

    @Volatile
    private var dynamicFrameIntervalMs: Long = 0L

    @Volatile
    private var micDuckedUntilMs: Long = 0L

    fun setDynamicFrameIntervalMs(intervalMs: Long) {
        dynamicFrameIntervalMs = if (intervalMs <= 0L) 0L else intervalMs.coerceIn(100L, 1200L)
    }

    fun duckMicBriefly(durationMs: Long = 1800L) {
        val target = SystemClock.elapsedRealtime() + durationMs.coerceIn(400L, 5000L)
        if (target > micDuckedUntilMs) {
            micDuckedUntilMs = target
        }
    }

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var imageReader: ImageReader? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: android.view.Surface? = null

    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null
    private var audioEffects: AudioNoiseEffectsHelper? = null
    private var noiseReducer: LiveAudioNoiseReducer? = null

    val isStreaming: Boolean
        get() = active.get()

    @SuppressLint("MissingPermission")
    fun start(
        lens: CameraLensOption,
        quality: StreamQuality,
        includeAudio: Boolean,
        autoStopMin: Int = 5,
        initialTorch: Boolean = false,
        initialZoom: Float = 1.0f,
        noiseCancellation: Boolean = true
    ): RemoteStreamStatus {
        synchronized(lock) {
            stopLocked(emitStoppedStatus = false, reason = "")

            currentLens = lens
            currentQuality = quality
            currentAutoStopMin = autoStopMin.coerceIn(0, 60)
            torchEnabled = initialTorch && lens == CameraLensOption.BACK
            noiseCancellationEnabled = noiseCancellation
            videoSeq.set(0L)
            audioSeq.set(0L)

            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                val denied = RemoteStreamStatus(
                    videoState = StreamVideoState.ERROR,
                    audioState = StreamAudioState.STOPPED,
                    lens = lens,
                    quality = quality,
                    message = "Camera permission denied on Target device",
                    autoStopMin = currentAutoStopMin,
                    noiseCancellation = noiseCancellationEnabled
                )
                onStatusChanged(denied)
                return denied
            }

            val camManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            if (camManager == null) {
                val err = RemoteStreamStatus(
                    videoState = StreamVideoState.ERROR,
                    audioState = StreamAudioState.STOPPED,
                    lens = lens,
                    quality = quality,
                    message = "CameraManager unavailable on Target device"
                )
                onStatusChanged(err)
                return err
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
                val noCam = RemoteStreamStatus(
                    videoState = StreamVideoState.ERROR,
                    audioState = StreamAudioState.STOPPED,
                    lens = lens,
                    quality = quality,
                    message = "No camera hardware found on Target device"
                )
                onStatusChanged(noCam)
                return noCam
            }

            val chars = runCatching { camManager.getCameraCharacteristics(camId) }.getOrNull()
            val sensorOrientation = chars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            activeArraySize = chars?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val range = chars?.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                minZoomRatio = range?.lower ?: 1.0f
                maxZoomRatio = (range?.upper ?: 3.0f).coerceAtLeast(minZoomRatio)
            } else {
                minZoomRatio = 1.0f
                maxZoomRatio = (chars?.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f)
                    .coerceAtLeast(1.0f)
            }
            currentZoomRatio = initialZoom.coerceIn(minZoomRatio, minOf(3.0f, maxZoomRatio))

            active.set(true)

            currentAudioState = startAudioPipelineLocked(includeAudio, quality.audioSampleRateHz)

            val ncNote = if (noiseCancellationEnabled) {
                " • ${audioEffects?.modeLabel ?: "DSP NC"}"
            } else {
                ""
            }
            val audioNote = when (currentAudioState) {
                StreamAudioState.STREAMING -> "video + live audio$ncNote"
                StreamAudioState.MUTED -> "video only (audio muted)"
                StreamAudioState.DENIED -> "video only (Microphone permission denied on Target)"
                else -> "video only (audio capture unavailable)"
            }

            val startingStatus = RemoteStreamStatus(
                videoState = StreamVideoState.STARTING,
                audioState = currentAudioState,
                lens = lens,
                quality = quality,
                message = "Starting ${lens.label} ${quality.label} ($audioNote)...",
                autoStopMin = currentAutoStopMin,
                zoomRatio = currentZoomRatio,
                noiseCancellation = noiseCancellationEnabled
            )
            onStatusChanged(startingStatus)

            val thread = HandlerThread("PulseLiveCam").apply { start() }
            cameraThread = thread
            val handler = Handler(thread.looper)
            cameraHandler = handler

            val reader = ImageReader.newInstance(
                quality.width,
                quality.height,
                ImageFormat.YUV_420_888,
                2
            )
            imageReader = reader

            var lastSentMs = 0L
            reader.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    if (!active.get()) return@setOnImageAvailableListener
                    val now = SystemClock.elapsedRealtime()
                    val effectiveIntervalMs = maxOf(quality.frameIntervalMs, dynamicFrameIntervalMs)
                    if (now - lastSentMs < effectiveIntervalMs) {
                        return@setOnImageAvailableListener
                    }
                    lastSentMs = now
                    val jpegBytes = encodeYuvToJpeg(image, quality.jpegQuality, sensorOrientation)
                        ?: return@setOnImageAvailableListener
                    val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
                    val seq = videoSeq.incrementAndGet()
                    onVideoFrame(seq, lens, quality, b64)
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
                                            val req = buildPreviewRequest(camera, surface, torchEnabled, currentZoomRatio)
                                            session.setRepeatingRequest(req, null, handler)
                                            onStatusChanged(
                                                RemoteStreamStatus(
                                                    videoState = StreamVideoState.STREAMING,
                                                    audioState = currentAudioState,
                                                    lens = lens,
                                                    quality = quality,
                                                    message = "Live ${lens.label} (${quality.label}) • $audioNote",
                                                    autoStopMin = currentAutoStopMin,
                                                    zoomRatio = currentZoomRatio,
                                                    noiseCancellation = noiseCancellationEnabled
                                                )
                                            )
                                        }.onFailure { err ->
                                            failAndStopLocked("Camera preview error: ${err.localizedMessage}")
                                        }
                                    }

                                    override fun onConfigureFailed(session: CameraCaptureSession) {
                                        failAndStopLocked("Camera stream session configuration failed")
                                    }
                                },
                                handler
                            )
                        }.onFailure { err ->
                            failAndStopLocked("Unable to start camera session: ${err.localizedMessage}")
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        synchronized(lock) {
                            runCatching { camera.close() }
                            if (cameraDevice === camera) cameraDevice = null
                            if (active.get()) {
                                failAndStopLocked("Camera disconnected or claimed by another app")
                            }
                        }
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        synchronized(lock) {
                            runCatching { camera.close() }
                            if (cameraDevice === camera) cameraDevice = null
                            if (active.get()) {
                                failAndStopLocked("Camera stopped by OS or hardware policy (code $error)")
                            }
                        }
                    }
                }, handler)
            } catch (se: SecurityException) {
                val msg = "Background camera start blocked by OS policy until Target app is foregrounded"
                stopLocked(emitStoppedStatus = false, reason = "")
                val errStatus = RemoteStreamStatus(
                    videoState = StreamVideoState.ERROR,
                    audioState = StreamAudioState.STOPPED,
                    lens = lens,
                    quality = quality,
                    message = msg
                )
                onStatusChanged(errStatus)
                return errStatus
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Failed to open camera"
                stopLocked(emitStoppedStatus = false, reason = "")
                val errStatus = RemoteStreamStatus(
                    videoState = StreamVideoState.ERROR,
                    audioState = StreamAudioState.STOPPED,
                    lens = lens,
                    quality = quality,
                    message = msg
                )
                onStatusChanged(errStatus)
                return errStatus
            }

            return startingStatus
        }
    }

    fun setTorchEnabled(enabled: Boolean): Boolean {
        synchronized(lock) {
            if (!active.get()) return false
            torchEnabled = enabled
            val cam = cameraDevice ?: return true
            val session = captureSession ?: return true
            val surface = previewSurface ?: return true
            val handler = cameraHandler ?: return true
            return runCatching {
                val req = buildPreviewRequest(cam, surface, enabled, currentZoomRatio)
                session.setRepeatingRequest(req, null, handler)
                true
            }.getOrDefault(false)
        }
    }

    fun setZoomRatio(zoomRatio: Float): Pair<Boolean, String> {
        synchronized(lock) {
            val clamped = zoomRatio.coerceIn(minZoomRatio, minOf(3.0f, maxZoomRatio))
            currentZoomRatio = clamped
            if (!active.get()) {
                return true to String.format(java.util.Locale.US, "Stream zoom preset to %.1fx", clamped)
            }
            val cam = cameraDevice ?: return false to "Camera not ready"
            val session = captureSession ?: return false to "Stream session not ready"
            val surface = previewSurface ?: return false to "Stream surface unavailable"
            val handler = cameraHandler ?: return false to "Camera handler unavailable"
            val ok = runCatching {
                val req = buildPreviewRequest(cam, surface, torchEnabled, clamped)
                session.setRepeatingRequest(req, null, handler)
                true
            }.getOrDefault(false)
            return if (ok) {
                val label = String.format(java.util.Locale.US, "Zoom set to %.1fx", clamped)
                onStatusChanged(
                    RemoteStreamStatus(
                        videoState = StreamVideoState.STREAMING,
                        audioState = currentAudioState,
                        lens = currentLens,
                        quality = currentQuality,
                        message = "Live ${currentLens.label} (${currentQuality.label}) • $label",
                        autoStopMin = currentAutoStopMin,
                        zoomRatio = currentZoomRatio,
                        noiseCancellation = noiseCancellationEnabled
                    )
                )
                true to label
            } else {
                false to "Unable to apply zoom on this camera"
            }
        }
    }

    fun setNoiseCancellationEnabled(enabled: Boolean): Pair<Boolean, String> {
        synchronized(lock) {
            noiseCancellationEnabled = enabled
            audioEffects?.setEnabled(enabled)
            noiseReducer?.reset()
            val label = if (enabled) {
                val mode = audioEffects?.modeLabel ?: "DSP NC"
                "Noise cancellation ON ($mode)"
            } else {
                "Noise cancellation OFF"
            }
            if (active.get()) {
                onStatusChanged(
                    RemoteStreamStatus(
                        videoState = StreamVideoState.STREAMING,
                        audioState = currentAudioState,
                        lens = currentLens,
                        quality = currentQuality,
                        message = "Live ${currentLens.label} (${currentQuality.label}) • $label",
                        autoStopMin = currentAutoStopMin,
                        zoomRatio = currentZoomRatio,
                        noiseCancellation = noiseCancellationEnabled
                    )
                )
            }
            return true to label
        }
    }

    private fun buildPreviewRequest(
        camera: CameraDevice,
        surface: android.view.Surface,
        torch: Boolean,
        zoom: Float
    ): CaptureRequest {
        val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            set(
                CaptureRequest.FLASH_MODE,
                if (torch && currentLens == CameraLensOption.BACK) CaptureRequest.FLASH_MODE_TORCH
                else CaptureRequest.FLASH_MODE_OFF
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom.coerceIn(minZoomRatio, maxZoomRatio))
            } else {
                activeArraySize?.let { sensorRect ->
                    val z = zoom.coerceIn(1.0f, maxZoomRatio)
                    if (z > 1.0f && sensorRect.width() > 4 && sensorRect.height() > 4) {
                        val cropW = (sensorRect.width() / z).roundToInt().coerceAtLeast(2)
                        val cropH = (sensorRect.height() / z).roundToInt().coerceAtLeast(2)
                        val left = ((sensorRect.width() - cropW) / 2).coerceAtLeast(0)
                        val top = ((sensorRect.height() - cropH) / 2).coerceAtLeast(0)
                        set(
                            CaptureRequest.SCALER_CROP_REGION,
                            Rect(left, top, left + cropW, top + cropH)
                        )
                    }
                }
            }
        }
        return builder.build()
    }

    fun stop(reason: String = "Live stream stopped"): RemoteStreamStatus {
        synchronized(lock) {
            return stopLocked(emitStoppedStatus = true, reason = reason)
        }
    }

    private fun failAndStopLocked(reason: String) {
        synchronized(lock) {
            val lens = currentLens
            val quality = currentQuality
            val autoMin = currentAutoStopMin
            stopLocked(emitStoppedStatus = false, reason = "")
            onStatusChanged(
                RemoteStreamStatus(
                    videoState = StreamVideoState.ERROR,
                    audioState = StreamAudioState.STOPPED,
                    lens = lens,
                    quality = quality,
                    message = reason,
                    autoStopMin = autoMin,
                    noiseCancellation = noiseCancellationEnabled
                )
            )
        }
    }

    private fun stopLocked(emitStoppedStatus: Boolean, reason: String): RemoteStreamStatus {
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

        runCatching { audioEffects?.release() }
        audioEffects = null
        noiseReducer = null

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        runCatching { audioThread?.interrupt() }
        runCatching { audioThread?.join(250L) }
        audioThread = null

        currentAudioState = StreamAudioState.STOPPED
        val stoppedStatus = RemoteStreamStatus(
            videoState = StreamVideoState.STOPPED,
            audioState = StreamAudioState.STOPPED,
            lens = currentLens,
            quality = currentQuality,
            message = reason.ifBlank { "Live stream stopped" },
            autoStopMin = currentAutoStopMin,
            noiseCancellation = noiseCancellationEnabled
        )
        if (emitStoppedStatus && wasActive) {
            onStatusChanged(stoppedStatus)
        }
        return stoppedStatus
    }

    @SuppressLint("MissingPermission")
    private fun startAudioPipelineLocked(includeAudio: Boolean, sampleRateHz: Int): StreamAudioState {
        if (!includeAudio) return StreamAudioState.MUTED
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return StreamAudioState.DENIED
        }

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return StreamAudioState.UNAVAILABLE

        val chunkSamples = (sampleRateHz / 5).coerceAtLeast(1600) // ~200ms per packet
        val bufferBytes = maxOf(minBuf * 2, chunkSamples * 2)

        var createdRecorder: AudioRecord? = null
        var createdEffects: AudioNoiseEffectsHelper? = null
        return try {
            val preferredSource = if (noiseCancellationEnabled) {
                MediaRecorder.AudioSource.VOICE_COMMUNICATION
            } else {
                MediaRecorder.AudioSource.MIC
            }
            var recorder = AudioRecord(
                preferredSource,
                sampleRateHz,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED &&
                preferredSource != MediaRecorder.AudioSource.MIC
            ) {
                runCatching { recorder.release() }
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRateHz,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            }
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder.release() }
                return StreamAudioState.UNAVAILABLE
            }
            createdRecorder = recorder
            val effects = runCatching {
                AudioNoiseEffectsHelper(recorder.audioSessionId, noiseCancellationEnabled)
            }.getOrNull()
            createdEffects = effects
            val reducer = LiveAudioNoiseReducer(sampleRateHz = sampleRateHz)
            audioEffects = effects
            noiseReducer = reducer

            recorder.startRecording()
            audioRecord = recorder

            val worker = Thread({
                val pcmBuffer = ShortArray(chunkSamples)
                while (active.get() && !Thread.currentThread().isInterrupted) {
                    val read = try {
                        recorder.read(pcmBuffer, 0, chunkSamples)
                    } catch (_: Exception) {
                        -1
                    }
                    if (read > 0 && active.get()) {
                        if (SystemClock.elapsedRealtime() < micDuckedUntilMs) {
                            // Attenuate outbound mic sharply while Controller speaks over Intercom to eliminate feedback
                            for (i in 0 until read) {
                                pcmBuffer[i] = (pcmBuffer[i].toInt() / 12).toShort()
                            }
                        } else if (noiseCancellationEnabled) {
                            reducer.processInPlace(pcmBuffer, read)
                        }
                        val ulaw = G711UlawCodec.encodePcm16ToUlaw(pcmBuffer, read)
                        val b64 = Base64.encodeToString(ulaw, Base64.NO_WRAP)
                        val seq = audioSeq.incrementAndGet()
                        onAudioChunk(seq, sampleRateHz, b64)
                    } else if (read < 0) {
                        break
                    }
                }
            }, "PulseAudioStream").apply {
                isDaemon = true
                start()
            }
            audioThread = worker
            StreamAudioState.STREAMING
        } catch (_: SecurityException) {
            runCatching { createdEffects?.release() }
            runCatching { createdRecorder?.release() }
            audioEffects = null
            noiseReducer = null
            audioRecord = null
            StreamAudioState.DENIED
        } catch (_: Exception) {
            runCatching { createdEffects?.release() }
            runCatching { createdRecorder?.stop() }
            runCatching { createdRecorder?.release() }
            audioEffects = null
            noiseReducer = null
            audioRecord = null
            StreamAudioState.UNAVAILABLE
        }
    }

    private fun encodeYuvToJpeg(image: Image, quality: Int, sensorOrientation: Int): ByteArray? {
        val nv21 = yuv420ToNv21(image) ?: return null
        val rawJpeg = ByteArrayOutputStream().use { out ->
            val yuv = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
            val ok = yuv.compressToJpeg(Rect(0, 0, image.width, image.height), quality, out)
            if (!ok) return null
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

    private fun yuv420ToNv21(image: Image): ByteArray? {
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
        if (yPixelStride == 1 && yRowStride == width && yBuffer.remaining() >= ySize) {
            yBuffer.get(nv21, 0, ySize)
            pos = ySize
        } else {
            val rowBuf = ByteArray(yRowStride)
            for (row in 0 until height) {
                val len = minOf(yRowStride, yBuffer.remaining())
                if (len > 0) {
                    yBuffer.get(rowBuf, 0, len)
                }
                var col = 0
                while (col < width) {
                    val srcIdx = col * yPixelStride
                    nv21[pos++] = if (srcIdx < len) rowBuf[srcIdx] else 0
                    col++
                }
            }
        }

        val chromaHeight = height / 2
        val chromaWidth = width / 2
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        for (row in 0 until chromaHeight) {
            for (col in 0 until chromaWidth) {
                val vIdx = row * vRowStride + col * vPixelStride
                val uIdx = row * uRowStride + col * uPixelStride
                nv21[pos++] = if (vIdx < vBuffer.limit()) vBuffer.get(vIdx) else 128.toByte()
                nv21[pos++] = if (uIdx < uBuffer.limit()) uBuffer.get(uIdx) else 128.toByte()
            }
        }
        return nv21
    }
}
