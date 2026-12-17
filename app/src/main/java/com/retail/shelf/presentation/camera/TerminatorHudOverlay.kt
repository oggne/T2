package com.retail.shelf.presentation.camera

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.retail.shelf.data.ar.HeadMotionTracker
import com.retail.shelf.data.vision.CvTelemetryAnalyzer
import com.retail.shelf.domain.manager.CameraFxMode
import com.retail.shelf.domain.manager.DisplayMode
import com.retail.shelf.domain.manager.GlassesCalibration
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.model.IdentState
import com.retail.shelf.domain.model.MatchSource
import com.retail.shelf.domain.model.Point2D
import com.retail.shelf.domain.model.PromoTagDetection
import com.retail.shelf.domain.model.TrackedShelfItem
import com.retail.shelf.domain.model.VisionFrameResult
import com.retail.shelf.presentation.theme.T2Colors
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cinema-grade Terminator T2 Visor HUD + Laser-Illuminated Volumetric 3D Scan Mask.
 * Optimized for both INMO Air 3 optical waveguides (pure #000000 transparent) and Android phones.
 */
@Composable
fun TerminatorHudOverlay(
    visionFrame: VisionFrameResult?,
    displayMode: DisplayMode,
    calibration: GlassesCalibration,
    headMotionTracker: HeadMotionTracker,
    isScanning: Boolean,
    selectedTrackId: Int?,
    topBarClearancePx: Float = 210f,
    leftEdgeClearancePx: Float = 0f,
    cameraFxMode: CameraFxMode = CameraFxMode.NORMAL,
    cvTelemetryEnabled: Boolean = false,
    onTapItem: (TrackedShelfItem) -> Unit,
    onTapEmpty: (Offset, Size) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Power-capped frame clock (~25 FPS in ECO_GLASSES, ~50 FPS BALANCED) instead of 120 FPS VSync burn
    var frameClockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            frameClockMs = System.currentTimeMillis()
            delay(SettingsManager.effectivePowerProfile.hudFrameDelayMs.coerceAtLeast(16L))
        }
    }

    val sweepPhase = ((frameClockMs % 2900L).toFloat() / 1450f)
    val scanSweep = if (sweepPhase <= 1f) sweepPhase else 2f - sweepPhase
    val pulsePhase = ((frameClockMs % 2200L).toFloat() / 1100f)
    val reticlePulse = 0.65f + 0.35f * (if (pulsePhase <= 1f) pulsePhase else 2f - pulsePhase)
    val radarAngle = ((frameClockMs % 1400L).toFloat() / 1400f) * 360f
    val blinkPhase = ((frameClockMs % 1400L).toFloat() / 700f)
    val blinkClock = if (blinkPhase <= 1f) blinkPhase else 2f - blinkPhase

    val activePalette = T2Colors.activePalette
    val titlePaint = remember(activePalette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activePalette.core.toArgb()
            textSize = 31f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
            letterSpacing = 0.06f
        }
    }
    val metaPaint = remember(activePalette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activePalette.textSecondary.toArgb()
            textSize = 21f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
            letterSpacing = 0.08f
        }
    }
    val subPaint = remember(activePalette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activePalette.bright.toArgb()
            textSize = 19f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
            letterSpacing = 0.05f
        }
    }
    val pricePaint = remember(activePalette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activePalette.core.toArgb()
            textSize = 26f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
        }
    }
    val microPaint = remember(activePalette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activePalette.core.copy(alpha = 0.88f).toArgb()
            textSize = 21f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
            letterSpacing = 0.05f
        }
    }
    val compassPaint = remember(activePalette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activePalette.bright.copy(alpha = 0.62f).toArgb()
            textSize = 20f
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
        }
    }
    val tagBgPaint = remember(activePalette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activePalette.obsidian.copy(alpha = 0.86f).toArgb()
            style = Paint.Style.FILL
        }
    }
    val tagBorderPaint = remember(activePalette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activePalette.accent.copy(alpha = 0.75f).toArgb()
            style = Paint.Style.STROKE
            strokeWidth = 2.0f
        }
    }
    val pricePillBgPaint = remember(activePalette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activePalette.accent.copy(alpha = 0.90f).toArgb()
            style = Paint.Style.FILL
        }
    }

    val pathMeasure = remember { PathMeasure() }
    val tracedContourPath = remember { Path() }
    val mappedHitBoxes = remember { mutableListOf<Pair<TrackedShelfItem, RectF>>() }
    val placedCalloutRects = remember { mutableListOf<RectF>() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(visionFrame, displayMode, calibration) {
                detectTapGestures { tap ->
                    val hit = mappedHitBoxes.lastOrNull { (_, rect) ->
                        rect.contains(tap.x, tap.y)
                    }
                    if (hit != null) {
                        onTapItem(hit.first)
                    } else {
                        onTapEmpty(tap, Size(size.width.toFloat(), size.height.toFloat()))
                    }
                }
            },
    ) {
        @Suppress("UNUSED_EXPRESSION")
        frameClockMs

        val canvasW = size.width
        val canvasH = size.height
        val nowMs = frameClockMs

        // 1. Phone-only subtle peripheral optical vignette + optional CRT scanlines (NEVER on INMO Air 3 waveguides)
        if (displayMode == DisplayMode.PHONE_PASSTHROUGH) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Transparent,
                        Color(0x52080000),
                    ),
                    center = Offset(canvasW / 2f, canvasH / 2f),
                    radius = max(canvasW, canvasH) * 0.72f,
                ),
            )
            if (cameraFxMode != CameraFxMode.NORMAL) {
                val step = 6.dp.toPx()
                val scanColor = T2Colors.RedBright.copy(alpha = 0.055f)
                var y = 0f
                while (y < canvasH) {
                    drawLine(scanColor, Offset(0f, y), Offset(canvasW, y), 1f)
                    y += step
                }
            }
        }

        // 2. Clean 3DoF Azimuth Compass Ribbon + Subtle Pitch Scale + Optical Aperture Reticle
        val yawDeg = headMotionTracker.getCurrentYawDeg()
        val pitchDeg = headMotionTracker.getCurrentPitchDeg()
        drawAzimuthCompass(canvasW, topBarClearancePx, yawDeg, compassPaint)
        drawPitchLadder(canvasH, pitchDeg, leftEdgeClearancePx)
        drawPrecisionApertureReticle(canvasW, canvasH, reticlePulse, isScanning, radarAngle)

        if (cvTelemetryEnabled) {
            drawCyberdyneCodeColumn(
                xLeft = max(36.dp.toPx(), leftEdgeClearancePx + 28.dp.toPx()),
                canvasH = canvasH,
                tickEpoch = frameClockMs / 450L,
                codePaint = compassPaint,
            )
        }

        val frame = visionFrame ?: return@Canvas
        if (frame.frameWidth <= 0 || frame.frameHeight <= 0) return@Canvas

        val showAllContours = SettingsManager.isShowAllContoursEnabled
        if (showAllContours && cvTelemetryEnabled) {
            val diagText = "КОНТУРЫ: ${frame.trackedItems.size} (СЫРЫХ: ${frame.objects.size}) · ${SettingsManager.detectorBackend.shortRu} · ${frame.inferenceMs}МС"
            drawContext.canvas.nativeCanvas.drawText(
                diagText,
                canvasW * 0.5f,
                topBarClearancePx + 32.dp.toPx(),
                compassPaint,
            )
        }

        val fovDeg = when {
            displayMode == DisplayMode.GLASSES_SEETHROUGH -> 36f
            canvasW > canvasH -> 68f
            else -> 54f
        }
        val imuShift = headMotionTracker.getPixelShiftSince(
            frameTimestampMs = frame.timestamp,
            screenWidth = canvasW,
            screenHeight = canvasH,
            horizontalFovDeg = fovDeg,
        )

        val mapper = createCoordinateMapper(
            srcW = frame.frameWidth.toFloat(),
            srcH = frame.frameHeight.toFloat(),
            canvasW = canvasW,
            canvasH = canvasH,
            mode = displayMode,
            calibration = calibration,
            imuShift = imuShift,
        )

        mappedHitBoxes.clear()
        placedCalloutRects.clear()
        if (cvTelemetryEnabled && frame.promoTags.isNotEmpty()) {
            for (promo in frame.promoTags) {
                val pRect = mapper.mapRect(RectF(promo.boundingBox))
                if (pRect.width() < 18f || pRect.height() < 12f) continue
                drawPromoTagHighlight(promo, pRect, microPaint, tagBgPaint)
            }
        }
        val ordered = frame.trackedItems.sortedBy {
            it.matchedTarget != null || it.trackId == selectedTrackId ||
                (it.aiVerified && it.identState != IdentState.IDENTIFIED_OTHER)
        }
        val multiTargetIds = ordered
            .filter { it.matchedTarget != null }
            .sortedBy { it.boundingBox.centerX() }
            .map { it.trackId }
        val frameCenterX = frame.frameWidth * 0.5f
        val frameCenterY = frame.frameHeight * 0.5f
        val labelIds = ordered
            .asSequence()
            .filter { item ->
                val prio = item.matchedTarget != null ||
                    item.trackId == selectedTrackId ||
                    (item.aiVerified && item.identState != IdentState.IDENTIFIED_OTHER)
                if (prio) {
                    false
                } else if (showAllContours) {
                    true
                } else {
                    item.identState == IdentState.UNKNOWN || item.identState == IdentState.QUEUED
                }
            }
            .sortedBy { item ->
                val dx = item.boundingBox.centerX() - frameCenterX
                val dy = item.boundingBox.centerY() - frameCenterY
                dx * dx + dy * dy
            }
            .take(if (showAllContours) 24 else 15)
            .map { it.trackId }
            .toHashSet()

        for (item in ordered) {
            val mappedBox = mapper.mapRect(item.boundingBox)
            if (mappedBox.width() < 16f || mappedBox.height() < 16f) continue
            mappedHitBoxes.add(item to mappedBox)

            val isPriority = item.matchedTarget != null ||
                item.trackId == selectedTrackId ||
                (item.aiVerified && item.identState != IdentState.IDENTIFIED_OTHER)
            val targetIndex = if (multiTargetIds.size >= 2) {
                multiTargetIds.indexOf(item.trackId).takeIf { it >= 0 }?.plus(1)
            } else {
                null
            }
            if (cvTelemetryEnabled) {
                drawCvVectorAndBiometrics(
                    item = item,
                    mappedBox = mappedBox,
                    frameHeightPx = frame.frameHeight,
                    subPaint = subPaint,
                    tagBgPaint = tagBgPaint,
                )
            }
            if (isPriority) {
                val mappedContour = item.contourPoints.map { pt -> mapper.mapPoint(pt) }
                val lockAgeMs = (nowMs - item.firstSeenMs).coerceAtLeast(0L)
                drawCinemaTargetContourAnd3DScan(
                    item = item,
                    mappedBox = mappedBox,
                    contour = mappedContour,
                    scanSweep = scanSweep,
                    pulse = reticlePulse,
                    blinkClock = blinkClock,
                    lockAgeMs = lockAgeMs,
                    targetIndex = targetIndex,
                    isFocused = (item.trackId == selectedTrackId),
                    placedCalloutRects = placedCalloutRects,
                    pathMeasure = pathMeasure,
                    tracedPath = tracedContourPath,
                    cvTelemetryEnabled = cvTelemetryEnabled,
                    titlePaint = titlePaint,
                    metaPaint = metaPaint,
                    subPaint = subPaint,
                    pricePaint = pricePaint,
                    tagBgPaint = tagBgPaint,
                    tagBorderPaint = tagBorderPaint,
                    pricePillBgPaint = pricePillBgPaint,
                )
            } else {
                val mappedContour = if (showAllContours || item.contourPoints.size > 8) {
                    item.contourPoints.map { pt -> mapper.mapPoint(pt) }
                } else {
                    emptyList()
                }
                drawSecondaryOpticalTag(
                    item = item,
                    mappedBox = mappedBox,
                    contour = mappedContour,
                    showAllContours = showAllContours,
                    showIdPill = item.trackId in labelIds,
                    pulse = reticlePulse,
                    cvTelemetryEnabled = cvTelemetryEnabled,
                    microPaint = microPaint,
                    tagBgPaint = tagBgPaint,
                    tagBorderPaint = tagBorderPaint,
                )
            }
        }
    }
}

