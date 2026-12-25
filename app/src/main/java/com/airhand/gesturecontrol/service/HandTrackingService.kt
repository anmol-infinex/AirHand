package com.airhand.gesturecontrol.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.airhand.gesturecontrol.R
import com.airhand.gesturecontrol.core.GestureEngine
import com.airhand.gesturecontrol.core.SettingsRepository
import com.airhand.gesturecontrol.model.GestureEvent
import com.airhand.gesturecontrol.model.GesturePose
import com.airhand.gesturecontrol.model.HandLandmarkPoint
import com.airhand.gesturecontrol.ui.MainActivity
import com.airhand.gesturecontrol.vision.HandLandmarkerHelper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Foreground camera service that runs CameraX + MediaPipe HandLandmarker continuously
 * so hand gestures work over any app on the phone.
 */
class HandTrackingService : LifecycleService() {

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var engine: GestureEngine
    private lateinit var handHelper: HandLandmarkerHelper
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null

    @Volatile
    private var currentSettings = com.airhand.gesturecontrol.model.AppSettings()

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        settingsRepo = SettingsRepository(this)
        currentSettings = settingsRepo.load()
        engine = GestureEngine(currentSettings)

        handHelper = HandLandmarkerHelper(
            context = this,
            onResult = ::onHandLandmarks,
            onError = { message ->
                listener?.onStatusError(message)
            }
        )
        handHelper.setup()

        createNotificationChannel()
        startForegroundWithNotification(isPaused = false)

        GestureAccessibilityService.instance?.configureOverlay(
            showCursor = currentSettings.showCursorOverlay,
            showMiniPreview = currentSettings.showMiniPreview
        )
        startCameraAnalysis()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_TOGGLE_PAUSE -> togglePause()
            ACTION_RELOAD_SETTINGS -> reloadSettings()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent): IBinder? {
        return super.onBind(intent)
    }

    override fun onDestroy() {
        isRunning = false
        runCatching { cameraProvider?.unbindAll() }
        handHelper.close()
        cameraExecutor.shutdown()
        GestureAccessibilityService.instance?.handleEvent(
            GestureEvent.HandLost,
            isPaused = false,
            hapticsEnabled = false,
            onTogglePause = {}
        )
        listener?.onServiceStateChanged(running = false, paused = false)
        super.onDestroy()
    }

    private fun togglePause() {
        val next = !engine.isPaused()
        engine.setPaused(next)
        updateNotification(next)
        listener?.onServiceStateChanged(running = true, paused = next)
    }

    private fun reloadSettings() {
        val updated = settingsRepo.load()
        currentSettings = updated
        engine.updateSettings(updated)
        GestureAccessibilityService.instance?.configureOverlay(
            showCursor = updated.showCursorOverlay,
            showMiniPreview = updated.showMiniPreview
        )
    }

    private fun startCameraAnalysis() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                val analyzer = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(cameraExecutor, ::analyzeImageProxy)
                    }

                val selector = CameraSelector.DEFAULT_FRONT_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, analyzer)
                listener?.onServiceStateChanged(running = true, paused = engine.isPaused())
            } catch (e: Exception) {
                listener?.onStatusError("Camera start failed: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeImageProxy(imageProxy: ImageProxy) {
        try {
            val bitmap = imageProxy.toBitmap()
            val rotation = imageProxy.imageInfo.rotationDegrees
            handHelper.detectAsync(bitmap, rotation)
        } catch (_: Exception) {
            // Skip malformed frame gracefully
        } finally {
            imageProxy.close()
        }
    }

    private fun onHandLandmarks(landmarks: List<HandLandmarkPoint>?, timestampMs: Long) {
        val settings = currentSettings
        val events = engine.processFrame(landmarks, timestampMs)

        GestureAccessibilityService.instance?.updateLandmarks(landmarks, settings.mirrorCamera)

        val accessibility = GestureAccessibilityService.instance
        events.forEach { event ->
            accessibility?.handleEvent(
                event = event,
                isPaused = engine.isPaused(),
                hapticsEnabled = settings.hapticFeedback,
                onTogglePause = { togglePause() }
            )
            listener?.onGestureEvent(event, landmarks, settings.mirrorCamera, engine.isPaused())
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_text)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun startForegroundWithNotification(isPaused: Boolean) {
        val notification = buildNotification(isPaused)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(isPaused: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(isPaused))
    }

    private fun buildNotification(isPaused: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, HandTrackingService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, HandTrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_hand)
            .setContentTitle(
                getString(if (isPaused) R.string.notification_title_paused else R.string.notification_title_running)
            )
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(
                0,
                getString(if (isPaused) R.string.action_resume else R.string.action_pause),
                pauseIntent
            )
            .addAction(0, getString(R.string.action_stop), stopIntent)
            .build()
    }

    interface TrackingListener {
        fun onServiceStateChanged(running: Boolean, paused: Boolean)
        fun onGestureEvent(
            event: GestureEvent,
            landmarks: List<HandLandmarkPoint>?,
            mirror: Boolean,
            paused: Boolean
        )
        fun onStatusError(message: String)
    }

    companion object {
        const val CHANNEL_ID = "airhand_tracking_channel"
        const val NOTIFICATION_ID = 1042
        const val ACTION_STOP = "com.airhand.gesturecontrol.action.STOP"
        const val ACTION_TOGGLE_PAUSE = "com.airhand.gesturecontrol.action.TOGGLE_PAUSE"
        const val ACTION_RELOAD_SETTINGS = "com.airhand.gesturecontrol.action.RELOAD_SETTINGS"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var listener: TrackingListener? = null

        fun start(context: Context) {
            val intent = Intent(context, HandTrackingService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HandTrackingService::class.java))
        }

        fun notifySettingsChanged(context: Context) {
            if (!isRunning) return
            context.startService(
                Intent(context, HandTrackingService::class.java).setAction(ACTION_RELOAD_SETTINGS)
            )
        }
    }
}
