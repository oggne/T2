package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.retail.shelf.domain.manager.TargetManager
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Собирает контакт-лист (сетку до 3x3 из обрезанных кропов неизвестных объектов
 * с заголовком `#trackId` над каждым товаром) для пакетного распознавания AI.
 */
object ContactSheetBuilder {

    const val MAX_CELLS = 9
    const val DEFAULT_CELL_SIZE = 320
    const val DEFAULT_HEADER_HEIGHT = 34
    private const val CROP_PADDING_RATIO = 0.08f

    data class CellLayout(
        val cols: Int,
        val rows: Int,
        val cellSize: Int,
        val headerHeight: Int,
        val width: Int,
        val height: Int,
    )

    data class CellRect(
        val index: Int,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val headerTop: Int,
        val headerBottom: Int,
    )

    data class RenderedContactSheet(
        val bitmap: Bitmap,
        val slotTrackIds: List<Int>,
    )

    fun layoutFor(
        count: Int,
        cellSize: Int = DEFAULT_CELL_SIZE,
        headerHeight: Int = DEFAULT_HEADER_HEIGHT,
    ): CellLayout {
        val clamped = count.coerceIn(1, MAX_CELLS)
        val cols = min(3, clamped)
        val rows = (clamped + cols - 1) / cols
        return CellLayout(
            cols = cols,
            rows = rows,
            cellSize = cellSize,
            headerHeight = headerHeight,
            width = cols * cellSize,
            height = rows * cellSize,
        )
    }

    fun cellRect(index: Int, layout: CellLayout): CellRect {
        val col = index % layout.cols
        val row = index / layout.cols
        val left = col * layout.cellSize
        val top = row * layout.cellSize
        val right = left + layout.cellSize
        val bottom = top + layout.cellSize
        return CellRect(
            index = index,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            headerTop = top,
            headerBottom = min(bottom, top + layout.headerHeight),
        )
    }

    fun buildIdentifyPrompt(
        targets: List<TargetManager.TargetItem>,
        slotTrackIds: List<Int>,
    ): String {
        val slotList = slotTrackIds.joinToString(", ") { "#$it" }
        val targetLines = if (targets.isEmpty()) {
            "Список покупок пуст — просто опознай каждый товар."
        } else {
            targets.take(20).joinToString("\n") { t ->
                val kw = if (t.searchKeywords.isNotEmpty()) {
                    " (синонимы: ${t.searchKeywords.joinToString(", ")})"
                } else ""
                "- ${t.name}$kw"
            }
        }

        return """
На изображении сетка кропов неизвестных объектов с полки (ячейки помечены сверху номером `#ID`: $slotList).
В каждой ячейке `#ID` находится один объект.

СПИСОК ПОКУПОК:
$targetLines

ЗАДАЧА:
Для каждой ячейки `#ID` определи товар на упаковке/этикетке (название, бренд, объём/вес и цену, если видна на кропе) и проверь, соответствует ли он какому-либо пункту из СПИСКА ПОКУПОК.
Если в ячейке не товар (пустая полка, рука, фон) или объект невозможно опознать — пропусти эту ячейку или верни `product_name: null`.
Поле `matched_target` заполняй ТОЧНЫМ названием пункта из СПИСКА ПОКУПОК (или `null`, если товар не из списка).
Поле "id" должно быть ЦЕЛЫМ ЧИСЛОМ без символа # (например: 1, а не "#1").

Верни СТРОГО JSON без markdown-пояснений:
{"found":[{"id":1,"product_name":"Молоко Домик в деревне 3.2%","brand":"Домик в деревне","variant":"3.2%","size":"930 мл","price":109.9,"matched_target":"Молоко","confidence":0.92}]}
        """.trimIndent()
    }

    fun render(
        frameBitmap: Bitmap,
        tracks: List<ObjectTrackerAndMatcher.PureTrackSnapshot>,
    ): RenderedContactSheet? {
        if (frameBitmap.isRecycled || frameBitmap.width <= 0 || frameBitmap.height <= 0) return null
        val selected = tracks
            .filter { it.box.width >= 8f && it.box.height >= 8f }
            .take(MAX_CELLS)
        if (selected.isEmpty()) return null

        val layout = layoutFor(selected.size)
        val sheet = Bitmap.createBitmap(layout.width, layout.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(16, 16, 20))

        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(32, 10, 14)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(229, 57, 53)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 21f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

        val fw = frameBitmap.width
        val fh = frameBitmap.height
        val slotIds = ArrayList<Int>(selected.size)

        selected.forEachIndexed { idx, track ->
            val cell = cellRect(idx, layout)
            val padX = track.box.width * CROP_PADDING_RATIO
            val padY = track.box.height * CROP_PADDING_RATIO
            val sx1 = (track.box.left - padX).roundToInt().coerceIn(0, max(0, fw - 1))
            val sy1 = (track.box.top - padY).roundToInt().coerceIn(0, max(0, fh - 1))
            val sx2 = (track.box.right + padX).roundToInt().coerceIn(sx1 + 1, fw)
            val sy2 = (track.box.bottom + padY).roundToInt().coerceIn(sy1 + 1, fh)

            val srcRect = Rect(sx1, sy1, sx2, sy2)
            val contentLeft = cell.left + 4f
            val contentTop = cell.headerBottom + 2f
            val contentRight = cell.right - 4f
            val contentBottom = cell.bottom - 4f
            val availW = max(1f, contentRight - contentLeft)
            val availH = max(1f, contentBottom - contentTop)

            val cropW = max(1, sx2 - sx1).toFloat()
            val cropH = max(1, sy2 - sy1).toFloat()
            val scale = min(availW / cropW, availH / cropH)
            val drawW = cropW * scale
            val drawH = cropH * scale
            val dx = contentLeft + (availW - drawW) * 0.5f
            val dy = contentTop + (availH - drawH) * 0.5f
            val dstRect = RectF(dx, dy, dx + drawW, dy + drawH)

            canvas.drawBitmap(frameBitmap, srcRect, dstRect, bitmapPaint)

            canvas.drawRect(
                cell.left.toFloat(),
                cell.headerTop.toFloat(),
                cell.right.toFloat(),
                cell.headerBottom.toFloat(),
                headerBgPaint,
            )
            canvas.drawText(
                "#${track.trackId}",
                cell.left + 10f,
                cell.headerTop + layout.headerHeight * 0.72f,
                textPaint,
            )
            canvas.drawRect(
                cell.left + 1f,
                cell.top + 1f,
                cell.right - 1f,
                cell.bottom - 1f,
                borderPaint,
            )
            slotIds.add(track.trackId)
        }

        return RenderedContactSheet(bitmap = sheet, slotTrackIds = slotIds)
    }
}
