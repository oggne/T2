package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import com.retail.shelf.data.ar.HeadMotionTracker
import com.retail.shelf.domain.manager.DetectorBackend
import com.retail.shelf.domain.manager.DisplayMode
import com.retail.shelf.domain.manager.PowerProfile
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.manager.ThermalPolicy
import com.retail.shelf.domain.model.DetectedBarcode
import com.retail.shelf.domain.model.DetectedObjectRaw
import com.retail.shelf.domain.model.DetectedText
import kotlin.math.max
import kotlin.math.min
import com.retail.shelf.domain.model.PromoTagDetection
import com.retail.shelf.domain.model.VisionFrameResult
import com.retail.shelf.domain.model.VisionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VisionEngine @Inject constructor(
    private val detectorFactory: Yolo26DetectorFactory,
    private val textRecognizer: TextRecognizer,
    private val barcodeScanner: BarcodeScanner,
    private val tracker: ObjectTrackerAndMatcher,
    private val barcodeRepo: BarcodeProductRepository,
    private val headMotionTracker: HeadMotionTracker,
) {
    private val preprocessor = FramePreprocessor()
    private var detector: Yolo26Detector = detectorFactory.create()
    private val cyrillicRecognizer: CyrillicLineRecognizer = detectorFactory.createCyrillicRecognizer()
    private var shelfDetector: ShelfProductDetector? = null
    private var shelfDetectorReady: Boolean = false
    private var activeMode: VisionMode? = null

    private val asyncScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val snapshotLock = Any()
    private val latestSnapshot = AtomicReference<Bitmap?>(null)
    private var bestSharpBitmap: Bitmap? = null
    private var bestSharpScore: Float = 0f
    private var bestSharpTimestampMs: Long = 0L

    private val cachedOcr = AtomicReference<List<DetectedText>>(emptyList())
    private val cachedBarcodes = AtomicReference<List<DetectedBarcode>>(emptyList())
    private val cachedPromoTags = AtomicReference<List<PromoTagDetection>>(emptyList())

    private val ocrRunning = AtomicBoolean(false)
    private val barcodeRunning = AtomicBoolean(false)
    private val promoRunning = AtomicBoolean(false)
    private var lastOcrTime = 0L
    private var lastBarcodeTime = 0L
    private var lastPromoTime = 0L

    @Volatile
    private var hasPrevFramePose = false
    @Volatile
    private var prevFrameYaw = 0f
    @Volatile
    private var prevFramePitch = 0f

    @Volatile
    private var ocrCapturedYaw = 0f
    @Volatile
    private var ocrCapturedPitch = 0f
    @Volatile
    private var ocrCapturedMs = 0L

    @Volatile
    private var barcodeCapturedYaw = 0f
    @Volatile
    private var barcodeCapturedPitch = 0f
    @Volatile
    private var barcodeCapturedMs = 0L

    fun getLatestFrameSnapshot(): Bitmap? {
        synchronized(snapshotLock) {
            val nowMs = System.currentTimeMillis()
            val sharp = bestSharpBitmap
            if (sharp != null && !sharp.isRecycled && nowMs - bestSharpTimestampMs <= SHARP_WINDOW_MS) {
                return runCatching { sharp.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
            }
            val src = latestSnapshot.get() ?: return null
            return if (!src.isRecycled) {
                runCatching { src.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
            } else {
                null
            }
        }
    }

    suspend fun processFrame(
        imageProxy: ImageProxy,
        mode: VisionMode,
        runOcr: Boolean = true,
        thermalLevel: ThermalPolicy.ThermalLevel = ThermalPolicy.ThermalLevel.NORMAL,
    ): VisionFrameResult {
        val timestamp = System.currentTimeMillis()
        val profile = SettingsManager.effectivePowerProfile
        ensureDetector(mode, profile, thermalLevel)

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            return emptyResult(mode, 0, 0, timestamp, modelReady = false)
        }

        val prepared = preprocessor.prepare(imageProxy)
        if (prepared == null) {
            return emptyResult(mode, mediaImage.width, mediaImage.height, timestamp, modelReady = shelfDetectorReady || detector.isReady)
        }

        // Keep a fast live snapshot + sharpest recent frame inside a 350ms window for crisp AI scans
        val frameBitmap = prepared.sourceBitmap
        if (frameBitmap != null && !frameBitmap.isRecycled) {
            synchronized(snapshotLock) {
                val prev = latestSnapshot.getAndSet(frameBitmap)
                if (prev != null && prev !== frameBitmap && !prev.isRecycled) {
                    prev.recycle()
                }
                val sharpness = RetailShelfFilter.estimateSharpness(frameBitmap)
                val sharpExpired = timestamp - bestSharpTimestampMs > SHARP_WINDOW_MS
                if (sharpExpired || sharpness >= bestSharpScore * 0.96f || bestSharpBitmap == null || bestSharpBitmap?.isRecycled == true) {
                    val sharpCopy = runCatching { frameBitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                    if (sharpCopy != null) {
                        val oldSharp = bestSharpBitmap
                        bestSharpBitmap = sharpCopy
                        bestSharpScore = sharpness
                        bestSharpTimestampMs = timestamp
                        if (oldSharp != null && oldSharp !== sharpCopy && !oldSharp.isRecycled) {
                            oldSharp.recycle()
                        }
                    }
                }
            }
            if (thermalLevel != ThermalPolicy.ThermalLevel.CRITICAL) {
                scheduleAsyncBarcode(
                    sourceBitmap = frameBitmap,
                    nowMs = timestamp,
                    intervalMs = ThermalPolicy.effectiveBarcodeIntervalMs(profile, thermalLevel),
                )
                if (runOcr) {
                    scheduleAsyncOcr(
                        sourceBitmap = frameBitmap,
                        nowMs = timestamp,
                        intervalMs = ThermalPolicy.effectiveOcrIntervalMs(profile, thermalLevel),
                    )
                }
                if (SettingsManager.isCvTelemetryEnabled) {
                    scheduleAsyncPromoScan(
                        sourceBitmap = frameBitmap,
                        nowMs = timestamp,
                        intervalMs = ThermalPolicy.effectiveOcrIntervalMs(profile, thermalLevel),
                    )
                } else if (cachedPromoTags.get().isNotEmpty()) {
                    cachedPromoTags.set(emptyList())
                }
            }
        }

        val frameW = prepared.meta.srcWidth
        val frameH = prepared.meta.srcHeight

        val useShelfNow = shelfDetectorReady && prepared.nchwBuffer != null
        if (!useShelfNow && !detector.isReady) {
            return emptyResult(mode, frameW, frameH, timestamp, modelReady = false)
        }

        val detection = if (useShelfNow) {
            val shelfDet = shelfDetector!!.detect(prepared)
            if (SettingsManager.detectorBackend == DetectorBackend.HYBRID &&
                shelfDet.objects.size < 4 &&
                thermalLevel < ThermalPolicy.ThermalLevel.HOT &&
                ensureYoloLoaded(mode, profile, thermalLevel)
            ) {
                val yoloDet = detector.detect(prepared, mode)
                Yolo26Detector.DetectionResult(
                    objects = mergeHybridDetections(shelfDet.objects, yoloDet.objects),
                    inferenceMs = shelfDet.inferenceMs + yoloDet.inferenceMs,
                )
            } else {
                shelfDet
            }
        } else {
            detector.detect(prepared, mode)
        }

        val hFov = if (SettingsManager.displayMode == DisplayMode.GLASSES_SEETHROUGH) 36f else 55f
        val (curYaw, curPitch) = headMotionTracker.getOrientationSnapshot()
        val (shiftX, shiftY) = if (hasPrevFramePose && headMotionTracker.isTrackingActive()) {
            headMotionTracker.getUnclampedPixelShiftBetween(
                fromYawDeg = prevFrameYaw,
                fromPitchDeg = prevFramePitch,
                frameWidth = frameW.toFloat(),
                frameHeight = frameH.toFloat(),
                horizontalFovDeg = hFov,
            )
        } else {
            0f to 0f
        }
        hasPrevFramePose = headMotionTracker.isTrackingActive()
        prevFrameYaw = curYaw
        prevFramePitch = curPitch

        val ocrStale = timestamp - ocrCapturedMs > STALE_ANNOTATION_MS ||
            headMotionTracker.getAngularDeltaDegSince(ocrCapturedYaw, ocrCapturedPitch) > MAX_ANNOTATION_ROTATION_DEG
        val currentOcr = if (ocrStale) {
            cachedOcr.set(emptyList())
            emptyList()
        } else {
            cachedOcr.get()
        }

        val bcStale = timestamp - barcodeCapturedMs > STALE_ANNOTATION_MS ||
            headMotionTracker.getAngularDeltaDegSince(barcodeCapturedYaw, barcodeCapturedPitch) > MAX_ANNOTATION_ROTATION_DEG
        val currentBarcodes = if (bcStale) {
            cachedBarcodes.set(emptyList())
            emptyList()
        } else {
            cachedBarcodes.get()
        }

        val currentPromos = if (SettingsManager.isCvTelemetryEnabled) cachedPromoTags.get() else emptyList()
        val detectionAppearances = if (frameBitmap != null && !frameBitmap.isRecycled) {
            detection.objects.map { obj ->
                AppearanceSignature.extractFromBitmap(
                    bitmap = frameBitmap,
                    left = obj.boundingBox.left.toFloat(),
                    top = obj.boundingBox.top.toFloat(),
                    right = obj.boundingBox.right.toFloat(),
                    bottom = obj.boundingBox.bottom.toFloat(),
                )
            }
        } else {
            emptyList()
        }

        val tracked = tracker.update(
            detections = detection.objects,
            textBlocks = currentOcr,
            barcodes = currentBarcodes,
            targets = TargetManager.targets.toList(),
            frameWidth = frameW,
            frameHeight = frameH,
            nowMs = timestamp,
            trackTtlMs = ThermalPolicy.effectiveTrackTtlMs(profile, thermalLevel),
            cameraShiftX = shiftX,
            cameraShiftY = shiftY,
            detectionAppearances = detectionAppearances,
        )

        return VisionFrameResult(
            objects = detection.objects,
            textBlocks = currentOcr,
            barcodes = currentBarcodes,
            trackedItems = tracked,
            promoTags = currentPromos,
            frameWidth = frameW,
            frameHeight = frameH,
            timestamp = timestamp,
            mode = mode,
            inferenceMs = detection.inferenceMs,
            modelReady = true,
        )
    }

    private fun scheduleAsyncBarcode(
        sourceBitmap: Bitmap,
        nowMs: Long,
        intervalMs: Long,
    ) {
        if (nowMs - lastBarcodeTime < intervalMs) return
        if (!barcodeRunning.compareAndSet(false, true)) return
        lastBarcodeTime = nowMs

        val (capYaw, capPitch) = headMotionTracker.getOrientationSnapshot()
        val copy = runCatching { sourceBitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        if (copy == null) {
            barcodeRunning.set(false)
            return
        }

        asyncScope.launch {
            try {
                val inputImage = InputImage.fromBitmap(copy, 0)
                val fullResults = barcodeScanner.process(inputImage).await()
                val mapped = if (fullResults.isNotEmpty()) {
                    fullResults.mapNotNull { bc ->
                        val raw = bc.rawValue?.trim() ?: return@mapNotNull null
                        val code = if (raw.startsWith("t2ai://") || raw.startsWith("t2mission://")) {
                            raw
                        } else {
                            OfflineBarcodeCatalog.normalizeBarcodeToGtin(raw).code
                        }
                        DetectedBarcode(rawValue = code, format = bc.format, boundingBox = bc.boundingBox)
                    }
                } else if (copy.width >= 480 && copy.height >= 480) {
                    val cropL = (copy.width * 0.225f).toInt()
                    val cropT = (copy.height * 0.225f).toInt()
                    val cropW = (copy.width * 0.55f).toInt()
                    val cropH = (copy.height * 0.55f).toInt()
                    val centerCrop = runCatching {
                        Bitmap.createBitmap(copy, cropL, cropT, cropW, cropH)
                    }.getOrNull()
                    if (centerCrop != null) {
                        try {
                            val cropResults = barcodeScanner.process(InputImage.fromBitmap(centerCrop, 0)).await()
                            cropResults.mapNotNull { bc ->
                                val raw = bc.rawValue?.trim() ?: return@mapNotNull null
                                val code = if (raw.startsWith("t2ai://") || raw.startsWith("t2mission://")) {
                                    raw
                                } else {
                                    OfflineBarcodeCatalog.normalizeBarcodeToGtin(raw).code
                                }
                                val offsetBox = bc.boundingBox?.let { r ->
                                    Rect(r.left + cropL, r.top + cropT, r.right + cropL, r.bottom + cropT)
                                }
                                DetectedBarcode(rawValue = code, format = bc.format, boundingBox = offsetBox)
                            }
                        } finally {
                            if (!centerCrop.isRecycled) centerCrop.recycle()
                        }
                    } else {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
                if (headMotionTracker.getAngularDeltaDegSince(capYaw, capPitch) <= MAX_ASYNC_ROTATION_DEG) {
                    cachedBarcodes.set(mapped)
                    barcodeCapturedYaw = capYaw
                    barcodeCapturedPitch = capPitch
                    barcodeCapturedMs = nowMs
                }
            } catch (_: Exception) {
                // Keep last good cached barcodes
            } finally {
                if (!copy.isRecycled) copy.recycle()
                barcodeRunning.set(false)
            }
        }
    }

    private fun scheduleAsyncOcr(
        sourceBitmap: Bitmap,
        nowMs: Long,
        intervalMs: Long,
    ) {
        if (nowMs - lastOcrTime < intervalMs) return
        if (!ocrRunning.compareAndSet(false, true)) return
        lastOcrTime = nowMs

        val (capYaw, capPitch) = headMotionTracker.getOrientationSnapshot()
        val copy = runCatching { sourceBitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        if (copy == null) {
            ocrRunning.set(false)
            return
        }

        asyncScope.launch {
            try {
                val inputImage = InputImage.fromBitmap(copy, 0)
                val ocrResult = textRecognizer.process(inputImage).await()
                val fcx = copy.width * 0.5f
                val fcy = copy.height * 0.5f
                val allLines = ocrResult.textBlocks
                    .flatMap { block -> block.lines }
                    .filter { line ->
                        val box = line.boundingBox
                        box != null && box.height() >= 10 && box.width() >= 14
                    }
                val prioritized = allLines.sortedWith(
                    compareByDescending<com.google.mlkit.vision.text.Text.Line> {
                        (it.boundingBox?.height() ?: 0) >= 14
                    }.thenBy { line ->
                        val box = line.boundingBox!!
                        val dx = box.exactCenterX() - fcx
                        val dy = box.exactCenterY() - fcy
                        dx * dx + dy * dy
                    },
                )
                val mapped = ArrayList<DetectedText>(prioritized.size)
                for ((idx, line) in prioritized.withIndex()) {
                    val box = line.boundingBox ?: continue
                    if (idx < MAX_CYRILLIC_LINES) {
                        val decoded = cyrillicRecognizer.recognizeLine(copy, box)
                        if (decoded != null && CyrillicOcrDecoder.isReadableRussianLine(decoded.text, decoded.confidence)) {
                            mapped.add(
                                DetectedText(
                                    text = decoded.text,
                                    boundingBox = box,
                                    language = "ru",
                                ),
                            )
                            continue
                        }
                    }
                    mapped.add(
                        DetectedText(
                            text = line.text,
                            boundingBox = box,
                            language = line.recognizedLanguage,
                        ),
                    )
                }
                if (headMotionTracker.getAngularDeltaDegSince(capYaw, capPitch) <= MAX_ASYNC_ROTATION_DEG) {
                    cachedOcr.set(mapped)
                    ocrCapturedYaw = capYaw
                    ocrCapturedPitch = capPitch
                    ocrCapturedMs = nowMs
                }
            } catch (_: Exception) {
                // Keep last good OCR blocks
            } finally {
                if (!copy.isRecycled) copy.recycle()
                ocrRunning.set(false)
            }
        }
    }

    private fun scheduleAsyncPromoScan(
        sourceBitmap: Bitmap,
        nowMs: Long,
        intervalMs: Long,
    ) {
        if (nowMs - lastPromoTime < intervalMs) return
        if (!promoRunning.compareAndSet(false, true)) return
        lastPromoTime = nowMs

        val copy = runCatching { sourceBitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        if (copy == null) {
            promoRunning.set(false)
            return
        }

        asyncScope.launch {
            try {
                val promos = PromoTagDetector.detectFromBitmap(copy, cachedOcr.get())
                cachedPromoTags.set(promos)
            } catch (_: Exception) {
                // Keep last promo boxes
            } finally {
                if (!copy.isRecycled) copy.recycle()
                promoRunning.set(false)
            }
        }
    }

    @Synchronized
    private fun ensureDetector(
        mode: VisionMode,
        profile: PowerProfile,
        thermalLevel: ThermalPolicy.ThermalLevel,
    ) {
        val threads = if (thermalLevel >= ThermalPolicy.ThermalLevel.HOT) {
            minOf(2, profile.cpuThreads)
        } else {
            profile.cpuThreads
        }
        val backend = SettingsManager.detectorBackend
        val wantShelf = backend == DetectorBackend.HYBRID || backend == DetectorBackend.SHELF_SKU110K
        if (wantShelf) {
            val sd = shelfDetector ?: detectorFactory.createShelfDetector().also { shelfDetector = it }
            shelfDetectorReady = sd.ensureLoaded(threads)
        } else {
            shelfDetectorReady = false
        }
        preprocessor.produceNchw = shelfDetectorReady
        if (!shelfDetectorReady) {
            ensureYoloLoaded(mode, profile, thermalLevel)
        }
    }

    @Synchronized
    private fun ensureYoloLoaded(
        mode: VisionMode,
        profile: PowerProfile,
        thermalLevel: ThermalPolicy.ThermalLevel,
    ): Boolean {
        val allowGpu = profile.useGpuDelegate &&
            thermalLevel != ThermalPolicy.ThermalLevel.HOT &&
            thermalLevel != ThermalPolicy.ThermalLevel.CRITICAL
        val threads = if (thermalLevel >= ThermalPolicy.ThermalLevel.HOT) {
            minOf(2, profile.cpuThreads)
        } else {
            profile.cpuThreads
        }
        if (activeMode != mode) {
            detector.close()
            detector = detectorFactory.create()
            activeMode = mode
        }
        detector.load(mode, useGpu = allowGpu, cpuThreads = threads)
        return detector.isReady
    }

    internal fun mergeHybridDetections(
        shelfObjects: List<DetectedObjectRaw>,
        yoloObjects: List<DetectedObjectRaw>,
    ): List<DetectedObjectRaw> {
        if (yoloObjects.isEmpty()) return shelfObjects
        if (shelfObjects.isEmpty()) return yoloObjects

        val merged = shelfObjects.toMutableList()
        for (yObj in yoloObjects) {
            var bestIdx = -1
            var bestIou = 0f
            for (sIdx in shelfObjects.indices) {
                val iou = computeRectIoU(shelfObjects[sIdx].boundingBox, yObj.boundingBox)
                if (iou > bestIou) {
                    bestIou = iou
                    bestIdx = sIdx
                }
            }
            if (bestIdx >= 0 && bestIou >= 0.42f) {
                val cur = merged[bestIdx]
                val yLabel = yObj.labels.firstOrNull()
                val nextLabels = if (!yLabel.isNullOrBlank() && yLabel != "товар") {
                    yObj.labels
                } else {
                    cur.labels
                }
                val nextContours = if (yObj.contourPoints.size > cur.contourPoints.size) {
                    yObj.contourPoints
                } else {
                    cur.contourPoints
                }
                merged[bestIdx] = cur.copy(
                    contourPoints = nextContours,
                    labels = nextLabels,
                )
            } else {
                merged.add(yObj)
            }
        }
        return merged
    }

    private fun computeRectIoU(a: Rect, b: Rect): Float {
        val interL = max(a.left, b.left)
        val interT = max(a.top, b.top)
        val interR = min(a.right, b.right)
        val interB = min(a.bottom, b.bottom)
        val iw = (interR - interL).coerceAtLeast(0)
        val ih = (interB - interT).coerceAtLeast(0)
        val inter = iw.toLong() * ih.toLong()
        if (inter <= 0L) return 0f
        val areaA = (a.right - a.left).coerceAtLeast(0).toLong() * (a.bottom - a.top).coerceAtLeast(0).toLong()
        val areaB = (b.right - b.left).coerceAtLeast(0).toLong() * (b.bottom - b.top).coerceAtLeast(0).toLong()
        val union = areaA + areaB - inter
        return if (union > 0L) inter.toFloat() / union.toFloat() else 0f
    }

    data class OfflineCropResult(
        val productName: String,
        val brand: String = "",
        val size: String = "",
        val price: Float? = null,
        val barcode: String? = null,
        val matchedTarget: TargetManager.TargetItem? = null,
        val unitPriceText: String? = null,
        val isShrinkflated: Boolean = false,
        val bioBadge: String? = null,
        val hasStrongSignal: Boolean = false,
    )

    /**
     * Runs bundled on-device barcode decoding + offline OCR + Russian catalog/GS1 fallback
     * on a tapped region or center reticle crop without any network or Google Play dependency.
     */
    suspend fun analyzeCropOffline(crop: Bitmap): OfflineCropResult {
        val image = InputImage.fromBitmap(crop, 0)
        val barcodes = runCatching { barcodeScanner.process(image).await() }.getOrElse { emptyList() }
        val text = runCatching { textRecognizer.process(image).await() }.getOrNull()

        val barcode = barcodes
            .firstOrNull { !it.rawValue.isNullOrBlank() }
            ?.rawValue
            ?.trim()
            ?.let { raw ->
                if (raw.startsWith("t2ai://") || raw.startsWith("t2mission://")) {
                    raw
                } else {
                    OfflineBarcodeCatalog.normalizeBarcodeToGtin(raw).code
                }
            }
            ?.takeIf { it.length >= 6 }

        val rawLines = text?.textBlocks?.flatMap { it.lines }.orEmpty()
        var cyrillicTried = 0
        val ocrLines = rawLines.mapNotNull { line ->
            val box = line.boundingBox
            if (box != null && box.height() >= 10 && box.width() >= 14 && cyrillicTried < 8) {
                cyrillicTried++
                val decoded = cyrillicRecognizer.recognizeLine(crop, box)
                if (decoded != null && CyrillicOcrDecoder.isReadableRussianLine(decoded.text, decoded.confidence)) {
                    return@mapNotNull decoded.text.trim()
                }
            }
            line.text.trim().takeIf { it.isNotBlank() }
        }
        val combinedText = ocrLines.joinToString("\n")

        val barcodeInfo = barcode?.let { barcodeRepo.getCached(it) }
        val price = PriceTagParser.extractPrice(combinedText)

        val candidates = buildList {
            barcodeInfo?.name?.let { add(it) }
            barcodeInfo?.brand?.let { add(it) }
            addAll(ocrLines)
        }
        val targets = TargetManager.targets.toList()
        val matchedTarget = PriceTagParser.matchTarget(candidates, targets, barcode)

        val ocrMeasureText = ocrLines.firstOrNull {
            ShrinkflationAndBioAnalyzer.extractPackageMeasure(it) != null
        }
        val sizeText = listOfNotNull(
            barcodeInfo?.quantity?.takeIf { it.isNotBlank() },
            ocrMeasureText,
        ).firstOrNull().orEmpty()
        val measure = listOfNotNull(barcodeInfo?.quantity, ocrMeasureText)
            .firstNotNullOfOrNull { ShrinkflationAndBioAnalyzer.extractPackageMeasure(it) }
        val unitInfo = if (price != null && price > 0f && measure != null) {
            ShrinkflationAndBioAnalyzer.computeUnitPrice(price, measure)
        } else null
        val bioProfile = ShrinkflationAndBioAnalyzer.analyzeBioProfile(
            nutriScore = barcodeInfo?.nutriScore,
            sugarPer100g = barcodeInfo?.sugarPer100g,
            proteinPer100g = barcodeInfo?.proteinPer100g,
            additivesCount = barcodeInfo?.additivesCount,
        )

        val descriptiveOcrLine = ocrLines
            .map { CyrillicOcrNormalizer.normalizeUnitsAndCurrency(it) }
            .firstOrNull { line ->
                PriceTagParser.extractPrice(line) == null &&
                    CyrillicOcrNormalizer.isReadableDisplayLabel(line)
            }

        val resolvedName = when {
            barcodeInfo != null && !barcodeInfo.isPrefixOnly -> barcodeInfo.name
            matchedTarget != null -> matchedTarget.name
            barcodeInfo != null -> barcodeInfo.name
            descriptiveOcrLine != null -> descriptiveOcrLine
            barcode != null -> OfflineBarcodeCatalog.lookupCountry(barcode)?.let { "Штрихкод ($it)" }
                ?: "Штрихкод $barcode"
            price != null -> "Ценник ${price.toInt()} ₽"
            else -> "Объект (офлайн)"
        }

        val strongSignal = barcode != null ||
            matchedTarget != null ||
            price != null ||
            descriptiveOcrLine != null

        return OfflineCropResult(
            productName = resolvedName,
            brand = barcodeInfo?.brand.orEmpty(),
            size = sizeText,
            price = price ?: matchedTarget?.estimatedPrice?.takeIf { it > 0f },
            barcode = barcode,
            matchedTarget = matchedTarget,
            unitPriceText = unitInfo?.formatted,
            isShrinkflated = unitInfo?.measure?.isShrinkflated == true,
            bioBadge = bioProfile?.label,
            hasStrongSignal = strongSignal,
        )
    }

    private fun emptyResult(
        mode: VisionMode,
        width: Int,
        height: Int,
        timestamp: Long,
        modelReady: Boolean,
    ) = VisionFrameResult(
        objects = emptyList(),
        textBlocks = cachedOcr.get(),
        barcodes = cachedBarcodes.get(),
        trackedItems = emptyList(),
        frameWidth = width,
        frameHeight = height,
        timestamp = timestamp,
        mode = mode,
        modelReady = modelReady,
    )

    fun currentMode(): VisionMode = SettingsManager.visionMode

    companion object {
        private const val BARCODE_INTERVAL_MS = 180L
        private const val OCR_INTERVAL_MS = 350L
        private const val STALE_ANNOTATION_MS = 1500L
        private const val MAX_ANNOTATION_ROTATION_DEG = 4.5f
        private const val MAX_ASYNC_ROTATION_DEG = 6.0f
        private const val SHARP_WINDOW_MS = 350L
        private const val MAX_CYRILLIC_LINES = 10
    }
}
