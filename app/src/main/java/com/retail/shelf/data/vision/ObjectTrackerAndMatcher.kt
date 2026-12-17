package com.retail.shelf.data.vision

import android.graphics.Rect
import android.graphics.RectF
import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.model.DetectedBarcode
import com.retail.shelf.domain.model.DetectedObjectRaw
import com.retail.shelf.domain.model.DetectedText
import com.retail.shelf.domain.model.IdentState
import com.retail.shelf.domain.model.MatchSource
import com.retail.shelf.domain.model.Point2D
import com.retail.shelf.domain.model.TrackedShelfItem
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * Maintains stable tracked shelf items across frames using IoU matching,
 * EMA box smoothing, track hysteresis, and fusion of YOLO + Barcode + OCR + AI results.
 */
@Singleton
class ObjectTrackerAndMatcher @Inject constructor(
    private val barcodeRepo: BarcodeProductRepository?,
) {
    data class Box2D(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        val width: Float get() = max(0f, right - left)
        val height: Float get() = max(0f, bottom - top)
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f

        fun intersects(other: Box2D): Boolean {
            return left < other.right && other.left < right && top < other.bottom && other.top < bottom
        }

        fun toRectF(): RectF = RectF(left, top, right, bottom)
        fun toRect(): Rect = Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())

        companion object {
            fun fromRect(r: Rect): Box2D = Box2D(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
            fun fromRectF(r: RectF): Box2D = Box2D(r.left, r.top, r.right, r.bottom)
        }
    }

    data class DetectionInput(
        val box: Box2D,
        val contourPoints: List<Point2D>,
        val label: String,
        val confidence: Float,
        val appearance: FloatArray? = null,
    )

    data class OcrInput(
        val text: String,
        val box: Box2D?,
        val language: String? = null,
    )

    data class BarcodeInput(
        val rawValue: String,
        val box: Box2D?,
    )

    data class PureTrackSnapshot(
        val trackId: Int,
        val box: Box2D,
        val contourPoints: List<Point2D>,
        val displayName: String,
        val brand: String? = null,
        val detectedPrice: Float? = null,
        val barcode: String? = null,
        val confidence: Float,
        val matchedTarget: TargetManager.TargetItem? = null,
        val matchSource: MatchSource = MatchSource.VISION,
        val firstSeenMs: Long,
        val lastUpdatedMs: Long,
        val aiVerified: Boolean = false,
        val packageSizeText: String? = null,
        val unitPriceText: String? = null,
        val isShrinkflated: Boolean = false,
        val bestValueSavingsPct: Int? = null,
        val bioBadge: String? = null,
        val isPerson: Boolean = false,
        val estimatedDistanceMeters: Float? = null,
        val velocityXPerSec: Float = 0f,
        val velocityYPerSec: Float = 0f,
        val speedMetersPerSec: Float = 0f,
        val identState: IdentState = IdentState.UNKNOWN,
        val ocrLabel: String? = null,
    )

    private data class RejectedFingerprint(
        val appearance: FloatArray,
        val aspectRatio: Float,
        val expiresAtMs: Long,
    )

    private data class InternalTrack(
        val id: Int,
        var box: Box2D,
        var contourPoints: List<Point2D>,
        var displayName: String,
        var brand: String? = null,
        var detectedPrice: Float? = null,
        var barcode: String? = null,
        var confidence: Float,
        var matchedTarget: TargetManager.TargetItem? = null,
        var matchSource: MatchSource = MatchSource.VISION,
        val firstSeenMs: Long,
        var lastUpdatedMs: Long,
        var aiVerified: Boolean = false,
        var aiName: String? = null,
        var appearance: FloatArray? = null,
        var lockedAppearance: FloatArray? = null,
        var missedFrames: Int = 0,
        var packageSizeText: String? = null,
        var bioBadge: String? = null,
        var isPerson: Boolean = false,
        var vxPxPerSec: Float = 0f,
        var vyPxPerSec: Float = 0f,
        var estimatedDistanceMeters: Float? = null,
        var speedMetersPerSec: Float = 0f,
        var identState: IdentState = IdentState.UNKNOWN,
        var aiConfirmedTargetId: String? = null,
        var nextIdentifyAllowedMs: Long = 0L,
        var ocrLabel: String? = null,
    )

    private var nextTrackId = 1
    private val tracks = mutableListOf<InternalTrack>()
    private val rejectedFingerprints = mutableListOf<RejectedFingerprint>()

    @Synchronized
    fun update(
        detections: List<DetectedObjectRaw>,
        textBlocks: List<DetectedText>,
        barcodes: List<DetectedBarcode>,
        targets: List<TargetManager.TargetItem>,
        frameWidth: Int,
        frameHeight: Int,
        nowMs: Long = System.currentTimeMillis(),
        trackTtlMs: Long = TRACK_TTL_MS,
        cameraShiftX: Float = 0f,
        cameraShiftY: Float = 0f,
        detectionAppearances: List<FloatArray?> = emptyList(),
    ): List<TrackedShelfItem> {
        val detInputs = detections.mapIndexed { idx, d ->
            DetectionInput(
                box = Box2D.fromRect(d.boundingBox),
                contourPoints = d.contourPoints,
                label = d.labels.firstOrNull() ?: "объект",
                confidence = d.confidence,
                appearance = detectionAppearances.getOrNull(idx),
            )
        }
        val ocrInputs = textBlocks.map { tb ->
            OcrInput(text = tb.text, box = tb.boundingBox?.let { Box2D.fromRect(it) }, language = tb.language)
        }
        val bcInputs = barcodes.map { bc ->
            BarcodeInput(rawValue = bc.rawValue, box = bc.boundingBox?.let { Box2D.fromRect(it) })
        }

        return updatePure(
            detections = detInputs,
            textBlocks = ocrInputs,
            barcodes = bcInputs,
            targets = targets,
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            nowMs = nowMs,
            trackTtlMs = trackTtlMs,
            cameraShiftX = cameraShiftX,
            cameraShiftY = cameraShiftY,
        ).map { t ->
            TrackedShelfItem(
                trackId = t.trackId,
                boundingBox = t.box.toRectF(),
                contourPoints = t.contourPoints,
                displayName = t.displayName,
                brand = t.brand,
                detectedPrice = t.detectedPrice,
                barcode = t.barcode,
                confidence = t.confidence,
                matchedTarget = t.matchedTarget,
                matchSource = t.matchSource,
                firstSeenMs = t.firstSeenMs,
                lastUpdatedMs = t.lastUpdatedMs,
                aiVerified = t.aiVerified,
                packageSizeText = t.packageSizeText,
                unitPriceText = t.unitPriceText,
                isShrinkflated = t.isShrinkflated,
                bestValueSavingsPct = t.bestValueSavingsPct,
                bioBadge = t.bioBadge,
                isPerson = t.isPerson,
                estimatedDistanceMeters = t.estimatedDistanceMeters,
                velocityXPerSec = t.velocityXPerSec,
                velocityYPerSec = t.velocityYPerSec,
                speedMetersPerSec = t.speedMetersPerSec,
                identState = t.identState,
                ocrLabel = t.ocrLabel,
            )
        }
    }

    @Synchronized
    fun updatePure(
        detections: List<DetectionInput>,
        textBlocks: List<OcrInput>,
        barcodes: List<BarcodeInput>,
        targets: List<TargetManager.TargetItem>,
        frameWidth: Int,
        frameHeight: Int,
        nowMs: Long = System.currentTimeMillis(),
        trackTtlMs: Long = TRACK_TTL_MS,
        cameraShiftX: Float = 0f,
        cameraShiftY: Float = 0f,
    ): List<PureTrackSnapshot> {
        // 0. Predict track positions across camera/head rotation and drop tracks that exited the frame
        if (cameraShiftX != 0f || cameraShiftY != 0f) {
            for (track in tracks) {
                track.box = Box2D(
                    track.box.left + cameraShiftX,
                    track.box.top + cameraShiftY,
                    track.box.right + cameraShiftX,
                    track.box.bottom + cameraShiftY,
                )
                if (track.contourPoints.isNotEmpty()) {
                    track.contourPoints = track.contourPoints.map { p ->
                        Point2D(p.x + cameraShiftX, p.y + cameraShiftY)
                    }
                }
            }
        }
        if (frameWidth > 0 && frameHeight > 0) {
            val frameBox = Box2D(0f, 0f, frameWidth.toFloat(), frameHeight.toFloat())
            tracks.removeAll { overlapRatio(it.box, frameBox) < MIN_IN_FRAME_RATIO }
        }

        val matchedTrackIds = HashSet<Int>()
        val usedDetectionIndices = HashSet<Int>()

        // 1. Associate detections to existing tracks by IoU + aspect ratio + visual appearance
        val pairs = ArrayList<Triple<Int, Int, Float>>()
        for (dIdx in detections.indices) {
            val det = detections[dIdx]
            val detBox = det.box
            val detAr = detBox.width / max(1f, detBox.height)
            for (tIdx in tracks.indices) {
                val track = tracks[tIdx]
                val isLocked = track.aiVerified || track.matchedTarget != null
                val minIoU = if (isLocked) AI_IOU_MATCH_THRESHOLD else IOU_MATCH_THRESHOLD
                val iou = computeIoU(detBox, track.box)
                if (iou < minIoU) continue

                val trackAr = track.box.width / max(1f, track.box.height)
                val arRatio = min(detAr, trackAr) / max(1e-3f, max(detAr, trackAr))
                if (arRatio < MIN_ASPECT_RATIO_MATCH) continue

                val refApp = track.lockedAppearance ?: track.appearance
                val appSim = if (det.appearance != null && refApp != null) {
                    val sim = AppearanceSignature.similarity(det.appearance, refApp)
                    val minApp = if (isLocked) AI_APPEARANCE_THRESHOLD else NORMAL_APPEARANCE_THRESHOLD
                    if (sim < minApp) continue
                    sim
                } else {
                    null
                }

                val score = if (appSim != null) iou * 0.65f + appSim * 0.35f else iou
                pairs.add(Triple(dIdx, tIdx, score))
            }
        }
        pairs.sortByDescending { it.third }

        for ((dIdx, tIdx, _) in pairs) {
            if (dIdx in usedDetectionIndices) continue
            val track = tracks[tIdx]
            if (track.id in matchedTrackIds) continue

            val det = detections[dIdx]
            val dtSec = (nowMs - track.lastUpdatedMs) / 1000f
            val prevCx = track.box.centerX
            val prevCy = track.box.centerY
            track.box = smoothRect(track.box, det.box, EMA_ALPHA)
            if (dtSec in 0.04f..1.5f) {
                val instVx = (track.box.centerX - prevCx) / dtSec
                val instVy = (track.box.centerY - prevCy) / dtSec
                track.vxPxPerSec = track.vxPxPerSec * 0.55f + instVx * 0.45f
                track.vyPxPerSec = track.vyPxPerSec * 0.55f + instVy * 0.45f
            } else {
                track.vxPxPerSec *= 0.5f
                track.vyPxPerSec *= 0.5f
            }
            if (det.contourPoints.isNotEmpty()) {
                track.contourPoints = det.contourPoints
            }
            if (!track.aiVerified && track.barcode == null) {
                track.displayName = det.label
            }
            if (det.appearance != null && !track.aiVerified) {
                track.appearance = track.appearance?.let { AppearanceSignature.blend(it, det.appearance) } ?: det.appearance
            }
            track.missedFrames = 0
            track.confidence = det.confidence
            track.lastUpdatedMs = nowMs

            usedDetectionIndices.add(dIdx)
            matchedTrackIds.add(track.id)
        }

        for (track in tracks) {
            if (track.id !in matchedTrackIds) {
                track.missedFrames++
            }
        }

        // 2. Spawn new tracks for unmatched detections
        for (dIdx in detections.indices) {
            if (dIdx in usedDetectionIndices) continue
            val det = detections[dIdx]
            val contour = if (det.contourPoints.isNotEmpty()) {
                det.contourPoints
            } else {
                Yolo26SegmentationDecoder.fallbackChamferContour(
                    det.box.left.toInt(),
                    det.box.top.toInt(),
                    det.box.right.toInt(),
                    det.box.bottom.toInt(),
                )
            }
            val cachedVisual = det.appearance?.let { app ->
                val ar = det.box.width / max(1f, det.box.height)
                LocalVisualProductCache.findMatch(app, ar, nowMs)
            }
            val wasRejected = cachedVisual == null && det.appearance != null && isRecentlyRejected(
                appearance = det.appearance,
                aspectRatio = det.box.width / max(1f, det.box.height),
                nowMs = nowMs,
            )
            val newTrack = InternalTrack(
                id = nextTrackId++,
                box = det.box,
                contourPoints = contour,
                displayName = cachedVisual?.productName ?: det.label,
                brand = cachedVisual?.brand,
                confidence = det.confidence,
                matchSource = if (cachedVisual != null) MatchSource.AI else MatchSource.VISION,
                firstSeenMs = nowMs,
                lastUpdatedMs = nowMs,
                aiVerified = cachedVisual != null,
                aiName = cachedVisual?.productName,
                appearance = det.appearance,
                lockedAppearance = cachedVisual?.appearance,
                packageSizeText = cachedVisual?.sizeText,
                identState = if (wasRejected) IdentState.IDENTIFIED_OTHER else IdentState.UNKNOWN,
            )
            tracks.add(newTrack)
            matchedTrackIds.add(newTrack.id)
        }

        // 3. Fuse barcodes (overlap with existing track or spawn standalone barcode track)
        for (bc in barcodes) {
            val rawTrim = bc.rawValue.trim()
            if (rawTrim.isEmpty() || rawTrim.startsWith("t2ai://") || rawTrim.startsWith("t2mission://")) continue
            val raw = OfflineBarcodeCatalog.normalizeBarcodeToGtin(rawTrim).code
            if (raw.length < 4) continue
            barcodeRepo?.prefetchIfNeeded(raw)
            val info = barcodeRepo?.getCached(raw)
            val bcBox = bc.box

            val overlappingTrack = if (bcBox != null) {
                tracks.maxByOrNull { overlapRatio(bcBox, it.box) }?.takeIf { overlapRatio(bcBox, it.box) > 0.1f }
            } else null

            if (overlappingTrack != null) {
                overlappingTrack.barcode = raw
                if (info != null) {
                    overlappingTrack.displayName = info.name
                    overlappingTrack.brand = info.brand
                }
                overlappingTrack.lastUpdatedMs = nowMs
            } else if (bcBox != null) {
                val expanded = expandBarcodeToPackageBox(bcBox, frameWidth, frameHeight)
                val existingBcTrack = tracks.firstOrNull { it.barcode == raw }
                if (existingBcTrack != null) {
                    existingBcTrack.box = smoothRect(existingBcTrack.box, expanded, EMA_ALPHA)
                    existingBcTrack.contourPoints = Yolo26SegmentationDecoder.fallbackChamferContour(
                        expanded.left.toInt(),
                        expanded.top.toInt(),
                        expanded.right.toInt(),
                        expanded.bottom.toInt(),
                    )
                    if (info != null) {
                        existingBcTrack.displayName = info.name
                        existingBcTrack.brand = info.brand
                    }
                    existingBcTrack.lastUpdatedMs = nowMs
                } else {
                    tracks.add(
                        InternalTrack(
                            id = nextTrackId++,
                            box = expanded,
                            contourPoints = Yolo26SegmentationDecoder.fallbackChamferContour(
                                expanded.left.toInt(),
                                expanded.top.toInt(),
                                expanded.right.toInt(),
                                expanded.bottom.toInt(),
                            ),
                            displayName = info?.name ?: "Штрихкод $raw",
                            brand = info?.brand,
                            barcode = raw,
                            confidence = 0.95f,
                            matchSource = MatchSource.BARCODE,
                            firstSeenMs = nowMs,
                            lastUpdatedMs = nowMs,
                        ),
                    )
                }
            }
        }

        // 4. Prune expired tracks (strict fast release for AI-locked tracks when object disappears)
        tracks.removeAll { track ->
            val ageMs = nowMs - track.lastUpdatedMs
            ageMs > trackTtlMs ||
                (track.aiVerified && (ageMs > min(trackTtlMs, AI_UNMATCHED_TTL_MS) || track.missedFrames >= 2))
        }

        // 5. Fuse OCR text + shelf price tags + match against shopping list targets
        for (track in tracks) {
            val candidateTexts = ArrayList<String>()
            candidateTexts.add(track.displayName)
            track.brand?.let { candidateTexts.add(it) }
            track.aiName?.let { candidateTexts.add(it) }

            val nearbyTextBlocks = findNearbyOcrBlocks(track.box, textBlocks)
            var railPrice: Float? = null
            var packagePrice: Float? = null
            val ocrSnippets = ArrayList<String>()
            val readableOcrPhrases = ArrayList<String>()
            val railThresholdY = track.box.bottom - track.box.height * 0.12f

            for (tb in nearbyTextBlocks) {
                val txt = tb.text.trim()
                if (txt.isEmpty()) continue
                ocrSnippets.add(txt)
                candidateTexts.add(txt)

                val isShelfRail = tb.box != null && tb.box.centerY >= railThresholdY
                if (isShelfRail) {
                    if (railPrice == null) {
                        railPrice = PriceTagParser.extractPrice(txt, requireExplicitCurrency = false)
                    }
                } else {
                    if (packagePrice == null) {
                        // On-package numbers must have explicit ₽/руб so dates & weights are never treated as prices
                        packagePrice = PriceTagParser.extractPrice(txt, requireExplicitCurrency = true)
                    }
                    val normTxt = CyrillicOcrNormalizer.normalizeUnitsAndCurrency(txt)
                    var cyrCount = 0
                    var letterCount = 0
                    for (ch in normTxt) {
                        if (ch in '\u0400'..'\u04FF') cyrCount++
                        if (ch.isLetter()) letterCount++
                    }
                    val notJustNumberPrice = cyrCount >= 2 ||
                        PriceTagParser.extractPrice(normTxt, requireExplicitCurrency = false) == null
                    if (normTxt.length in 3..36 &&
                        notJustNumberPrice &&
                        (tb.language == "ru" || cyrCount >= 2 || letterCount >= 3)
                    ) {
                        readableOcrPhrases.add(normTxt)
                    }
                }
            }

            if (readableOcrPhrases.isNotEmpty()) {
                val bestOcrLabel = readableOcrPhrases
                    .distinctBy { it.lowercase() }
                    .take(2)
                    .joinToString(" ")
                    .take(28)
                    .trim()
                if (bestOcrLabel.isNotEmpty()) {
                    track.ocrLabel = bestOcrLabel
                }
            }
            track.ocrLabel?.let { candidateTexts.add(it) }

            val parsedPrice = railPrice ?: packagePrice
            if (parsedPrice != null) {
                track.detectedPrice = parsedPrice
            }

            // Keep clean YOLO/Barcode/AI display names intact; raw OCR noise must never overwrite labels.

            val cachedInfo = track.barcode?.let { barcodeRepo?.getCached(it) }
            if (cachedInfo != null) {
                if (track.packageSizeText.isNullOrBlank() && !cachedInfo.quantity.isNullOrBlank()) {
                    track.packageSizeText = cachedInfo.quantity
                }
                track.bioBadge = ShrinkflationAndBioAnalyzer.analyzeBioProfile(
                    nutriScore = cachedInfo.nutriScore,
                    sugarPer100g = cachedInfo.sugarPer100g,
                    proteinPer100g = cachedInfo.proteinPer100g,
                    additivesCount = cachedInfo.additivesCount,
                )?.label
            }

            if (track.packageSizeText.isNullOrBlank()) {
                for (tb in nearbyTextBlocks) {
                    val m = ShrinkflationAndBioAnalyzer.extractPackageMeasure(tb.text)
                    if (m != null) {
                        track.packageSizeText = m.rawLabel
                        break
                    }
                }
            }

            track.isPerson = !track.aiVerified &&
                track.barcode == null &&
                OutfitScanner.isPersonLabel(track.displayName)

            val aiTarget = track.aiConfirmedTargetId?.let { tid ->
                targets.firstOrNull { it.id == tid }
            }
            val matched = aiTarget ?: PriceTagParser.matchTarget(candidateTexts, targets, track.barcode)
            track.matchedTarget = matched
            track.matchSource = when {
                track.aiVerified -> MatchSource.AI
                track.barcode != null && cachedInfo != null -> MatchSource.BARCODE
                matched != null && ocrSnippets.isNotEmpty() -> MatchSource.OCR
                else -> MatchSource.VISION
            }
            if (matched != null) {
                track.identState = IdentState.IDENTIFIED_TARGET
            } else if (track.identState == IdentState.IDENTIFIED_TARGET) {
                track.aiConfirmedTargetId = null
                track.identState = if (track.aiVerified) IdentState.IDENTIFIED_OTHER else IdentState.UNKNOWN
            }
        }

        // 6. Compute Anti-Shrinkflation unit prices and cross-shelf best-value savings
        val rawUnitPrices = HashMap<Int, ShrinkflationAndBioAnalyzer.UnitPriceInfo>()
        for (track in tracks) {
            val price = track.detectedPrice ?: continue
            if (price <= 0f) continue
            val measureSource = track.packageSizeText ?: track.displayName
            val measure = ShrinkflationAndBioAnalyzer.extractPackageMeasure(measureSource)
            if (measure != null) {
                rawUnitPrices[track.id] = ShrinkflationAndBioAnalyzer.computeUnitPrice(price, measure)
            }
        }
        // Compute CV pinhole distance + m/s velocity for all tracks
        for (track in tracks) {
            val dist = CvTelemetryAnalyzer.estimateDistanceMeters(
                label = track.matchedTarget?.name ?: track.displayName,
                boxHeightPx = track.box.height,
                frameHeightPx = frameHeight,
            )
            track.estimatedDistanceMeters = dist
            track.speedMetersPerSec = CvTelemetryAnalyzer.estimateSpeedMetersPerSec(
                vxPxPerSec = track.vxPxPerSec,
                vyPxPerSec = track.vyPxPerSec,
                distanceMeters = dist,
                frameHeightPx = frameHeight,
            )
        }
        val annotatedUnitPrices = ShrinkflationAndBioAnalyzer.annotateBestValue(rawUnitPrices)

        return tracks
            .sortedByDescending { (it.matchedTarget != null).compareTo(false) }
            .map { t ->
                val unitInfo = annotatedUnitPrices[t.id]
                PureTrackSnapshot(
                    trackId = t.id,
                    box = t.box,
                    contourPoints = t.contourPoints,
                    displayName = t.displayName,
                    brand = t.brand,
                    detectedPrice = t.detectedPrice,
                    barcode = t.barcode,
                    confidence = t.confidence,
                    matchedTarget = t.matchedTarget,
                    matchSource = t.matchSource,
                    firstSeenMs = t.firstSeenMs,
                    lastUpdatedMs = t.lastUpdatedMs,
                    aiVerified = t.aiVerified,
                    packageSizeText = t.packageSizeText ?: unitInfo?.measure?.rawLabel,
                    unitPriceText = unitInfo?.formatted,
                    isShrinkflated = unitInfo?.measure?.isShrinkflated == true,
                    bestValueSavingsPct = unitInfo?.bestValueSavingsPct,
                    bioBadge = t.bioBadge,
                    isPerson = t.isPerson,
                    estimatedDistanceMeters = t.estimatedDistanceMeters,
                    velocityXPerSec = t.vxPxPerSec,
                    velocityYPerSec = t.vyPxPerSec,
                    speedMetersPerSec = t.speedMetersPerSec,
                    identState = t.identState,
                    ocrLabel = t.ocrLabel,
                )
            }
    }

    @Synchronized
    fun injectAiIdentification(
        targetBox: RectF,
        productName: String,
        brand: String?,
        price: Float?,
        matchedTarget: TargetManager.TargetItem?,
        nowMs: Long = System.currentTimeMillis(),
        sizeText: String? = null,
        sourceTrackId: Int? = null,
        expectedAppearance: FloatArray? = null,
        cameraMovedSignificantly: Boolean = false,
        allowNewAppearanceLockedTrack: Boolean = false,
    ): Boolean = injectAiIdentificationPure(
        targetBox = Box2D.fromRectF(targetBox),
        productName = productName,
        brand = brand,
        price = price,
        matchedTarget = matchedTarget,
        nowMs = nowMs,
        sizeText = sizeText,
        sourceTrackId = sourceTrackId,
        expectedAppearance = expectedAppearance,
        cameraMovedSignificantly = cameraMovedSignificantly,
        allowNewAppearanceLockedTrack = allowNewAppearanceLockedTrack,
    )

    @Synchronized
    fun injectAiIdentificationPure(
        targetBox: Box2D,
        productName: String,
        brand: String?,
        price: Float?,
        matchedTarget: TargetManager.TargetItem?,
        nowMs: Long = System.currentTimeMillis(),
        sizeText: String? = null,
        sourceTrackId: Int? = null,
        expectedAppearance: FloatArray? = null,
        cameraMovedSignificantly: Boolean = false,
        allowNewAppearanceLockedTrack: Boolean = false,
    ): Boolean {
        val candidateTrack: InternalTrack? = if (sourceTrackId != null) {
            val anchored = tracks.firstOrNull { it.id == sourceTrackId } ?: return false
            if (expectedAppearance != null && anchored.appearance != null) {
                if (AppearanceSignature.similarity(expectedAppearance, anchored.appearance!!) < AI_INJECT_ANCHOR_APPEARANCE_THRESHOLD) {
                    return false
                }
            }
            anchored
        } else {
            if (cameraMovedSignificantly) return false
            tracks
                .filter { track ->
                    val iouOk = computeIoU(targetBox, track.box) >= AI_INJECT_FALLBACK_IOU_THRESHOLD
                    val appOk = if (expectedAppearance != null && track.appearance != null) {
                        AppearanceSignature.similarity(expectedAppearance, track.appearance!!) >= AI_INJECT_FALLBACK_APPEARANCE_THRESHOLD
                    } else {
                        true
                    }
                    iouOk && appOk
                }
                .maxByOrNull { computeIoU(targetBox, it.box) }
        }

        if (candidateTrack == null) {
            if (sourceTrackId == null &&
                !cameraMovedSignificantly &&
                allowNewAppearanceLockedTrack &&
                expectedAppearance != null &&
                targetBox.width >= 20f &&
                targetBox.height >= 20f
            ) {
                tracks.add(
                    InternalTrack(
                        id = nextTrackId++,
                        box = targetBox,
                        contourPoints = Yolo26SegmentationDecoder.fallbackChamferContour(
                            targetBox.left.toInt(),
                            targetBox.top.toInt(),
                            targetBox.right.toInt(),
                            targetBox.bottom.toInt(),
                        ),
                        displayName = productName,
                        brand = brand,
                        detectedPrice = price?.takeIf { it > 0f },
                        confidence = 0.96f,
                        matchedTarget = matchedTarget,
                        matchSource = MatchSource.AI,
                        firstSeenMs = nowMs,
                        lastUpdatedMs = nowMs,
                        aiVerified = true,
                        aiName = productName,
                        appearance = expectedAppearance,
                        lockedAppearance = expectedAppearance,
                        packageSizeText = sizeText?.takeIf { it.isNotBlank() },
                    ),
                )
                val aspectRatio = targetBox.width / max(1f, targetBox.height)
                LocalVisualProductCache.remember(
                    productName = productName,
                    brand = brand,
                    sizeText = sizeText,
                    appearance = expectedAppearance,
                    aspectRatio = aspectRatio,
                    nowMs = nowMs,
                )
                return true
            }
            // Never spawn an unanchored track over a stale center crop when the camera moved
            // or the original object is no longer present.
            return false
        }

        candidateTrack.displayName = productName
        candidateTrack.aiName = productName
        candidateTrack.brand = brand
        if (!sizeText.isNullOrBlank()) candidateTrack.packageSizeText = sizeText
        if (price != null && price > 0f) candidateTrack.detectedPrice = price
        candidateTrack.matchedTarget = matchedTarget
        candidateTrack.aiConfirmedTargetId = matchedTarget?.id
        candidateTrack.matchSource = MatchSource.AI
        candidateTrack.aiVerified = true
        candidateTrack.identState = if (matchedTarget != null) {
            IdentState.IDENTIFIED_TARGET
        } else {
            IdentState.IDENTIFIED_OTHER
        }
        candidateTrack.isPerson = false
        candidateTrack.lockedAppearance = expectedAppearance ?: candidateTrack.appearance
        candidateTrack.missedFrames = 0
        candidateTrack.lastUpdatedMs = nowMs

        val memApp = expectedAppearance ?: candidateTrack.appearance
        val aspectRatio = candidateTrack.box.width / max(1f, candidateTrack.box.height)
        LocalVisualProductCache.remember(
            productName = productName,
            brand = brand,
            sizeText = sizeText,
            appearance = memApp,
            aspectRatio = aspectRatio,
            nowMs = nowMs,
        )
        return true
    }

    @Synchronized
    fun clear() {
        tracks.clear()
        rejectedFingerprints.clear()
    }

    @Synchronized
    fun pendingUnknownTracks(
        frameWidth: Int,
        frameHeight: Int,
        maxCount: Int = 9,
        nowMs: Long = System.currentTimeMillis(),
    ): List<PureTrackSnapshot> {
        if (maxCount <= 0) return emptyList()
        val fcx = if (frameWidth > 0) frameWidth * 0.5f else 0f
        val fcy = if (frameHeight > 0) frameHeight * 0.5f else 0f

        return tracks
            .asSequence()
            .filter { t ->
                !t.isPerson &&
                    t.matchedTarget == null &&
                    t.identState == IdentState.UNKNOWN &&
                    t.missedFrames == 0 &&
                    nowMs >= t.nextIdentifyAllowedMs &&
                    t.box.width >= MIN_IDENTIFY_SIDE_PX &&
                    t.box.height >= MIN_IDENTIFY_SIDE_PX &&
                    (frameWidth <= 0 || (t.box.right > 0f && t.box.left < frameWidth)) &&
                    (frameHeight <= 0 || (t.box.bottom > 0f && t.box.top < frameHeight))
            }
            .sortedBy { t ->
                if (frameWidth > 0 && frameHeight > 0) {
                    val dx = t.box.centerX - fcx
                    val dy = t.box.centerY - fcy
                    dx * dx + dy * dy
                } else {
                    0f
                }
            }
            .take(maxCount)
            .map { t ->
                PureTrackSnapshot(
                    trackId = t.id,
                    box = t.box,
                    contourPoints = t.contourPoints,
                    displayName = t.displayName,
                    brand = t.brand,
                    detectedPrice = t.detectedPrice,
                    barcode = t.barcode,
                    confidence = t.confidence,
                    matchedTarget = t.matchedTarget,
                    matchSource = t.matchSource,
                    firstSeenMs = t.firstSeenMs,
                    lastUpdatedMs = t.lastUpdatedMs,
                    aiVerified = t.aiVerified,
                    packageSizeText = t.packageSizeText,
                    bioBadge = t.bioBadge,
                    isPerson = t.isPerson,
                    estimatedDistanceMeters = t.estimatedDistanceMeters,
                    velocityXPerSec = t.vxPxPerSec,
                    velocityYPerSec = t.vyPxPerSec,
                    speedMetersPerSec = t.speedMetersPerSec,
                    identState = t.identState,
                    ocrLabel = t.ocrLabel,
                )
            }
            .toList()
    }

    @Synchronized
    fun markQueued(trackIds: Collection<Int>) {
        if (trackIds.isEmpty()) return
        val idSet = trackIds.toHashSet()
        for (track in tracks) {
            if (track.id in idSet && track.identState == IdentState.UNKNOWN) {
                track.identState = IdentState.QUEUED
            }
        }
    }

    @Synchronized
    fun releaseQueued(
        trackIds: Collection<Int>,
        retryDelayMs: Long = 15_000L,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (trackIds.isEmpty()) return
        val idSet = trackIds.toHashSet()
        for (track in tracks) {
            if (track.id in idSet && track.identState == IdentState.QUEUED) {
                track.identState = IdentState.UNKNOWN
                track.nextIdentifyAllowedMs = nowMs + retryDelayMs
            }
        }
    }

    @Synchronized
    fun applyIdentification(
        trackId: Int,
        productName: String?,
        brand: String?,
        sizeText: String?,
        price: Float?,
        matchedTarget: TargetManager.TargetItem?,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val track = tracks.firstOrNull { it.id == trackId } ?: return false
        val cleanName = productName?.trim()?.takeIf { it.isNotEmpty() }

        if (matchedTarget != null) {
            track.displayName = cleanName ?: matchedTarget.name
            track.aiName = track.displayName
            if (!brand.isNullOrBlank()) track.brand = brand.trim()
            if (!sizeText.isNullOrBlank()) track.packageSizeText = sizeText.trim()
            if (price != null && price > 0f) track.detectedPrice = price
            track.matchedTarget = matchedTarget
            track.aiConfirmedTargetId = matchedTarget.id
            track.matchSource = MatchSource.AI
            track.aiVerified = true
            track.identState = IdentState.IDENTIFIED_TARGET
            track.isPerson = false
            track.lockedAppearance = track.appearance
            track.lastUpdatedMs = nowMs
            LocalVisualProductCache.remember(
                productName = track.displayName,
                brand = track.brand,
                sizeText = track.packageSizeText,
                appearance = track.appearance,
                aspectRatio = track.box.width / max(1f, track.box.height),
                nowMs = nowMs,
            )
            return true
        }

        if (cleanName != null) {
            track.displayName = cleanName
            track.aiName = cleanName
            if (!brand.isNullOrBlank()) track.brand = brand.trim()
            if (!sizeText.isNullOrBlank()) track.packageSizeText = sizeText.trim()
            if (price != null && price > 0f) track.detectedPrice = price
            track.matchSource = MatchSource.AI
            track.aiVerified = true
        }
        track.matchedTarget = null
        track.aiConfirmedTargetId = null
        track.identState = IdentState.IDENTIFIED_OTHER
        track.lastUpdatedMs = nowMs
        rememberRejected(track.appearance, track.box, nowMs)
        return true
    }

    @Synchronized
    fun purgeNonTargets() {
        for (track in tracks) {
            if (track.matchedTarget == null && track.aiConfirmedTargetId == null) {
                val wasVerified = track.aiVerified
                if (wasVerified || track.identState == IdentState.IDENTIFIED_OTHER) {
                    track.aiName = null
                    track.brand = null
                    track.packageSizeText = null
                    track.bioBadge = null
                    track.detectedPrice = null
                    track.ocrLabel = null
                    track.lockedAppearance = null
                    track.aiVerified = false
                    track.displayName = "товар"
                    track.matchSource = MatchSource.VISION
                    track.identState = IdentState.IDENTIFIED_OTHER
                }
            }
        }
    }

    @Synchronized
    fun resetCheckedNonTargetsForRescan() {
        rejectedFingerprints.clear()
        for (track in tracks) {
            if (track.matchedTarget == null && track.identState == IdentState.IDENTIFIED_OTHER) {
                track.identState = IdentState.UNKNOWN
                track.nextIdentifyAllowedMs = 0L
            }
        }
    }

    private fun isRecentlyRejected(
        appearance: FloatArray,
        aspectRatio: Float,
        nowMs: Long,
    ): Boolean {
        rejectedFingerprints.removeAll { it.expiresAtMs < nowMs }
        for (entry in rejectedFingerprints) {
            val minAr = min(aspectRatio, entry.aspectRatio)
            val maxAr = max(aspectRatio, entry.aspectRatio)
            if (maxAr <= 0f || minAr / maxAr < REJECTED_ASPECT_RATIO_MATCH) continue
            if (AppearanceSignature.similarity(appearance, entry.appearance) >= REJECTED_APPEARANCE_THRESHOLD) {
                return true
            }
        }
        return false
    }

    private fun rememberRejected(
        appearance: FloatArray?,
        box: Box2D,
        nowMs: Long,
    ) {
        if (appearance == null) return
        rejectedFingerprints.removeAll { it.expiresAtMs < nowMs }
        if (rejectedFingerprints.size >= MAX_REJECTED_FINGERPRINTS) {
            rejectedFingerprints.removeAt(0)
        }
        rejectedFingerprints.add(
            RejectedFingerprint(
                appearance = appearance,
                aspectRatio = box.width / max(1f, box.height),
                expiresAtMs = nowMs + REJECTED_FINGERPRINT_TTL_MS,
            ),
        )
    }

    private fun findNearbyOcrBlocks(box: Box2D, textBlocks: List<OcrInput>): List<OcrInput> {
        if (textBlocks.isEmpty()) return emptyList()
        val searchZone = Box2D(
            box.left - box.width * 0.12f,
            box.top - box.height * 0.05f,
            box.right + box.width * 0.12f,
            box.bottom + box.height * 0.35f,
        )
        return textBlocks.filter { tb ->
            val r = tb.box ?: return@filter false
            searchZone.intersects(r)
        }
    }

    private fun expandBarcodeToPackageBox(bcBox: Box2D, frameW: Int, frameH: Int): Box2D {
        val w = max(bcBox.width * 2.6f, frameW * 0.16f)
        val h = max(bcBox.height * 3.5f, frameH * 0.22f)
        val cx = bcBox.centerX
        val cy = bcBox.centerY
        return Box2D(
            (cx - w / 2f).coerceAtLeast(0f),
            (cy - h / 2f).coerceAtLeast(0f),
            (cx + w / 2f).coerceAtMost(frameW.toFloat()),
            (cy + h / 2f).coerceAtMost(frameH.toFloat()),
        )
    }

    private fun smoothRect(old: Box2D, current: Box2D, alpha: Float): Box2D {
        return Box2D(
            old.left + (current.left - old.left) * alpha,
            old.top + (current.top - old.top) * alpha,
            old.right + (current.right - old.right) * alpha,
            old.bottom + (current.bottom - old.bottom) * alpha,
        )
    }

    private fun computeIoU(a: Box2D, b: Box2D): Float {
        val interL = max(a.left, b.left)
        val interT = max(a.top, b.top)
        val interR = min(a.right, b.right)
        val interB = min(a.bottom, b.bottom)
        if (interR <= interL || interB <= interT) return 0f
        val interArea = (interR - interL) * (interB - interT)
        val areaA = max(1f, a.width * a.height)
        val areaB = max(1f, b.width * b.height)
        return interArea / (areaA + areaB - interArea)
    }

    private fun overlapRatio(small: Box2D, large: Box2D): Float {
        val interL = max(small.left, large.left)
        val interT = max(small.top, large.top)
        val interR = min(small.right, large.right)
        val interB = min(small.bottom, large.bottom)
        if (interR <= interL || interB <= interT) return 0f
        val interArea = (interR - interL) * (interB - interT)
        val smallArea = max(1f, small.width * small.height)
        return interArea / smallArea
    }

    companion object {
        private const val IOU_MATCH_THRESHOLD = 0.25f
        private const val AI_IOU_MATCH_THRESHOLD = 0.30f
        private const val MIN_ASPECT_RATIO_MATCH = 0.55f
        private const val MIN_IN_FRAME_RATIO = 0.35f
        private const val NORMAL_APPEARANCE_THRESHOLD = 0.62f
        private const val AI_APPEARANCE_THRESHOLD = 0.74f
        private const val AI_INJECT_ANCHOR_APPEARANCE_THRESHOLD = 0.64f
        private const val AI_INJECT_FALLBACK_IOU_THRESHOLD = 0.45f
        private const val AI_INJECT_FALLBACK_APPEARANCE_THRESHOLD = 0.68f
        private const val AI_UNMATCHED_TTL_MS = 320L
        private const val EMA_ALPHA = 0.42f
        private const val TRACK_TTL_MS = 550L
        private const val MIN_IDENTIFY_SIDE_PX = 24f
        private const val REJECTED_ASPECT_RATIO_MATCH = 0.86f
        private const val REJECTED_APPEARANCE_THRESHOLD = 0.94f
        private const val REJECTED_FINGERPRINT_TTL_MS = 20_000L
        private const val MAX_REJECTED_FINGERPRINTS = 60
    }
}