private class FrameToCanvasMapper(
    private val scale: Float,
    private val offsetX: Float,
    private val offsetY: Float,
) {
    fun mapPoint(p: Point2D): Offset = Offset(p.x * scale + offsetX, p.y * scale + offsetY)

    fun mapRect(r: RectF): RectF = RectF(
        r.left * scale + offsetX,
        r.top * scale + offsetY,
        r.right * scale + offsetX,
        r.bottom * scale + offsetY,
    )
}

private fun createCoordinateMapper(
    srcW: Float,
    srcH: Float,
    canvasW: Float,
    canvasH: Float,
    mode: DisplayMode,
    calibration: GlassesCalibration,
    imuShift: Offset,
): FrameToCanvasMapper {
    return if (mode == DisplayMode.GLASSES_SEETHROUGH) {
        val crop = calibration.fovCrop.coerceIn(0.20f, 1.0f)
        val scale = max(canvasW / (srcW * crop), canvasH / (srcH * crop))
        val scaledW = srcW * scale
        val scaledH = srcH * scale
        val offsetX = (canvasW - scaledW) / 2f + calibration.offsetX * canvasW + imuShift.x
        val offsetY = (canvasH - scaledH) / 2f + calibration.offsetY * canvasH + imuShift.y
        FrameToCanvasMapper(scale, offsetX, offsetY)
    } else {
        val scale = max(canvasW / srcW, canvasH / srcH)
        val scaledW = srcW * scale
        val scaledH = srcH * scale
        val offsetX = (canvasW - scaledW) / 2f + imuShift.x
        val offsetY = (canvasH - scaledH) / 2f + imuShift.y
        FrameToCanvasMapper(scale, offsetX, offsetY)
    }
}

