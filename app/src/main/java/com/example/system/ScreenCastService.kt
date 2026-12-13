package com.example.system

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.model.RemoteScreenStatus
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

data class ScreenCastRuntimeState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val quality: StreamQuality = StreamQuality.LOW,
    val width: Int = 0,
    val height: Int = 0,
    val statusMessage: String = "Display share standby"
)

class ScreenCastService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val frameSeq = AtomicLong(0L)
    private val streamingActive = AtomicBoolean(false)

    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var castThread: HandlerThread? = null
    private var castHandler: Handler? = null
    private var autoStopJob: Job? = null

    @Volatile
    private var currentQuality: StreamQuality = StreamQuality.LOW

    @Volatile
    private var captureWidth: Int = 360

    @Volatile
    private var captureHeight: Int = 720

    @Volatile
    private var lastFrameSentElapsedMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        activeService = this
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopProjectionAndSelf("Display share stopped locally")
                return START_NOT_STICKY
            }
            ACTION_START -> {
                startForegroundMediaProjection(
                    "Sharing Target display (${currentQuality.label})"
                )
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                val quality = StreamQuality.fromRaw(intent.getStringExtra(EXTRA_QUALITY))
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    RemoteTargetService.publishScreenStatus(
                        RemoteScreenStatus(
                            videoState = StreamVideoState.ERROR,
                            quality = quality,
                            needsConsent = true,
                            message = "Screen capture permission was not granted"
                        )
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                startProjectionPipeline(resultCode, resultData, quality)
                return START_NOT_STICKY
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    private fun startForegroundMediaProjection(statusText: String) {
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startProjectionPipeline(
        resultCode: Int,
        resultData: Intent,
        quality: StreamQuality
    ) {
        teardownDisplayResources()
        runCatching {
            val existing = mediaProjection
            val cb = projectionCallback
            if (existing != null && cb != null) {
                existing.unregisterCallback(cb)
            }
            existing?.stop()
        }
        mediaProjection = null
        projectionCallback = null

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val projection = mpm?.getMediaProjection(resultCode, resultData)
        if (projection == null) {
            RemoteTargetService.publishScreenStatus(
                RemoteScreenStatus(
                    videoState = StreamVideoState.ERROR,
                    quality = quality,
                    needsConsent = true,
                    message = "Unable to obtain MediaProjection session"
                )
            )
            stopSelf()
            return
        }

        currentQuality = quality
        streamingActive.set(true)
        frameSeq.set(0L)
        lastFrameSentElapsedMs = 0L

        val thread = HandlerThread("PulseScreenCast").apply { start() }
        castThread = thread
        val handler = Handler(thread.looper)
        castHandler = handler

        val cb = object : MediaProjection.Callback() {
            override fun onStop() {
                stopProjectionAndSelf("Screen share stopped by Android system")
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                if (width > 0 && height > 0 && mediaProjection != null) {
                    val (scaledW, scaledH) = computeTargetCaptureSize(width, height, currentQuality)
                    if (scaledW != captureWidth || scaledH != captureHeight) {
                        recreateVirtualDisplayForSize(scaledW, scaledH)
                    }
                }
            }
        }
        projectionCallback = cb
        projection.registerCallback(cb, handler)
        mediaProjection = projection

        val (rawW, rawH) = PulseAccessibilityService.readDisplayDimensions(applicationContext)
        val (scaledW, scaledH) = computeTargetCaptureSize(rawW, rawH, quality)
        recreateVirtualDisplayForSize(scaledW, scaledH)

        RemoteTargetService.cancelScreenConsentPrompt(applicationContext)
        scheduleSafetyAutoStop()
        updateStateAndNotify(
            active = true,
            paused = false,
            quality = quality,
            width = scaledW,
            height = scaledH,
            message = "Sharing live display (${quality.label} • ${scaledW}x${scaledH})"
        )
        RemoteTargetService.notifyScreenCastActive(true, quality, scaledW, scaledH)
        RemoteTargetService.publishScreenStatus(
            RemoteScreenStatus(
                videoState = StreamVideoState.STREAMING,
                quality = quality,
                needsConsent = false,
                message = "Live display sharing active (${scaledW}x${scaledH} • ${quality.label})"
            )
        )
    }

    private fun recreateVirtualDisplayForSize(width: Int, height: Int) {
        val projection = mediaProjection ?: return
        val handler = castHandler ?: return
        captureWidth = width
        captureHeight = height

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null

        val densityDpi = resources.displayMetrics.densityDpi.coerceAtLeast(120)
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                if (!streamingActive.get()) return@setOnImageAvailableListener
                val q = currentQuality
                val minInterval = if (q == StreamQuality.MEDIUM) 140L else 240L
                val now = SystemClock.elapsedRealtime()
                if (now - lastFrameSentElapsedMs < minInterval) {
                    return@setOnImageAvailableListener
                }
                lastFrameSentElapsedMs = now
                val jpegBytes = encodeRgbaImageToJpeg(image, captureWidth, captureHeight, q)
                    ?: return@setOnImageAvailableListener
                val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
                val seq = frameSeq.incrementAndGet()
                RemoteTargetService.publishScreenFrame(
                    seq = seq,
                    quality = q,
                    width = captureWidth,
                    height = captureHeight,
                    base64Jpeg = b64
                )
            } finally {
                image.close()
            }
        }, handler)
        imageReader = reader

        virtualDisplay = projection.createVirtualDisplay(
            "PulseLinkDisplayMirror",
            width,
            height,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
    }

    private fun encodeRgbaImageToJpeg(
        image: Image,
        targetW: Int,
        targetH: Int,
        quality: StreamQuality
    ): ByteArray? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride.coerceAtLeast(4)
        val rowStride = plane.rowStride
        val rowPadding = (rowStride - pixelStride * image.width).coerceAtLeast(0)
        val bitmapWidth = image.width + rowPadding / pixelStride
        if (bitmapWidth <= 0 || image.height <= 0) return null

        var fullBmp: Bitmap? = null
        var croppedBmp: Bitmap? = null
        return try {
            fullBmp = Bitmap.createBitmap(bitmapWidth, image.height, Bitmap.Config.ARGB_8888)
            fullBmp.copyPixelsFromBuffer(buffer)
            val usableBmp = if (bitmapWidth != targetW || image.height != targetH) {
                Bitmap.createBitmap(
                    fullBmp,
                    0,
                    0,
                    minOf(targetW, fullBmp.width),
                    minOf(targetH, fullBmp.height)
                ).also { croppedBmp = it }
            } else {
                fullBmp
            }
            val jpegQ = if (quality == StreamQuality.MEDIUM) 62 else 46
            var bytes = compressBitmapJpeg(usableBmp, jpegQ)
            if (bytes.size > MAX_FRAME_BYTES) {
                bytes = compressBitmapJpeg(usableBmp, 34)
            }
            if (bytes.size > MAX_FRAME_BYTES) null else bytes
        } catch (_: Throwable) {
            null
        } finally {
            if (croppedBmp != null && croppedBmp !== fullBmp) {
                croppedBmp.recycle()
            }
            fullBmp?.recycle()
        }
    }

    private fun compressBitmapJpeg(bmp: Bitmap, jpegQuality: Int): ByteArray {
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
            out.toByteArray()
        }
    }

    private fun computeTargetCaptureSize(
        rawWidth: Int,
        rawHeight: Int,
        quality: StreamQuality
    ): Pair<Int, Int> {
        val maxLongEdge = if (quality == StreamQuality.MEDIUM) 920f else 640f
        val longest = maxOf(rawWidth, rawHeight).coerceAtLeast(1)
        val scale = minOf(1f, maxLongEdge / longest)
        val w = (((rawWidth * scale).roundToInt()).coerceAtLeast(180) / 2) * 2
        val h = (((rawHeight * scale).roundToInt()).coerceAtLeast(180) / 2) * 2
        return w to h
    }

    private fun updateStreamingInternal(streaming: Boolean, quality: StreamQuality) {
        val projection = mediaProjection ?: return
        val qualityChanged = currentQuality != quality
        currentQuality = quality
        streamingActive.set(streaming)
        if (streaming) {
            scheduleSafetyAutoStop()
            if (qualityChanged) {
                val (rawW, rawH) = PulseAccessibilityService.readDisplayDimensions(applicationContext)
                val (scaledW, scaledH) = computeTargetCaptureSize(rawW, rawH, quality)
                castHandler?.post {
                    if (mediaProjection === projection) {
                        recreateVirtualDisplayForSize(scaledW, scaledH)
                    }
                }
            }
            updateStateAndNotify(
                active = true,
                paused = false,
                quality = quality,
                width = captureWidth,
                height = captureHeight,
                message = "Sharing live display (${quality.label} • ${captureWidth}x${captureHeight})"
            )
            RemoteTargetService.publishScreenStatus(
                RemoteScreenStatus(
                    videoState = StreamVideoState.STREAMING,
                    quality = quality,
                    needsConsent = false,
                    message = "Live display sharing active (${captureWidth}x${captureHeight} • ${quality.label})"
                )
            )
        } else {
            autoStopJob?.cancel()
            updateStateAndNotify(
                active = true,
                paused = true,
                quality = quality,
                width = captureWidth,
                height = captureHeight,
                message = "Display mirror paused (Tap View Screen to resume)"
            )
            RemoteTargetService.publishScreenStatus(
                RemoteScreenStatus(
                    videoState = StreamVideoState.STOPPED,
                    quality = quality,
                    needsConsent = false,
                    message = "Display mirror paused by controller"
                )
            )
        }
    }

    private fun scheduleSafetyAutoStop() {
        autoStopJob?.cancel()
        autoStopJob = serviceScope.launch {
            delay(AUTO_STOP_MS)
            stopProjectionAndSelf("Display share auto-stopped after 10m safety timer")
        }
    }

    private fun updateStateAndNotify(
        active: Boolean,
        paused: Boolean,
        quality: StreamQuality,
        width: Int,
        height: Int,
        message: String
    ) {
        _runtimeState.value = ScreenCastRuntimeState(
            active = active,
            paused = paused,
            quality = quality,
            width = width,
            height = height,
            statusMessage = message
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun teardownDisplayResources() {
        streamingActive.set(false)
        autoStopJob?.cancel()
        autoStopJob = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { castThread?.quitSafely() }
        castThread = null
        castHandler = null
    }

    private fun stopProjectionAndSelf(reason: String) {
        teardownDisplayResources()
        val projection = mediaProjection
        val cb = projectionCallback
        mediaProjection = null
        projectionCallback = null
        if (projection != null) {
            if (cb != null) {
                runCatching { projection.unregisterCallback(cb) }
            }
            runCatching { projection.stop() }
        }
        _runtimeState.value = ScreenCastRuntimeState(
            active = false,
            paused = false,
            quality = currentQuality,
            statusMessage = reason
        )
        RemoteTargetService.notifyScreenCastActive(false, currentQuality, 0, 0)
        RemoteTargetService.publishScreenStatus(
            RemoteScreenStatus(
                videoState = StreamVideoState.STOPPED,
                quality = currentQuality,
                needsConsent = false,
                message = reason
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { stopForeground(true) }
        }
        stopSelf()
    }

    override fun onDestroy() {
        if (activeService === this) {
            activeService = null
        }
        teardownDisplayResources()
        val projection = mediaProjection
        val cb = projectionCallback
        mediaProjection = null
        projectionCallback = null
        if (projection != null) {
            if (cb != null) runCatching { projection.unregisterCallback(cb) }
            runCatching { projection.stop() }
        }
        _runtimeState.value = ScreenCastRuntimeState(active = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.screen_cast_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.screen_cast_channel_description)
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openPending = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPending = PendingIntent.getService(
            this,
            11,
            createStopIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("PulseLink Display Share")
            .setContentText(statusText)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stop Sharing", stopPending)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "pulselink_screen_cast"
        private const val NOTIFICATION_ID = 4118
        private const val ACTION_START = "com.example.action.SCREEN_CAST_START"
        private const val ACTION_STOP = "com.example.action.SCREEN_CAST_STOP"
        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_RESULT_DATA = "extra_result_data"
        private const val EXTRA_QUALITY = "extra_quality"
        private const val MAX_FRAME_BYTES = 400_000
        private const val AUTO_STOP_MS = 10 * 60_000L

        @Volatile
        private var activeService: ScreenCastService? = null

        private val _runtimeState = MutableStateFlow(ScreenCastRuntimeState())
        val runtimeState: StateFlow<ScreenCastRuntimeState> = _runtimeState.asStateFlow()

        fun isRunning(): Boolean = activeService != null && _runtimeState.value.active

        fun isStreaming(): Boolean = _runtimeState.value.active && !_runtimeState.value.paused

        fun updateStreamingState(streaming: Boolean, quality: StreamQuality): Boolean {
            val svc = activeService ?: return false
            if (!_runtimeState.value.active) return false
            svc.updateStreamingInternal(streaming, quality)
            return true
        }

        fun stopCastIfRunning(reason: String = "Display share stopped") {
            activeService?.stopProjectionAndSelf(reason)
        }

        fun createStartIntent(
            context: Context,
            resultCode: Int,
            data: Intent,
            quality: StreamQuality = StreamQuality.LOW
        ): Intent {
            return Intent(context, ScreenCastService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
                putExtra(EXTRA_QUALITY, quality.name)
            }
        }

        fun createStopIntent(context: Context): Intent {
            return Intent(context, ScreenCastService::class.java).apply {
                action = ACTION_STOP
            }
        }
    }
}
