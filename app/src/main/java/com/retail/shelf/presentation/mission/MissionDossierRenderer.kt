package com.retail.shelf.presentation.mission

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.retail.shelf.data.navigation.AriadneGraph
import com.retail.shelf.domain.game.MissionOutcome
import com.retail.shelf.domain.game.MissionSummary
import com.retail.shelf.domain.game.PilotProfileManager
import com.retail.shelf.presentation.theme.T2Colors
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Renders a shareable 1080x1350 Cyberdyne Systems Mission Dossier PNG
 * including mission telemetry, T-800 rank, and Ariadne's thread map.
 */
object MissionDossierRenderer {

    fun renderAndShareDossier(
        context: Context,
        summary: MissionSummary,
        mapNodes: List<AriadneGraph.MapNode>,
        mapEdges: List<AriadneGraph.MapEdge>,
        exitPath: List<AriadneGraph.MapNode>,
    ): Boolean {
        return runCatching {
            val bitmap = renderDossierBitmap(summary, mapNodes, mapEdges, exitPath)
            val dir = File(context.cacheDir, "dossiers").apply { mkdirs() }
            val outFile = File(dir, "t2_mission_dossier.png")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            bitmap.recycle()

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile,
            )

            val shareText = buildString {
                append("МНЕ НУЖНА ТВОЯ ОДЕЖДА // ")
                append(summary.codename)
                append(" — РАНОК ${summary.rank.name}, ЦЕЛИ ${summary.acquiredCount}/${summary.totalCount}")
            }

            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, shareText)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Поделиться досье T2").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    private fun renderDossierBitmap(
        summary: MissionSummary,
        mapNodes: List<AriadneGraph.MapNode>,
        mapEdges: List<AriadneGraph.MapEdge>,
        exitPath: List<AriadneGraph.MapNode>,
    ): Bitmap {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val palette = T2Colors.activePalette
        val accent = palette.accent.toArgb()
        val bright = palette.bright.toArgb()
        val core = palette.core.toArgb()
        val bg = palette.obsidian.toArgb()
        val cardBg = palette.surfaceCard.toArgb()
        val secondary = palette.textSecondary.toArgb()

        canvas.drawColor(bg)

        // Subtle tactical grid
        val gridPaint = Paint().apply {
            color = accent
            alpha = 24
            strokeWidth = 1.5f
        }
        for (x in 0..w step 90) {
            canvas.drawLine(x.toFloat(), 0f, x.toFloat(), h.toFloat(), gridPaint)
        }
        for (y in 0..h step 90) {
            canvas.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), gridPaint)
        }

        // Outer chamfered frame
        val framePath = chamferPath(36f, 36f, w - 36f, h - 36f, 34f)
        val frameBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bright
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawPath(framePath, frameBorder)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary
            textSize = 26f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
            letterSpacing = 0.08f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = core
            textSize = 46f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bright
            textSize = 32f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = core
            textSize = 40f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
        }

        // Header
        canvas.drawText("CYBERDYNE SYSTEMS // ДОСЬЕ ОПЕРАЦИИ", 74f, 108f, labelPaint)
        canvas.drawText("«МНЕ НУЖНА ТВОЯ ОДЕЖДА»", 74f, 166f, titlePaint)
        canvas.drawText(summary.codename, 74f, 214f, subPaint)

        // Rank Badge on top right
        val rankRect = chamferPath(w - 220f, 82f, w - 74f, 228f, 20f)
        val rankBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawPath(rankRect, rankBg)
        val rankTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 86f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(summary.rank.name, w - 147f, 184f, rankTextPaint)

        // Outcome Strip
        val statusText = when (summary.outcome) {
            MissionOutcome.PERFECT_VICTORY -> "СТАТУС: МИССИЯ ВЫПОЛНЕНА"
            MissionOutcome.PARTIAL_SUCCESS -> "СТАТУС: ЧАСТИЧНЫЙ УСПЕХ"
            MissionOutcome.FAILED -> "СТАТУС: ПРИКРЫТИЕ НАРУШЕНО"
        }
        val pilotRank = PilotProfileManager.profile.rank
        canvas.drawText("$statusText   //   ${pilotRank.code} ${pilotRank.titleRu}", 74f, 276f, labelPaint)

        // Stats 2x3 Grid
        val timeStr = "%02d:%02d".format(summary.elapsedSeconds / 60, summary.elapsedSeconds % 60)
        val tiles = listOf(
            "ЦЕЛИ" to "${summary.acquiredCount} / ${summary.totalCount}",
            "ВРЕМЯ" to timeStr,
            "ДИСТАНЦИЯ" to "${summary.distanceMeters.toInt()} М",
            "ПОТРАЧЕНО" to "${summary.spentBudget.toInt()} ₽",
            "ОТДЕЛЫ" to "${summary.departmentsVisited}",
            "ОПЫТ" to "+${summary.xpEarned} XP",
        )
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardBg }
        val cardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            alpha = 130
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val tileW = (w - 148f - 32f) / 3f
        val tileH = 128f
        tiles.forEachIndexed { idx, (k, v) ->
            val col = idx % 3
            val row = idx / 3
            val x = 74f + col * (tileW + 16f)
            val y = 310f + row * (tileH + 16f)
            val path = chamferPath(x, y, x + tileW, y + tileH, 16f)
            canvas.drawPath(path, cardPaint)
            canvas.drawPath(path, cardBorder)
            canvas.drawText(k, x + 22f, y + 44f, labelPaint)
            canvas.drawText(v, x + 22f, y + 98f, valuePaint)
        }

        // Ariadne Map Box
        val mapRect = RectF(74f, 606f, w - 74f, 1180f)
        val mapPath = chamferPath(mapRect.left, mapRect.top, mapRect.right, mapRect.bottom, 22f)
        canvas.drawPath(mapPath, cardPaint)
        canvas.drawPath(mapPath, cardBorder)
        canvas.drawText("НИТЬ АРИАДНЫ // ТАКТИЧЕСКАЯ КАРТА МАРШРУТА", mapRect.left + 26f, mapRect.top + 48f, labelPaint)

        drawAriadneTrailOnCanvas(
            canvas = canvas,
            bounds = RectF(mapRect.left + 40f, mapRect.top + 80f, mapRect.right - 40f, mapRect.bottom - 40f),
            nodes = mapNodes,
            edges = mapEdges,
            exitPath = exitPath,
            accentColor = accent,
            brightColor = bright,
            coreColor = core,
        )

        // Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 168, 52)
            textSize = 40f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.14f
        }
        canvas.drawText("«Я ВЕРНУСЬ ЗА СДАЧЕЙ»", w / 2f, h - 86f, footerPaint)
        return bmp
    }

    private fun drawAriadneTrailOnCanvas(
        canvas: Canvas,
        bounds: RectF,
        nodes: List<AriadneGraph.MapNode>,
        edges: List<AriadneGraph.MapEdge>,
        exitPath: List<AriadneGraph.MapNode>,
        accentColor: Int,
        brightColor: Int,
        coreColor: Int,
    ) {
        if (nodes.isEmpty()) return
        val minX = nodes.minOf { it.x }
        val maxX = nodes.maxOf { it.x }
        val minY = nodes.minOf { it.y }
        val maxY = nodes.maxOf { it.y }
        val span = max(4f, max(maxX - minX, maxY - minY))
        val scale = min(bounds.width(), bounds.height()) / span * 0.85f
        val cxData = (minX + maxX) * 0.5f
        val cyData = (minY + maxY) * 0.5f

        fun toPt(n: AriadneGraph.MapNode): Pair<Float, Float> {
            val px = bounds.centerX() + (n.x - cxData) * scale
            val py = bounds.centerY() - (n.y - cyData) * scale
            return px to py
        }

        val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 160
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
        }
        for (e in edges) {
            val a = nodes.getOrNull(e.fromId) ?: continue
            val b = nodes.getOrNull(e.toId) ?: continue
            val (ax, ay) = toPt(a)
            val (bx, by) = toPt(b)
            canvas.drawLine(ax, ay, bx, by, edgePaint)
        }

        val exitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = coreColor
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0 until exitPath.size - 1) {
            val (ax, ay) = toPt(exitPath[i])
            val (bx, by) = toPt(exitPath[i + 1])
            canvas.drawLine(ax, ay, bx, by, exitPaint)
        }

        val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = brightColor }
        val exitNodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 190, 64) }
        for (n in nodes) {
            val (px, py) = toPt(n)
            canvas.drawCircle(px, py, if (n.isExit) 9f else 5f, if (n.isExit) exitNodePaint else nodePaint)
        }
    }

    private fun chamferPath(l: Float, t: Float, r: Float, b: Float, cut: Float): Path {
        return Path().apply {
            moveTo(l + cut, t)
            lineTo(r, t)
            lineTo(r, b - cut)
            lineTo(r - cut, b)
            lineTo(l, b)
            lineTo(l, t + cut)
            close()
        }
    }
}