private fun DrawScope.drawAzimuthCompass(
    canvasW: Float,
    yTop: Float,
    yawDeg: Float,
    compassPaint: Paint,
) {
    val cx = canvasW / 2f
    val ribbonHalfW = min(130.dp.toPx(), canvasW * 0.28f)
    val pxPerDeg = ribbonHalfW / 28f
    val normYaw = ((yawDeg % 360f) + 360f) % 360f

    // Hairline baseline
    drawLine(
        color = T2Colors.RedHairline,
        start = Offset(cx - ribbonHalfW, yTop),
        end = Offset(cx + ribbonHalfW, yTop),
        strokeWidth = 0.8.dp.toPx(),
    )

    val startDeg = (normYaw - 28f).toInt()
    val endDeg = (normYaw + 28f).toInt()
    for (deg in startDeg..endDeg) {
        if (deg % 5 != 0) continue
        val x = cx + (deg - normYaw) * pxPerDeg
        if (x < cx - ribbonHalfW || x > cx + ribbonHalfW) continue
        val isMajor = deg % 15 == 0
        val tickH = if (isMajor) 7.dp.toPx() else 3.5.dp.toPx()
        drawLine(
            color = if (isMajor) T2Colors.RedBright.copy(alpha = 0.65f) else T2Colors.RedHairline,
            start = Offset(x, yTop),
            end = Offset(x, yTop + tickH),
            strokeWidth = if (isMajor) 1.2.dp.toPx() else 0.8.dp.toPx(),
        )
        if (isMajor) {
            val displayDeg = ((deg % 360) + 360) % 360
            val label = when (displayDeg) {
                0 -> "N"
                90 -> "E"
                180 -> "S"
                270 -> "W"
                else -> "${displayDeg}°"
            }
            drawContext.canvas.nativeCanvas.drawText(label, x, yTop + 17.dp.toPx(), compassPaint)
        }
    }

    // Center index caret
    val caret = Path().apply {
        moveTo(cx, yTop - 1.dp.toPx())
        lineTo(cx - 4.dp.toPx(), yTop - 6.dp.toPx())
        lineTo(cx + 4.dp.toPx(), yTop - 6.dp.toPx())
        close()
    }
    drawPath(caret, color = T2Colors.RedBright.copy(alpha = 0.85f))
}

private fun DrawScope.drawPitchLadder(
    canvasH: Float,
    pitchDeg: Float,
    leftEdgeClearancePx: Float = 0f,
) {
    val xBase = max(16.dp.toPx(), leftEdgeClearancePx + 8.dp.toPx())
    val cy = canvasH * 0.5f
    val halfH = min(84.dp.toPx(), canvasH * 0.14f)
    val pxPerDeg = halfH / 20f
    val clampedPitch = pitchDeg.coerceIn(-60f, 60f)

    val startDeg = (clampedPitch - 20f).roundToInt()
    val endDeg = (clampedPitch + 20f).roundToInt()
    for (deg in startDeg..endDeg) {
        if (deg % 5 != 0) continue
        val y = cy + (deg - clampedPitch) * pxPerDeg
        if (y < cy - halfH || y > cy + halfH) continue
        val isZero = deg == 0
        val len = if (isZero) 11.dp.toPx() else if (deg % 10 == 0) 7.dp.toPx() else 4.dp.toPx()
        drawLine(
            color = if (isZero) T2Colors.RedBright.copy(alpha = 0.5f) else T2Colors.RedSubtle,
            start = Offset(xBase, y),
            end = Offset(xBase + len, y),
            strokeWidth = if (isZero) 1.4.dp.toPx() else 0.8.dp.toPx(),
        )
    }
}

