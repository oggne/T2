package com.retail.shelf.presentation.camera

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retail.shelf.data.navigation.AriadneUiState
import com.retail.shelf.domain.manager.TargetManager.Department
import com.retail.shelf.presentation.theme.T2ChamferSmall
import com.retail.shelf.presentation.theme.T2Colors
import com.retail.shelf.presentation.theme.T2Font
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Compact chamfered tactical mini-map rendering the "Нить Ариадны" indoor graph,
 * discovered departments, shortest return path to exit, and live player heading.
 */
@Composable
fun AriadneMiniMap(
    ariadneState: AriadneUiState,
    isExtractionMode: Boolean,
    surfaceColor: Color,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val boxSize = when {
        compact && expanded -> 136.dp
        compact -> 82.dp
        expanded -> 168.dp
        else -> 98.dp
    }

    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(255, 224, 220)
            textSize = 18f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }

    Surface(
        color = surfaceColor,
        shape = T2ChamferSmall,
        border = BorderStroke(
            width = if (isExtractionMode) 1.2.dp else 0.8.dp,
            color = if (isExtractionMode) T2Colors.RedBright else T2Colors.RedHairline,
        ),
        modifier = modifier
            .size(boxSize)
            .clickable { expanded = !expanded },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
            ) {
                val nodes = ariadneState.nodes
                if (nodes.isEmpty()) return@Canvas

                var minX = ariadneState.currentX
                var maxX = ariadneState.currentX
                var minY = ariadneState.currentY
                var maxY = ariadneState.currentY
                for (n in nodes) {
                    minX = min(minX, n.x)
                    maxX = max(maxX, n.x)
                    minY = min(minY, n.y)
                    maxY = max(maxY, n.y)
                }

                val spanX = max(4f, maxX - minX)
                val spanY = max(4f, maxY - minY)
                val pad = 8.dp.toPx()
                val usableW = max(1f, size.width - pad * 2f)
                val usableH = max(1f, size.height - pad * 2f)
                val scale = min(usableW / spanX, usableH / spanY)

                val centerWorldX = (minX + maxX) * 0.5f
                val centerWorldY = (minY + maxY) * 0.5f

                fun toScreen(wx: Float, wy: Float): Offset {
                    val sx = size.width * 0.5f + (wx - centerWorldX) * scale
                    val sy = size.height * 0.5f - (wy - centerWorldY) * scale
                    return Offset(sx, sy)
                }

                val nodeById = nodes.associateBy { it.id }

                // 1. All explored graph edges ("Нить Ариадны")
                for (edge in ariadneState.edges) {
                    val a = nodeById[edge.fromId] ?: continue
                    val b = nodeById[edge.toId] ?: continue
                    drawLine(
                        color = T2Colors.Red.copy(alpha = 0.45f),
                        start = toScreen(a.x, a.y),
                        end = toScreen(b.x, b.y),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 2. Highlighted shortest return path during EXTRACTION
                val exitPath = ariadneState.shortestExitPath
                if (isExtractionMode && exitPath.size >= 2) {
                    for (i in 0 until exitPath.lastIndex) {
                        val a = exitPath[i]
                        val b = exitPath[i + 1]
                        drawLine(
                            color = T2Colors.RedCore,
                            start = toScreen(a.x, a.y),
                            end = toScreen(b.x, b.y),
                            strokeWidth = 2.4.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // 3. Department & Exit markers
                for (n in nodes) {
                    val pos = toScreen(n.x, n.y)
                    if (n.isExit) {
                        drawCircle(
                            color = T2Colors.RedBright,
                            radius = 3.5.dp.toPx(),
                            center = pos,
                        )
                    } else if (n.department != null && n.department != Department.UNKNOWN) {
                        drawCircle(
                            color = T2Colors.Red.copy(alpha = 0.7f),
                            radius = 2.3.dp.toPx(),
                            center = pos,
                        )
                        if (expanded) {
                            drawContext.canvas.nativeCanvas.drawText(
                                shortDeptCode(n.department),
                                pos.x,
                                pos.y - 6f,
                                labelPaint,
                            )
                        }
                    }
                }

                // 4. Current player position & heading chevron
                val playerPos = toScreen(ariadneState.currentX, ariadneState.currentY)
                val rad = ariadneState.currentHeadingDeg * (PI.toFloat() / 180f)
                val tipLen = 6.dp.toPx()
                val backLen = 4.dp.toPx()
                val tip = Offset(playerPos.x + sin(rad) * tipLen, playerPos.y - cos(rad) * tipLen)
                val leftWing = Offset(
                    playerPos.x + sin(rad + 2.4f) * backLen,
                    playerPos.y - cos(rad + 2.4f) * backLen,
                )
                val rightWing = Offset(
                    playerPos.x + sin(rad - 2.4f) * backLen,
                    playerPos.y - cos(rad - 2.4f) * backLen,
                )
                val chevron = Path().apply {
                    moveTo(tip.x, tip.y)
                    lineTo(leftWing.x, leftWing.y)
                    lineTo(playerPos.x, playerPos.y)
                    lineTo(rightWing.x, rightWing.y)
                    close()
                }
                drawPath(chevron, color = T2Colors.RedCore)
            }

            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Text(
                    text = if (isExtractionMode) "ВЫХОД ${ariadneState.exitDistanceMeters.toInt()}М" else "НИТЬ ${ariadneState.totalDistanceMeters.toInt()}М",
                    color = if (isExtractionMode) T2Colors.RedCore else T2Colors.TextSecondary,
                    fontFamily = T2Font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.sp,
                    letterSpacing = 0.6.sp,
                )
            }
        }
    }
}

private fun shortDeptCode(dept: Department): String = when (dept) {
    Department.ENTRY -> "ВХ"
    Department.CHECKOUT -> "КС"
    Department.VEGETABLES -> "ОВ"
    Department.MEAT -> "МЯ"
    Department.DAIRY -> "МЛ"
    Department.BAKERY -> "ВП"
    Department.GROCERY -> "БК"
    Department.DRINKS -> "НП"
    Department.HARDWARE -> "ХЗ"
    Department.CLOTHING -> "ОД"
    Department.UNKNOWN -> "•"
}
