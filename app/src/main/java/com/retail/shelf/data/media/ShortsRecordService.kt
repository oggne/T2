package com.retail.shelf.data.media

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.retail.shelf.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Foreground service using Android MediaProjection + MediaRecorder to capture
 * full T2 AR HUD Shorts/Reels clips (up to 60s MP4 H.264) saved directly to Movies/T2Shorts.
 */
class ShortsRecordService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var timerJob: Job? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var mediaRecorder: MediaRecorder? = null
    private var outputPfd: ParcelFileDescriptor? = null
    private var outputUri: Uri? = null
    private var legacyFile: File? = null
    private var isStopping = false
    private var elapsedSec = 0

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopRecording(publishResult = true)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording(publishResult = true)
            ACTION_START -> handleStart(intent)
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent) {
        if (ShortsRecorderState.state.value.isRecording) return

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val data: Intent? = intent.getParcelableExtra(EXTRA_RESULT_DATA)
        if (resultCode != Activity.RESULT_OK || data == null) {
            ShortsRecorderState.onError("Доступ к записи экрана не выдан")
            stopSelf()
            return
        }

        val rawW = intent.getIntExtra(EXTRA_WIDTH, 1080).coerceAtLeast(320)
        val rawH = intent.getIntExtra(EXTRA_HEIGHT, 1920).coerceAtLeast(320)
        val dpi = intent.getIntExtra(EXTRA_DPI, 320).coerceAtLeast(160)
        val wantAudio = intent.getBooleanExtra(EXTRA_WITH_AUDIO, true) &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        startForegroundProjectionNotification()

        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { projectionManager.getMediaProjection(resultCode, data) }.getOrNull()
        if (projection == null) {
            ShortsRecorderState.onError("Не удалось инициализировать захват экрана")
            cleanupAndStopForeground()
            return
        }
        mediaProjection = projection
        projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

        val (recW, recH) = computeEncoderSize(rawW, rawH)

        var started = false
        if (wantAudio) {
            started = startRecorderSession(projection, recW, recH, dpi, withAudio = true)
        }
        if (!started) {
            started = startRecorderSession(projection, recW, recH, dpi, withAudio = false)
        }

        if (!started) {
            ShortsRecorderState.onError("Ошибка запуска видеокодера H.264")
            cleanupAndStopForeground()
            return
        }

        isStopping = false
        elapsedSec = 0
        ShortsRecorderState.onStarted()
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (elapsedSec < ShortsRecorderState.MAX_DURATION_SEC) {
                delay(1000L)
                elapsedSec += 1
                ShortsRecorderState.onTick(elapsedSec)
            }
            stopRecording(publishResult = true)
        }
    }

    private fun startRecorderSession(
        projection: MediaProjection,
        recW: Int,
        recH: Int,
        dpi: Int,
        withAudio: Boolean,
    ): Boolean {
        return try {
            prepareOutputTarget()
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            if (withAudio) {
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (withAudio) {
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioEncodingBitRate(128_000)
                recorder.setAudioSamplingRate(44_100)
            }
            recorder.setVideoSize(recW, recH)
            recorder.setVideoFrameRate(30)
            recorder.setVideoEncodingBitRate(6_000_000)

            val pfd = outputPfd
            val legFile = legacyFile
            if (pfd != null) {
                recorder.setOutputFile(pfd.fileDescriptor)
            } else if (legFile != null) {
                recorder.setOutputFile(legFile.absolutePath)
            } else {
                recorder.release()
                return false
            }

            recorder.prepare()
            val surface = recorder.surface
            virtualDisplay = projection.createVirtualDisplay(
                "T2ShortsDisplay",
                recW,
                recH,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                null,
            )
            recorder.start()
            mediaRecorder = recorder
            true
        } catch (e: Exception) {
            Log.w(TAG, "Recorder setup failed (audio=$withAudio): ${e.message}")
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { mediaRecorder?.release() }
            mediaRecorder = null
            deletePendingOutput()
            false
        }
    }

    private fun prepareOutputTarget() {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "T2_Shorts_$ts.mp4"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/T2Shorts")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                outputUri = uri
                outputPfd = contentResolver.openFileDescriptor(uri, "rw")
                return
            }
        }

        val dir = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "T2Shorts").apply { mkdirs() }
        val file = File(dir, fileName)
        legacyFile = file
        outputUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    }

    private fun finalizeOutputTarget() {
        runCatching { outputPfd?.close() }
        outputPfd = null

        val uri = outputUri ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            runCatching { contentResolver.update(uri, values, null, null) }
        }
    }

    private fun deletePendingOutput() {
        runCatching { outputPfd?.close() }
        outputPfd = null
        val uri = outputUri
        outputUri = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri != null) {
            runCatching { contentResolver.delete(uri, null, null) }
        }
        legacyFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
        legacyFile = null
    }

    private fun stopRecording(publishResult: Boolean) {
        if (isStopping) return
        isStopping = true
        timerJob?.cancel()
        timerJob = null

        var stopOk = false
        try {
            mediaRecorder?.stop()
            stopOk = true
        } catch (e: RuntimeException) {
            Log.w(TAG, "MediaRecorder stop warning (short clip?): ${e.message}")
        }
        runCatching { mediaRecorder?.reset() }
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null

        val savedUri = outputUri
        if (stopOk && savedUri != null) {
            finalizeOutputTarget()
            if (publishResult) {
                ShortsRecorderState.onFinished(savedUri, elapsedSec)
            }
        } else {
            deletePendingOutput()
            if (publishResult) {
                ShortsRecorderState.onError("Запись слишком короткая — удерживайте дольше 1 сек.")
            }
        }
        outputUri = null
        legacyFile = null

        cleanupAndStopForeground(keepProjectionCleanup = true)
    }

    private fun cleanupAndStopForeground(keepProjectionCleanup: Boolean = false) {
        if (!keepProjectionCleanup) {
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { mediaRecorder?.release() }
            mediaRecorder = null
            runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
            runCatching { mediaProjection?.stop() }
            mediaProjection = null
            deletePendingOutput()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun startForegroundProjectionNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "T2 Запись Shorts",
                NotificationManager.IMPORTANCE_LOW,
            )
            nm.createNotificationChannel(channel)
        }

        val stopIntent = Intent(this, ShortsRecordService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            102,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("T2 // ИДЁТ ЗАПИСЬ SHORTS")
            .setContentText("HUD Киборга записывается в Movies/T2Shorts")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "СТОП", stopPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun computeEncoderSize(rawW: Int, rawH: Int): Pair<Int, Int> {
        val longest = max(rawW, rawH)
        val scale = if (longest > 1080) 1080f / longest.toFloat() else 1f
        val w = (((rawW * scale).roundToInt() / 16) * 16).coerceAtLeast(320)
        val h = (((rawH * scale).roundToInt() / 16) * 16).coerceAtLeast(320)
        return w to h
    }

    override fun onDestroy() {
        timerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ShortsRecordService"
        private const val CHANNEL_ID = "t2_shorts_rec"
        private const val NOTIF_ID = 8042

        const val ACTION_START = "com.retail.shelf.action.SHORTS_START"
        const val ACTION_STOP = "com.retail.shelf.action.SHORTS_STOP"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_WIDTH = "width"
        const val EXTRA_HEIGHT = "height"
        const val EXTRA_DPI = "dpi"
        const val EXTRA_WITH_AUDIO = "with_audio"
    }
}