private fun DrawScope.drawPrecisionApertureReticle(
    w: Float,
    h: Float,
    pulse: Float,
    isScanning: Boolean,
    radarAngle: Float,
) {
    val cx = w / 2f
    val cy = h / 2f
    val baseRadius = if (isScanning) 30.dp.toPx() else 19.dp.toPx()
    val ringColor = T2Colors.RedBright.copy(alpha = (if (isScanning) 0.82f else 0.45f) * pulse)
    val thinStroke = 1.1.dp.toPx()

    // 4 segmented arcs forming a crisp optical aperture
    val topLeft = Offset(cx - baseRadius, cy - baseRadius)
    val arcSize = Size(baseRadius * 2f, baseRadius * 2f)
    for (q in 0 until 4) {
        val start = q * 90f + 16f + (if (isScanning) radarAngle else 0f)
        drawArc(
            color = ringColor,
            startAngle = start,
            sweepAngle = 58f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = thinStroke, cap = StrokeCap.Round),
        )
    }

    // 4 outer precision hairline ticks
    val tickInner = baseRadius + 3.dp.toPx()
    val tickOuter = baseRadius + 8.dp.toPx()
    drawLine(ringColor, Offset(cx - tickOuter, cy), Offset(cx - tickInner, cy), thinStroke)
    drawLine(ringColor, Offset(cx + tickInner, cy), Offset(cx + tickOuter, cy), thinStroke)
    drawLine(ringColor, Offset(cx, cy - tickOuter), Offset(cx, cy - tickInner), thinStroke)
    drawLine(ringColor, Offset(cx, cy + tickInner), Offset(cx, cy + tickOuter), thinStroke)

    // Center focal dot
    drawCircle(
        color = if (isScanning) T2Colors.RedCore else T2Colors.RedBright.copy(alpha = 0.7f),
        radius = if (isScanning) 2.2.dp.toPx() else 1.5.dp.toPx(),
        center = Offset(cx, cy),
    )

    if (isScanning) {
        val innerR = baseRadius * 0.64f
        drawArc(
            color = T2Colors.RedCore.copy(alpha = 0.75f),
            startAngle = -radarAngle * 1.4f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(cx - innerR, cy - innerR),
            size = Size(innerR * 2f, innerR * 2f),
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
        )
        drawArc(
            color = T2Colors.RedCore.copy(alpha = 0.75f),
            startAngle = -radarAngle * 1.4f + 180f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(cx - innerR, cy - innerR),
            size = Size(innerR * 2f, innerR * 2f),
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawSecondaryOpticalTag(
    item: TrackedShelfItem,
    mappedBox: RectF,
    contour: List<Offset>,
    showAllContours: Boolean,
    showIdPill: Boolean,
    pulse: Float,
    cvTelemetryEnabled: Boolean,
    microPaint: Paint,
    tagBgPaint: Paint,
    tagBorderPaint: Paint,
) {
    if (item.identState == IdentState.IDENTIFIED_OTHER && !showAllContours) {
        drawCircle(
            color = T2Colors.Red.copy(alpha = 0.22f),
            radius = 3.dp.toPx(),
            center = Offset(mappedBox.centerX(), mappedBox.centerY()),
        )
        return
    }

    val l = mappedBox.left
    val t = mappedBox.top
    val r = mappedBox.right
    val b = mappedBox.bottom
    val hasOrganicContour = contour.size > 8

    if (showAllContours || hasOrganicContour) {
        val contourPath = Path()
        if (contour.size >= 3) {
            contourPath.moveTo(contour[0].x, contour[0].y)
            for (i in 1 until contour.size) {
                contourPath.lineTo(contour[i].x, contour[i].y)
            }
            contourPath.close()
        } else {
            contourPath.addRect(androidx.compose.ui.geometry.Rect(l, t, r, b))
        }
        when (item.identState) {
            IdentState.QUEUED -> {
                drawPath(
                    path = contourPath,
                    color = T2Colors.Red.copy(alpha = 0.06f * pulse),
                )
                drawPath(
                    path = contourPath,
                    color = T2Colors.Red.copy(alpha = 0.24f * pulse),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawPath(
                    path = contourPath,
                    color = T2Colors.RedCore.copy(alpha = 0.92f * pulse),
                    style = Stroke(
                        width = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 8f), phase = pulse * 30f),
                    ),
                )
            }
            IdentState.IDENTIFIED_OTHER -> {
                drawPath(
                    path = contourPath,
                    color = T2Colors.Red.copy(alpha = 0.045f),
                )
                drawPath(
                    path = contourPath,
                    color = T2Colors.Red.copy(alpha = 0.46f),
                    style = Stroke(
                        width = 1.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                    ),
                )
            }
            else -> {
                drawPath(
                    path = contourPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            T2Colors.Red.copy(alpha = 0.08f),
                            T2Colors.Red.copy(alpha = 0.16f),
                            T2Colors.Red.copy(alpha = 0.09f),
                        ),
                        startY = t,
                        endY = b,
                    ),
                )
                drawPath(
                    path = contourPath,
                    color = T2Colors.Red.copy(alpha = 0.22f),
                    style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawPath(
                    path = contourPath,
                    color = T2Colors.RedBright.copy(alpha = 0.85f),
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }

    if (!hasOrganicContour) {
        val len = min(mappedBox.width(), mappedBox.height()).coerceAtMost(24.dp.toPx()) * 0.28f
        val stroke = 1.1.dp.toPx()
        val color = when {
            showAllContours && item.identState == IdentState.IDENTIFIED_OTHER -> T2Colors.Red.copy(alpha = 0.28f)
            showAllContours -> T2Colors.RedBright.copy(alpha = 0.55f)
            else -> T2Colors.Red.copy(alpha = 0.34f)
        }

        // Minimalist corner brackets only when falling back to chamfered boxes
        drawLine(color, Offset(l, t), Offset(l + len, t), stroke)
        drawLine(color, Offset(l, t), Offset(l, t + len), stroke)

        drawLine(color, Offset(r, t), Offset(r - len, t), stroke)
        drawLine(color, Offset(r, t), Offset(r, t + len), stroke)

        drawLine(color, Offset(l, b), Offset(l + len, b), stroke)
        drawLine(color, Offset(l, b), Offset(l, b - len), stroke)

        drawLine(color, Offset(r, b), Offset(r - len, b), stroke)
        drawLine(color, Offset(r, b), Offset(r, b - len), stroke)
    }

    val priceStr = item.detectedPrice?.let { "${it.toInt()}₽" } ?: ""
    val unitStr = item.unitPriceText?.let { " · $it" } ?: ""
    val distStr = if (cvTelemetryEnabled && item.estimatedDistanceMeters != null) {
        String.format(Locale.US, " · %.1fM", item.estimatedDistanceMeters)
    } else ""

    val label = when {
        item.isPerson -> "ЧЕЛОВЕК · СКАН ОДЕЖДЫ$distStr"
        item.identState == IdentState.QUEUED -> if (showIdPill) "#${item.trackId} · AI..." else return
        item.barcode != null -> {
            val head = item.displayName.uppercase().take(16)
            val shortBc = item.barcode.takeLast(6)
            "$head · ШК $shortBc${if (priceStr.isNotEmpty()) " · $priceStr" else ""}$unitStr"
        }
        !item.ocrLabel.isNullOrBlank() -> {
            val ocrUp = item.ocrLabel.uppercase().take(20)
            "$ocrUp${if (priceStr.isNotEmpty()) " · $priceStr" else ""}$unitStr"
        }
        showAllContours && item.identState == IdentState.IDENTIFIED_OTHER -> {
            if (!showIdPill) return
            val knownName = item.displayName
                .takeIf { it.isNotBlank() && !it.equals("товар", true) && !it.equals("объект", true) }
            if (knownName != null) {
                "#${item.trackId} · ${knownName.uppercase().take(14)}"
            } else {
                "#${item.trackId} · ПРОВЕРЕН"
            }
        }
        showAllContours -> {
            if (!showIdPill) return
            val rawTag = item.displayName.uppercase().take(12)
            val confPct = (item.confidence * 100f).roundToInt().coerceIn(1, 99)
            val pricePart = if (priceStr.isNotEmpty()) " $priceStr" else ""
            "#${item.trackId} · $rawTag ${confPct}%$pricePart"
        }
        item.detectedPrice != null && !cvTelemetryEnabled -> "$priceStr$unitStr".trim()
        cvTelemetryEnabled -> "${item.displayName.uppercase().take(15)}${if (priceStr.isNotEmpty()) " · $priceStr" else ""}$unitStr$distStr"
        showIdPill -> "#${item.trackId}"
        else -> return
    }
    if (label.isBlank()) return
    val textW = microPaint.measureText(label)
    val pillW = textW + 18f
    val pillH = 34f
    val pillL = l.coerceIn(10f, max(10f, size.width - pillW - 10f))
    val pillT = (t - pillH - 6f).coerceAtLeast(10f)

    val pillRect = RectF(pillL, pillT, pillL + pillW, pillT + pillH)
    val pulseAlpha = if (item.identState == IdentState.QUEUED) {
        (pulse * 255f).toInt().coerceIn(80, 255)
    } else {
        255
    }
    val prevTextAlpha = microPaint.alpha
    val prevBgAlpha = tagBgPaint.alpha
    val prevBorderAlpha = tagBorderPaint.alpha
    if (pulseAlpha < 255) {
        microPaint.alpha = (prevTextAlpha * pulseAlpha) / 255
        tagBgPaint.alpha = (prevBgAlpha * pulseAlpha) / 255
        tagBorderPaint.alpha = (prevBorderAlpha * pulseAlpha) / 255
    }
    try {
        drawContext.canvas.nativeCanvas.apply {
            drawRoundRect(pillRect, 4f, 4f, tagBgPaint)
            drawRoundRect(pillRect, 4f, 4f, tagBorderPaint)
            drawText(label, pillL + 9f, pillT + 24f, microPaint)
        }
    } finally {
        microPaint.alpha = prevTextAlpha
        tagBgPaint.alpha = prevBgAlpha
        tagBorderPaint.alpha = prevBorderAlpha
    }
}

private fun DrawScope.drawCinemaTargetContourAnd3DScan(
    item: TrackedShelfItem,
    mappedBox: RectF,
    contour: List<Offset>,
    scanSweep: Float,
    pulse: Float,
    blinkClock: Float,
    lockAgeMs: Long,
    targetIndex: Int?,
    isFocused: Boolean,
    placedCalloutRects: MutableList<RectF>,
    pathMeasure: PathMeasure,
    tracedPath: Path,
    cvTelemetryEnabled: Boolean,
    titlePaint: Paint,
    metaPaint: Paint,
    subPaint: Paint,
    pricePaint: Paint,
    tagBgPaint: Paint,
    tagBorderPaint: Paint,
    pricePillBgPaint: Paint,
) {
    val contourPath = Path()
    if (contour.size >= 3) {
        contourPath.moveTo(contour[0].x, contour[0].y)
        for (i in 1 until contour.size) {
            contourPath.lineTo(contour[i].x, contour[i].y)
        }
        contourPath.close()
    } else {
        contourPath.addRect(
            androidx.compose.ui.geometry.Rect(mappedBox.left, mappedBox.top, mappedBox.right, mappedBox.bottom),
        )
    }

    val boxW = mappedBox.width()
    val boxH = mappedBox.height()
    val cx = mappedBox.centerX()
    val cy = mappedBox.centerY()

    // Lock-on acquisition ease-out progress (0 -> 1 over first 420ms)
    val acquireT = (lockAgeMs / 420f).coerceIn(0f, 1f)
    val easeOut = 1f - (1f - acquireT) * (1f - acquireT) * (1f - acquireT)
    val traceT = (lockAgeMs / 320f).coerceIn(0.12f, 1f)

    // Snap-in outer acquisition corner brackets
    val snapOffset = (1f - easeOut) * 26.dp.toPx()
    val bracketLen = min(boxW, boxH).coerceIn(14.dp.toPx(), 34.dp.toPx()) * 0.35f
    val bL = mappedBox.left - snapOffset
    val bT = mappedBox.top - snapOffset
    val bR = mappedBox.right + snapOffset
    val bB = mappedBox.bottom + snapOffset
    val bracketColor = T2Colors.RedBright.copy(alpha = 0.85f)
    val bracketStroke = 1.6.dp.toPx()

    drawLine(bracketColor, Offset(bL, bT), Offset(bL + bracketLen, bT), bracketStroke)
    drawLine(bracketColor, Offset(bL, bT), Offset(bL, bT + bracketLen), bracketStroke)
    drawLine(bracketColor, Offset(bR, bT), Offset(bR - bracketLen, bT), bracketStroke)
    drawLine(bracketColor, Offset(bR, bT), Offset(bR, bT + bracketLen), bracketStroke)
    drawLine(bracketColor, Offset(bL, bB), Offset(bL + bracketLen, bB), bracketStroke)
    drawLine(bracketColor, Offset(bL, bB), Offset(bL, bB - bracketLen), bracketStroke)
    drawLine(bracketColor, Offset(bR, bB), Offset(bR - bracketLen, bB), bracketStroke)
    drawLine(bracketColor, Offset(bR, bB), Offset(bR, bB - bracketLen), bracketStroke)

    // 1. Volumetric 3D LiDAR-illuminated wireframe scan mask clipped strictly inside silhouette
    val scanY = mappedBox.top + scanSweep * boxH
    val glowRadius = max(28f, boxH * 0.28f)

    clipPath(contourPath) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    T2Colors.Red.copy(alpha = 0.05f),
                    T2Colors.Red.copy(alpha = 0.14f),
                    T2Colors.Red.copy(alpha = 0.06f),
                ),
                startY = mappedBox.top,
                endY = mappedBox.bottom,
            ),
            topLeft = Offset(mappedBox.left, mappedBox.top),
            size = Size(boxW, boxH),
        )

        val cols = 7
        val rows = 10
        val meshStroke = 0.9.dp.toPx()

        // Vertical 3D meridian arcs segmented so brightness peaks near scanY
        for (c in 1 until cols) {
            val u = (c.toFloat() / cols) * 2f - 1f
            val steps = 14
            var prevX = 0f
            var prevY = 0f
            for (s in 0..steps) {
                val v = (s.toFloat() / steps) * 2f - 1f
                val bulge = sqrt(max(0f, 1f - v * v * 0.55f))
                val x = cx + u * (boxW * 0.52f) * (0.70f + 0.30f * bulge)
                val y = mappedBox.top + (s.toFloat() / steps) * boxH
                if (s > 0) {
                    val midY = (prevY + y) * 0.5f
                    val prox = max(0f, 1f - abs(midY - scanY) / glowRadius)
                    val alpha = 0.16f + 0.68f * prox
                    val segColor = if (prox > 0.65f) T2Colors.RedCore.copy(alpha = alpha) else T2Colors.RedBright.copy(alpha = alpha)
                    drawLine(segColor, Offset(prevX, prevY), Offset(x, y), meshStroke)
                }
                prevX = x
                prevY = y
            }
        }

        // Horizontal 3D latitude ellipses illuminated dynamically by the laser plane
        for (r in 1 until rows) {
            val v = (r.toFloat() / rows) * 2f - 1f
            val baseY = cy + v * (boxH * 0.5f)
            val prox = max(0f, 1f - abs(baseY - scanY) / glowRadius)
            val latAlpha = 0.14f + 0.68f * prox
            val latColor = if (prox > 0.65f) T2Colors.RedCore.copy(alpha = latAlpha) else T2Colors.RedBright.copy(alpha = latAlpha)

            val lat = Path()
            val curveAmp = (boxH * 0.055f) * (1f - abs(v) * 0.25f)
            val steps = 14
            for (s in 0..steps) {
                val u = (s.toFloat() / steps) * 2f - 1f
                val x = mappedBox.left + (s.toFloat() / steps) * boxW
                val y = baseY + (1f - u * u) * curveAmp * if (v >= 0) 1f else -1f
                if (s == 0) lat.moveTo(x, y) else lat.lineTo(x, y)
            }
            drawPath(lat, color = latColor, style = Stroke(width = meshStroke))
        }

        // Sweeping laser scan plane band
        val bandHalfH = max(16f, boxH * 0.13f)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    T2Colors.Red.copy(alpha = 0.45f),
                    T2Colors.RedCore.copy(alpha = 0.88f),
                    T2Colors.Red.copy(alpha = 0.45f),
                    Color.Transparent,
                ),
                startY = scanY - bandHalfH,
                endY = scanY + bandHalfH,
            ),
            topLeft = Offset(mappedBox.left, scanY - bandHalfH),
            size = Size(boxW, bandHalfH * 2f),
        )

        // Razor laser core line
        drawLine(
            color = T2Colors.RedCore,
            start = Offset(mappedBox.left, scanY),
            end = Offset(mappedBox.right, scanY),
            strokeWidth = 1.6.dp.toPx(),
        )

        // Pulsing micro-crosshair nodes along meridian intersections on scanY
        val vAtScan = ((scanY - cy) / max(1f, boxH * 0.5f)).coerceIn(-1f, 1f)
        val bulgeAtScan = sqrt(max(0f, 1f - vAtScan * vAtScan * 0.55f))
        val crossSize = 3.5.dp.toPx()
        for (c in 1 until cols) {
            val u = (c.toFloat() / cols) * 2f - 1f
            val nx = cx + u * (boxW * 0.52f) * (0.70f + 0.30f * bulgeAtScan)
            drawLine(T2Colors.RedCore, Offset(nx - crossSize, scanY), Offset(nx + crossSize, scanY), 1.dp.toPx())
            drawLine(T2Colors.RedCore, Offset(nx, scanY - crossSize), Offset(nx, scanY + crossSize), 1.dp.toPx())
        }
    }

    // 2. 4-pass optical bloom contour (animated perimeter trace during first 320ms)
    val activeContourPath = if (traceT < 0.99f) {
        pathMeasure.setPath(contourPath, true)
        tracedPath.reset()
        pathMeasure.getSegment(0f, pathMeasure.length * traceT, tracedPath, true)
        tracedPath
    } else {
        contourPath
    }

    drawPath(
        path = activeContourPath,
        color = T2Colors.Red.copy(alpha = 0.14f * pulse),
        style = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = activeContourPath,
        color = T2Colors.Red.copy(alpha = 0.32f * pulse),
        style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = activeContourPath,
        color = T2Colors.RedBright,
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = activeContourPath,
        color = T2Colors.RedCore.copy(alpha = 0.78f),
        style = Stroke(
            width = 0.9.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(22f, 10f), phase = scanSweep * 44f),
        ),
    )

    // 3. Chamfered Callout Tag & 2-Segment Tactical Elbow Leader
    val anchorPt = contour.minByOrNull { it.y } ?: Offset(cx, mappedBox.top)
    val sourceLabel = when (item.matchSource) {
        MatchSource.BARCODE -> "ШТРИХКОД"
        MatchSource.OCR -> "ЦЕННИК · OCR"
        MatchSource.AI -> "AI-АНАЛИЗ"
        MatchSource.VISION -> "СИЛУЭТ"
    }
    val distTag = if (cvTelemetryEnabled && item.estimatedDistanceMeters != null) {
        String.format(Locale.US, " · %.1fM", item.estimatedDistanceMeters)
    } else ""
    val metaLine = when {
        item.isPerson -> "БИО-СКАН // ОДЕЖДА$distTag"
        item.matchedTarget != null -> {
            val idxTag = if (targetIndex != null) "ЦЕЛЬ #$targetIndex" else "ЦЕЛЬ"
            val focusTag = if (isFocused) " · ФОКУС" else ""
            "$idxTag$focusTag // $sourceLabel$distTag"
        }
        else -> "СКАН // $sourceLabel$distTag"
    }
    val titleLine = if (item.isPerson) {
        "ЧЕЛОВЕК · НАЖМИТЕ"
    } else {
        (item.matchedTarget?.name ?: item.displayName).uppercase().take(22)
    }
    val priceStr = item.detectedPrice?.let { "${it.toInt()} ₽" }
    val ocrOrBarcodeFallback = when {
        !item.ocrLabel.isNullOrBlank() -> item.ocrLabel.uppercase().take(24)
        !item.barcode.isNullOrBlank() -> "ШК ${item.barcode.takeLast(8)}"
        else -> null
    }
    val subLine = listOfNotNull(
        item.unitPriceText,
        when {
            item.bestValueSavingsPct != null -> "ВЫГОДНЕЕ -${item.bestValueSavingsPct}%"
            item.isShrinkflated -> "ШРИНКФЛЯЦИЯ"
            else -> null
        },
        item.bioBadge,
    ).ifEmpty { listOfNotNull(ocrOrBarcodeFallback) }.joinToString(" · ").take(34)

    val metaW = metaPaint.measureText(metaLine)
    val titleW = titlePaint.measureText(titleLine)
    val subW = if (subLine.isNotEmpty()) subPaint.measureText(subLine) else 0f
    val priceW = if (priceStr != null) pricePaint.measureText(priceStr) + 22f else 0f
    val cardW = max(max(metaW + 24f, subW + 24f), titleW + priceW + 16f) + 28f
    val cardH = if (subLine.isNotEmpty()) 102f else 78f

    val cardLeft = (mappedBox.left).coerceIn(14f, max(14f, size.width - cardW - 14f))
    val placedAbove = mappedBox.top - cardH - 26f >= 24f
    var cardTop = if (placedAbove) {
        mappedBox.top - cardH - 26f
    } else {
        (mappedBox.bottom + 22f).coerceAtMost(size.height - cardH - 16f)
    }.coerceIn(14f, max(14f, size.height - cardH - 14f))

    // De-overlap callout tags when 2+ targets are visible on the same shelf
    for (attempt in 0 until 4) {
        val candidateRect = RectF(cardLeft, cardTop, cardLeft + cardW, cardTop + cardH)
        if (placedCalloutRects.none { RectF.intersects(candidateRect, it) }) {
            break
        }
        val stepY = cardH + 10f
        val shiftedUp = (cardTop - stepY).coerceAtLeast(14f)
        val shiftedDown = (cardTop + stepY).coerceAtMost(max(14f, size.height - cardH - 14f))
        val upRect = RectF(cardLeft, shiftedUp, cardLeft + cardW, shiftedUp + cardH)
        cardTop = if (placedAbove && shiftedUp >= 14f && placedCalloutRects.none { RectF.intersects(upRect, it) }) {
            shiftedUp
        } else {
            shiftedDown
        }
    }
    placedCalloutRects.add(RectF(cardLeft, cardTop, cardLeft + cardW, cardTop + cardH))

    // 2-segment elbow leader from silhouette to callout
    val elbowX = (cardLeft + 26f).coerceIn(14f, size.width - 14f)
    val elbowY = if (placedAbove) cardTop + cardH else cardTop
    drawLine(T2Colors.RedBright, anchorPt, Offset(elbowX, elbowY), 1.4.dp.toPx())
    drawLine(
        T2Colors.RedBright,
        Offset(elbowX, elbowY),
        Offset(elbowX + 18f, elbowY),
        1.4.dp.toPx(),
    )
    drawCircle(T2Colors.RedCore, radius = 3.2.dp.toPx(), center = anchorPt)

    // Draw chamfered callout path (top-left & bottom-right 45° cut corners)
    val cut = 12f
    val cardRight = cardLeft + cardW
    val cardBottom = cardTop + cardH
    val calloutPath = android.graphics.Path().apply {
        moveTo(cardLeft + cut, cardTop)
        lineTo(cardRight, cardTop)
        lineTo(cardRight, cardBottom - cut)
        lineTo(cardRight - cut, cardBottom)
        lineTo(cardLeft, cardBottom)
        lineTo(cardLeft, cardTop + cut)
        close()
    }

    drawContext.canvas.nativeCanvas.apply {
        drawPath(calloutPath, tagBgPaint)
        drawPath(calloutPath, tagBorderPaint)
    }

    // Left glowing accent stripe + blinking lock square inside callout
    drawLine(
        color = T2Colors.RedBright,
        start = Offset(cardLeft + 1.5f, cardTop + cut + 2f),
        end = Offset(cardLeft + 1.5f, cardBottom - 4f),
        strokeWidth = 3.dp.toPx(),
    )
    drawRect(
        color = T2Colors.RedBright.copy(alpha = 0.4f + 0.6f * blinkClock),
        topLeft = Offset(cardLeft + 14f, cardTop + 14f),
        size = Size(8f, 8f),
    )

    drawContext.canvas.nativeCanvas.apply {
        drawText(metaLine, cardLeft + 30f, cardTop + 26f, metaPaint)
        drawText(titleLine, cardLeft + 14f, cardTop + 60f, titlePaint)
        if (subLine.isNotEmpty()) {
            drawText(subLine, cardLeft + 14f, cardTop + 88f, subPaint)
        }
        if (priceStr != null) {
            val pillRight = cardRight - 10f
            val pillLeft = pillRight - priceW
            val pillRect = RectF(pillLeft, cardTop + 34f, pillRight, cardTop + 67f)
            drawRoundRect(pillRect, 4f, 4f, pricePillBgPaint)
            drawText(priceStr, pillLeft + 11f, cardTop + 59f, pricePaint)
        }
    }
}

