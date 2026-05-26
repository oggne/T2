package com.retail.shelf.data.ar

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableException
import com.retail.shelf.domain.model.DetectedObjectRaw
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Полноценный менеджер ARCore-сессии.
 * Управляет lifecycle, конфигурацией, якорями и проецированием YOLO-детекций в 3D.
 */
@Singleton
class ArManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "ArManager"
        private const val MAX_ANCHORS = 20
        private const val ANCHOR_MAX_AGE_FRAMES = 60 // ~2 секунды при 30fps
    }

    private var session: Session? = null
    private var isInstallRequested = false

    private val _arStatus = MutableStateFlow("AR Inactive")
    val arStatus: StateFlow<String> = _arStatus

    private val _trackedAnchors = MutableStateFlow<List<ArDetectionAnchor>>(emptyList())
    val trackedAnchors: StateFlow<List<ArDetectionAnchor>> = _trackedAnchors

    // Матрицы проекции и вида (обновляются каждый кадр из ArSceneRenderer)
    val projectionMatrix = FloatArray(16)
    val viewMatrix = FloatArray(16)

    fun getSession(): Session? = session

    /**
     * Проверяет доступность ARCore на устройстве.
     */
    fun checkAvailability(activity: Activity): ArAvailability {
        return try {
            val availability = ArCoreApk.getInstance().checkAvailability(activity)
            when {
                availability.isSupported -> {
                    when (ArCoreApk.getInstance().requestInstall(activity, !isInstallRequested)) {
                        ArCoreApk.InstallStatus.INSTALLED -> ArAvailability.SUPPORTED
                        ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                            isInstallRequested = true
                            ArAvailability.INSTALL_REQUESTED
                        }
                    }
                }
                else -> ArAvailability.NOT_SUPPORTED
            }
        } catch (e: Exception) {
            Log.e(TAG, "ARCore availability check failed", e)
            ArAvailability.ERROR
        }
    }

    /**
     * Создаёт и конфигурирует ARCore Session.
     */
    fun createSession(activity: Activity): Boolean {
        if (session != null) return true
        return try {
            session = Session(activity)
            val config = Config(session).apply {
                updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                focusMode = Config.FocusMode.AUTO
                lightEstimationMode = Config.LightEstimationMode.DISABLED
            }
            session?.configure(config)
            _arStatus.value = "Session Created"
            Log.i(TAG, "ARCore session created")
            true
        } catch (e: UnavailableException) {
            _arStatus.value = "ARCore unavailable: ${e.message}"
            Log.e(TAG, "ARCore unavailable", e)
            false
        } catch (e: Exception) {
            _arStatus.value = "Session failed: ${e.message}"
            Log.e(TAG, "Session creation failed", e)
            false
        }
    }

    /**
     * Устанавливает геометрию дисплея (вызывать из onSurfaceChanged).
     */
    fun setDisplayGeometry(rotation: Int, width: Int, height: Int) {
        session?.setDisplayGeometry(rotation, width, height)
    }

    /**
     * Обновляет ARCore Frame. Вызывать из GL-потока (onDrawFrame).
     */
    fun update(): Frame? {
        val s = session ?: return null
        return try {
            s.update()
        } catch (e: CameraNotAvailableException) {
            _arStatus.value = "Camera not available"
            Log.e(TAG, "Camera not available", e)
            null
        }
    }

    /**
     * Проецирует 2D YOLO-детекции в 3D через hit-test.
     * Для каждой детекции выполняет hit-test в центре bounding box,
     * создаёт якорь на найденной плоскости.
     */
    fun projectDetections(
        frame: Frame,
        detections: List<DetectedObjectRaw>,
        imageWidth: Int,
        imageHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
    ) {
        val currentFrame = frame.timestamp
        val currentAnchors = _trackedAnchors.value.toMutableList()

        for (det in detections) {
            val box = det.boundingBox
            // Маппинг центра детекции из координат изображения в координаты экрана
            val centerX = (box.centerX().toFloat() / imageWidth) * viewWidth
            val centerY = (box.centerY().toFloat() / imageHeight) * viewHeight

            // Hit-test в центре детекции
            val hits = frame.hitTest(centerX, centerY)
            val hit = hits.firstOrNull { hitResult ->
                val trackable = hitResult.trackable
                trackable is Plane && trackable.isPoseInPolygon(hitResult.hitPose) &&
                    hitResult.distance < 3.0f // максимум 3 метра
            } ?: continue

            val label = det.labels.firstOrNull() ?: "TARGET"

            // Проверяем, есть ли уже якорь рядом с этой позицией
            val existingIdx = currentAnchors.indexOfFirst { existing ->
                existing.label == label && poseDistance(existing.anchor.pose, hit.hitPose) < 0.15f
            }

            if (existingIdx >= 0) {
                // Обновляем существующий якорь
                currentAnchors[existingIdx] = currentAnchors[existingIdx].copy(
                    confidence = det.confidence,
                    lastSeenFrame = currentFrame,
                    framesSinceLastSeen = 0,
                )
            } else if (currentAnchors.size < MAX_ANCHORS) {
                // Создаём новый якорь
                val anchor = hit.createAnchor()
                // Грубая оценка размера объекта из bbox (предполагаем ~1м до полки)
                val estW = (box.width().toFloat() / imageWidth) * 0.5f
                val estH = (box.height().toFloat() / imageHeight) * 0.5f
                currentAnchors.add(
                    ArDetectionAnchor(
                        anchor = anchor,
                        label = label,
                        confidence = det.confidence,
                        classIndex = det.classIndex,
                        estimatedWidth = estW.coerceIn(0.05f, 0.5f),
                        estimatedHeight = estH.coerceIn(0.05f, 0.5f),
                        estimatedDepth = 0.10f,
                        lastSeenFrame = currentFrame,
                        framesSinceLastSeen = 0,
                    )
                )
            }
        }

        _trackedAnchors.value = currentAnchors
    }

    /**
     * Удаляет якоря, которые не были видны в последних кадрах.
     */
    fun pruneStaleAnchors() {
        val current = _trackedAnchors.value.toMutableList()
        val iterator = current.iterator()
        while (iterator.hasNext()) {
            val a = iterator.next()
            a.framesSinceLastSeen++
            if (a.framesSinceLastSeen > ANCHOR_MAX_AGE_FRAMES ||
                a.anchor.trackingState == TrackingState.STOPPED) {
                a.anchor.detach()
                iterator.remove()
            }
        }
        _trackedAnchors.value = current
    }

    fun onResume(activity: Activity) {
        try {
            if (session == null) createSession(activity)
            session?.resume()
            _arStatus.value = "AR Active"
        } catch (e: CameraNotAvailableException) {
            _arStatus.value = "Camera not available"
            Log.e(TAG, "Camera not available on resume", e)
        }
    }

    fun onPause() {
        session?.pause()
        _arStatus.value = "AR Paused"
    }

    fun onDestroy() {
        _trackedAnchors.value.forEach { it.anchor.detach() }
        _trackedAnchors.value = emptyList()
        session?.close()
        session = null
        _arStatus.value = "AR Inactive"
    }

    private fun poseDistance(a: Pose, b: Pose): Float {
        val dx = a.tx() - b.tx()
        val dy = a.ty() - b.ty()
        val dz = a.tz() - b.tz()
        return Math.sqrt((dx * dx + dy * dy + dz * dz).toDouble()).toFloat()
    }
}
