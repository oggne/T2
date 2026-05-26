package com.retail.shelf.data.ar

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import com.google.ar.core.Frame
import com.google.ar.core.TrackingState
import com.retail.shelf.data.vision.FramePreprocessor
import com.retail.shelf.data.vision.Yolo26Detector
import com.retail.shelf.data.vision.Yolo26DetectorFactory
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.model.DetectedObjectRaw
import com.retail.shelf.domain.model.VisionMode
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Главный GLSurfaceView.Renderer для AR-режима.
 * Оркестрирует все компоненты: камерный фон, 3D бокс, текстовые метки, HUD.
 *
 * Порядок отрисовки каждого кадра:
 * 1. Камерный фон (без depth test)
 * 2. 3D bounding boxes на якорях (с depth test)
 * 3. Текстовые метки (billboard)
 * 4. HUD оверлей (без depth test, screen-space)
 */
class ArSceneRenderer(
    private val context: Context,
    private val arManager: ArManager,
    private val detectorFactory: Yolo26DetectorFactory,
) : GLSurfaceView.Renderer {

    companion object {
        private const val TAG = "ArSceneRenderer"
        // Цвета для рамок (RGBA)
        private val COLOR_GREEN = floatArrayOf(0.0f, 1.0f, 0.0f, 0.9f)   // LIGHT mode
        private val COLOR_CYAN = floatArrayOf(0.0f, 1.0f, 1.0f, 0.9f)    // FULL mode
    }

    private val backgroundRenderer = BackgroundRenderer()
    private val boxRenderer = BoundingBoxRenderer()
    private val labelRenderer = LabelRenderer()
    private val hudRenderer = HudOverlayRenderer()
    private val frameExtractor = ArFrameExtractor()
    private val preprocessor = FramePreprocessor()

    // YOLO-детектор для AR-режима
    private var detector: Yolo26Detector? = null
    private var detectorMode: VisionMode? = null

    private var viewportWidth = 0
    private var viewportHeight = 0

    // Временные матрицы
    private val modelMatrix = FloatArray(16)
    private val mvMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val scaleMatrix = FloatArray(16)
    private val tempMatrix = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.0f, 0.0f, 0.0f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)

        // Инициализируем все sub-рендереры
        backgroundRenderer.init(context)
        boxRenderer.init(context)
        labelRenderer.init(context)
        hudRenderer.init(context)

        // Сообщаем ARCore ID текстуры для камеры
        arManager.getSession()?.setCameraTextureName(backgroundRenderer.textureId)

        Log.i(TAG, "Surface created, renderers initialized")
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width
        viewportHeight = height
        GLES30.glViewport(0, 0, width, height)

        // Сообщаем ARCore о геометрии дисплея
        val rotation = if (context is android.app.Activity) {
            @Suppress("DEPRECATION")
            context.windowManager.defaultDisplay.rotation
        } else 0
        arManager.setDisplayGeometry(rotation, width, height)

        Log.i(TAG, "Surface changed: ${width}x${height}, rotation=$rotation")
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // 1. Получаем ARCore frame
        val frame = arManager.update() ?: return
        val camera = frame.camera

        // 2. Рисуем камерный фон
        backgroundRenderer.draw(frame, SettingsManager.isRedFilterEnabled)

        // Если камера не отслеживается — рисуем только фон + HUD
        if (camera.trackingState != TrackingState.TRACKING) {
            hudRenderer.draw(viewportWidth, viewportHeight)
            return
        }

        // 3. Получаем матрицы проекции и вида из ARCore
        camera.getProjectionMatrix(arManager.projectionMatrix, 0, 0.1f, 100.0f)
        camera.getViewMatrix(arManager.viewMatrix, 0)

        // 4. Извлекаем кадр для YOLO (с throttling)
        val mode = SettingsManager.visionMode
        if (frameExtractor.shouldProcess(mode.throttleMs)) {
            processDetections(frame, mode)
        }

        // 5. Убираем устаревшие якоря
        arManager.pruneStaleAnchors()

        // 6. Рисуем 3D bounding boxes и метки на якорях
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        val boxColor = if (mode == VisionMode.FULL) COLOR_CYAN else COLOR_GREEN

        val anchors = arManager.trackedAnchors.value
        for (anchorData in anchors) {
            val anchor = anchorData.anchor
            if (anchor.trackingState != TrackingState.TRACKING) continue

            // Model matrix из позы якоря
            anchor.pose.toMatrix(modelMatrix, 0)

            // Масштабируем под размер объекта
            Matrix.setIdentityM(scaleMatrix, 0)
            Matrix.scaleM(scaleMatrix, 0,
                anchorData.estimatedWidth,
                anchorData.estimatedHeight,
                anchorData.estimatedDepth
            )

            // Model × Scale
            Matrix.multiplyMM(tempMatrix, 0, modelMatrix, 0, scaleMatrix, 0)

            // View × Model
            Matrix.multiplyMM(mvMatrix, 0, arManager.viewMatrix, 0, tempMatrix, 0)

            // Projection × View × Model
            Matrix.multiplyMM(mvpMatrix, 0, arManager.projectionMatrix, 0, mvMatrix, 0)

            // Рисуем wireframe бокс
            boxRenderer.draw(mvpMatrix, boxColor)

            // Рисуем текстовую метку над боксом
            val confPct = (anchorData.confidence * 100).toInt()
            val labelText = "${anchorData.label.uppercase()} $confPct%"
            labelRenderer.draw(
                arManager.viewMatrix,
                arManager.projectionMatrix,
                anchor.pose,
                labelText,
                yOffset = anchorData.estimatedHeight / 2f + 0.05f
            )
        }

        // 7. HUD оверлей (последний, без depth test)
        hudRenderer.draw(viewportWidth, viewportHeight)
    }

    /**
     * Извлекает Bitmap из ARCore frame, прогоняет через YOLO,
     * проецирует детекции в 3D.
     */
    private fun processDetections(frame: Frame, mode: VisionMode) {
        val bitmap = frameExtractor.extractBitmap(frame) ?: return

        // Ленивая инициализация/переключение детектора
        ensureDetector(mode)
        val det = detector ?: return

        try {
            val prepared = preprocessor.prepare(bitmap, 0)
            val result = det.detect(prepared, mode, confidenceThreshold = 0.30f)

            if (result.objects.isNotEmpty()) {
                arManager.projectDetections(
                    frame = frame,
                    detections = result.objects,
                    imageWidth = bitmap.width,
                    imageHeight = bitmap.height,
                    viewWidth = viewportWidth,
                    viewHeight = viewportHeight,
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "YOLO detection failed in AR mode", e)
        } finally {
            bitmap.recycle()
        }
    }

    private fun ensureDetector(mode: VisionMode) {
        if (detectorMode != mode || detector == null) {
            detector?.close()
            detector = detectorFactory.create().also { it.load(mode) }
            detectorMode = mode
        }
    }
}