private fun DrawScope.drawPromoTagHighlight(
    promo: PromoTagDetection,
    rect: RectF,
    microPaint: Paint,
    tagBgPaint: Paint,
) {
    val color = if (promo.isRedPromo) T2Colors.RedBright else Color(0xFFFFC107)
    val stroke = 1.6.dp.toPx()
    val len = min(rect.width(), rect.height()).coerceAtMost(18.dp.toPx()) * 0.4f
    val l = rect.left
    val t = rect.top
    val r = rect.right
    val b = rect.bottom

    drawLine(color, Offset(l, t), Offset(l + len, t), stroke)
    drawLine(color, Offset(l, t), Offset(l, t + len), stroke)
    drawLine(color, Offset(r, t), Offset(r - len, t), stroke)
    drawLine(color, Offset(r, t), Offset(r, t + len), stroke)
    drawLine(color, Offset(l, b), Offset(l + len, b), stroke)
    drawLine(color, Offset(l, b), Offset(l, b - len), stroke)
    drawLine(color, Offset(r, b), Offset(r - len, b), stroke)
    drawLine(color, Offset(r, b), Offset(r, b - len), stroke)

    val pricePart = promo.detectedPrice?.let { " ${it.toInt()}₽" } ?: ""
    val badgeText = "${promo.label}$pricePart"
    val w = microPaint.measureText(badgeText) + 16f
    val pill = RectF(l, (t - 30f).coerceAtLeast(8f), l + w, (t - 2f).coerceAtLeast(36f))
    drawContext.canvas.nativeCanvas.apply {
        drawRoundRect(pill, 4f, 4f, tagBgPaint)
        drawText(badgeText, l + 8f, pill.top + 21f, microPaint)
    }
}

