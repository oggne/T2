package com.retail.shelf.presentation.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.retail.shelf.data.vision.VisionAnalyzer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CameraManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val visionAnalyzer: VisionAnalyzer,
) {
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private val analysisExecutor: Executor = Executors.newSingleThreadExecutor()
    private var imageCapture: ImageCapture? = null

    private var boundLifecycleOwner: LifecycleOwner? = null
    private var boundPreviewView: PreviewView? = null
    private var boundHeadless: Boolean? = null
    private var boundRotation: Int? = null
    private var boundFpsMax: Int? = null
    private var startGeneration: Int = 0

    @Synchronized
    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView?,
        headless: Boolean = false,
        targetRotation: Int = Surface.ROTATION_0,
        targetFpsMin: Int = 15,
        targetFpsMax: Int = 24,
    ) {
        val targetPreview = if (headless) null else previewView
        if (!headless && targetPreview == null) return

        if (camera != null &&
            boundLifecycleOwner === lifecycleOwner &&
            boundPreviewView === targetPreview &&
            boundHeadless == headless &&
            boundRotation == targetRotation &&
            boundFpsMax == targetFpsMax
        ) {
            return
        }

        val gen = ++startGeneration
        val existingProvider = cameraProvider
        if (existingProvider != null) {
            bindUseCases(existingProvider, lifecycleOwner, targetPreview, headless, targetRotation, targetFpsMin, targetFpsMax, gen)
            return
        }

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                runCatching {
                    val resolved = future.get()
                    synchronized(this) {
                        cameraProvider = resolved
                        if (gen == startGeneration) {
                            bindUseCases(resolved, lifecycleOwner, targetPreview, headless, targetRotation, targetFpsMin, targetFpsMax, gen)
                        }
                    }
                }.onFailure { e ->
                    Log.e("CameraManager", "Failed to get CameraProvider", e)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    @OptIn(ExperimentalCamera2Interop::class)
    @Synchronized
    private fun bindUseCases(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        targetPreview: PreviewView?,
        headless: Boolean,
        targetRotation: Int,
        targetFpsMin: Int,
        targetFpsMax: Int,
        generation: Int,
    ) {
        if (generation != startGeneration) return

        val isLandscapeRot = targetRotation == Surface.ROTATION_90 || targetRotation == Surface.ROTATION_270
        val analysisSize = if (isLandscapeRot) Size(640, 480) else Size(480, 640)

        val analysisBuilder = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setTargetRotation(targetRotation)
            .setTargetResolution(analysisSize)

        runCatching {
            Camera2Interop.Extender(analysisBuilder).setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                Range(targetFpsMin, targetFpsMax),
            )
        }

        val imageAnalysis = analysisBuilder.build().apply {
            setAnalyzer(analysisExecutor, visionAnalyzer)
        }

        val useCases = mutableListOf<UseCase>(imageAnalysis)
        if (!headless && targetPreview != null) {
            val preview = Preview.Builder()
                .build()
                .apply { setSurfaceProvider(targetPreview.surfaceProvider) }
            useCases.add(0, preview)

            val capture = ImageCapture.Builder()
                .setTargetRotation(targetRotation)
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            imageCapture = capture
            useCases.add(capture)
        } else {
            // Skip ImageCapture in headless glasses mode to reduce camera ISP power & heat
            imageCapture = null
        }

        try {
            provider.unbindAll()
            camera = provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                *useCases.toTypedArray(),
            )
            boundLifecycleOwner = lifecycleOwner
            boundPreviewView = targetPreview
            boundHeadless = headless
            boundRotation = targetRotation
            boundFpsMax = targetFpsMax
            Log.d("CameraManager", "Camera bound (headless=$headless, rot=$targetRotation, fps=$targetFpsMin..$targetFpsMax)")
        } catch (e: Exception) {
            Log.e("CameraManager", "Use case binding failed", e)
        }
    }

    @Synchronized
    fun stopCamera() {
        cameraProvider?.let {
            camera?.let { cam ->
                runCatching { cam.cameraControl.enableTorch(false) }
                runCatching { cam.cameraControl.setZoomRatio(1.0f) }
            }
        }
        startGeneration++
        runCatching { cameraProvider?.unbindAll() }
        camera = null
        imageCapture = null
        boundLifecycleOwner = null
        boundPreviewView = null
        boundHeadless = null
        boundRotation = null
        boundFpsMax = null
    }

    fun hasFlashUnit(): Boolean = camera?.cameraInfo?.hasFlashUnit() == true

    fun setTorchEnabled(enabled: Boolean): Boolean {
        val cam = camera ?: return false
        if (!cam.cameraInfo.hasFlashUnit()) return false
        return runCatching {
            cam.cameraControl.enableTorch(enabled)
            true
        }.getOrDefault(false)
    }

    fun setZoomRatio(ratio: Float) {
        val cam = camera ?: return
        runCatching {
            val state = cam.cameraInfo.zoomState.value
            val minZ = state?.minZoomRatio ?: 1.0f
            val maxZ = state?.maxZoomRatio ?: 4.0f
            cam.cameraControl.setZoomRatio(ratio.coerceIn(minZ, maxZ))
        }
    }

    fun takePhoto(
        context: Context,
        onImageCaptured: (Bitmap) -> Unit,
        onError: (Exception) -> Unit,
    ) {
        val capture = imageCapture ?: run {
            onError(IllegalStateException("Camera not bound"))
            return
        }

        capture.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val bitmap = image.toCompatBitmap()
                        val rotated = rotateBitmap(bitmap, image.imageInfo.rotationDegrees)
                        if (rotated !== bitmap) bitmap.recycle()
                        onImageCaptured(rotated)
                    } catch (e: Exception) {
                        onError(e)
                    } finally {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    onError(exception)
                }
            },
        )
    }

    private fun rotateBitmap(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun ImageProxy.toCompatBitmap(): Bitmap {
        if (format == ImageFormat.JPEG) {
            val buffer = planes[0].buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        return runCatching { toBitmap() }.getOrElse {
            val yBuffer = planes[0].buffer
            val uBuffer = planes[1].buffer
            val vBuffer = planes[2].buffer
            val ySize = yBuffer.remaining()
            val uSize = uBuffer.remaining()
            val vSize = vBuffer.remaining()
            val nv21 = ByteArray(ySize + uSize + vSize)
            yBuffer.get(nv21, 0, ySize)
            vBuffer.get(nv21, ySize, vSize)
            uBuffer.get(nv21, ySize + vSize, uSize)
            val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            val out = ByteArrayOutputStream()
            yuvImage.compressToJpeg(Rect(0, 0, width, height), 90, out)
            val jpegBytes = out.toByteArray()
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
        }
    }
}