private fun DrawScope.drawCvVectorAndBiometrics(
    item: TrackedShelfItem,
    mappedBox: RectF,
    frameHeightPx: Int,
    subPaint: Paint,
    tagBgPaint: Paint,
) {
    val cx = mappedBox.centerX()
    val cy = mappedBox.centerY()

    if (item.speedMetersPerSec >= 0.25f) {
        val mag = hypot(item.velocityXPerSec, item.velocityYPerSec).coerceAtLeast(1f)
        val arrowLen = (24.dp.toPx() + item.speedMetersPerSec * 12.dp.toPx()).coerceAtMost(72.dp.toPx())
        val dx = (item.velocityXPerSec / mag) * arrowLen
        val dy = (item.velocityYPerSec / mag) * arrowLen
        val end = Offset(cx + dx, cy + dy)
        drawLine(T2Colors.RedCore, Offset(cx, cy), end, 1.8.dp.toPx())
        drawCircle(T2Colors.RedBright, radius = 3.dp.toPx(), center = end)
        val speedStr = String.format(Locale.US, "%.1f М/С", item.speedMetersPerSec)
        drawContext.canvas.nativeCanvas.drawText(speedStr, end.x + 8f, end.y, subPaint)
    }

    if (item.isPerson && mappedBox.height() > 60f) {
        val w = mappedBox.width()
        val h = mappedBox.height()
        val headPt = Offset(cx, mappedBox.top + h * 0.14f)
        val shoulderL = Offset(mappedBox.left + w * 0.28f, mappedBox.top + h * 0.30f)
        val shoulderR = Offset(mappedBox.right - w * 0.28f, mappedBox.top + h * 0.30f)
        val torsoMid = Offset(cx, mappedBox.top + h * 0.52f)
        val bootsPt = Offset(cx, mappedBox.bottom - h * 0.08f)

        val lineCol = T2Colors.RedBright.copy(alpha = 0.72f)
        val s = 1.2.dp.toPx()
        drawLine(lineCol, headPt, torsoMid, s)
        drawLine(lineCol, shoulderL, shoulderR, s)
        drawLine(lineCol, torsoMid, bootsPt, s)
        listOf(headPt, shoulderL, shoulderR, torsoMid, bootsPt).forEach { pt ->
            drawCircle(T2Colors.RedCore, radius = 2.6.dp.toPx(), center = pt)
        }

        val stature = CvTelemetryAnalyzer.estimatePersonHeightMeters(
            boxHeightPx = item.boundingBox.height(),
            distanceMeters = item.estimatedDistanceMeters,
            frameHeightPx = frameHeightPx,
        )
        val bioText = String.format(Locale.US, "РОСТ ~%.2fM", stature)
        val bioRect = RectF(mappedBox.left, mappedBox.bottom + 4f, mappedBox.left + subPaint.measureText(bioText) + 16f, mappedBox.bottom + 30f)
        drawContext.canvas.nativeCanvas.apply {
            drawRoundRect(bioRect, 3f, 3f, tagBgPaint)
            drawText(bioText, bioRect.left + 8f, bioRect.top + 20f, subPaint)
        }
    }
}

private val CYBERDYNE_ASM = arrayOf(
    "0x4F LDA #A4",
    "JMP VECTOR_8",
    "CMP THRESH",
    "BNE SCAN_3D",
    "0x7C LOCK OK",
    "SYS // 101",
    "CV DEPTH ON",
    "MATMUL 640",
)

private fun DrawScope.drawCyberdyneCodeColumn(
    xLeft: Float,
    canvasH: Float,
    tickEpoch: Long,
    codePaint: Paint,
) {
    val startY = canvasH * 0.34f
    val oldAlign = codePaint.textAlign
    codePaint.textAlign = Paint.Align.LEFT
    for (i in 0 until 4) {
        val line = CYBERDYNE_ASM[((tickEpoch + i) % CYBERDYNE_ASM.size).toInt().let { if (it < 0) 0 else it }]
        drawContext.canvas.nativeCanvas.drawText(line, xLeft, startY + i * 24f, codePaint)
    }
    codePaint.textAlign = oldAlign
}
