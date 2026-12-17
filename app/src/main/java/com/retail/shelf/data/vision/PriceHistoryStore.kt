package com.retail.shelf.data.vision

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Offline cross-store Price Memory, weekly spend receipts log,
 * and 2-product shelf comparison analyzer.
 */
object PriceHistoryStore {

    private const val PREFS_NAME = "t2_price_history"
    private const val KEY_ACTIVE_STORE = "active_store"
    private const val KEY_RECORDS = "price_records"
    private const val KEY_RECEIPTS = "trip_receipts"
    private const val MAX_RECORDS = 200
    private const val MAX_RECEIPTS = 40
    private const val WEEK_MS = 7L * 24L * 60L * 60L * 1000L

    val DEFAULT_STORES = listOf(
        "ПЯТЁРОЧКА",
        "МАГНИТ",
        "ЛЕНТА",
        "ПЕРЕКРЁСТОК",
        "АШАН",
        "ДИКСИ",
    )

    private var prefs: SharedPreferences? = null

    var activeStoreName by mutableStateOf(DEFAULT_STORES.first())
    var revision by mutableIntStateOf(0)

    private val records = mutableListOf<PriceRecord>()
    private val receipts = mutableListOf<TripReceipt>()

    data class PriceRecord(
        val itemKey: String,
        val displayName: String,
        val priceRub: Float,
        val storeName: String,
        val timestampMs: Long,
        val unitPricePerBase: Float? = null,
        val baseUnitSuffix: String? = null,
    )

    data class TripReceipt(
        val timestampMs: Long,
        val storeName: String,
        val spentRub: Float,
        val budgetRub: Float,
        val itemsCount: Int,
        val savedRub: Float = 0f,
    )

    enum class PriceVerdictKind {
        BEST_EVER,
        CHEAPER,
        MORE_EXPENSIVE,
        SAME,
    }

    data class PriceVerdict(
        val kind: PriceVerdictKind,
        val badgeText: String,
        val deltaRub: Float,
        val referenceStore: String,
        val referencePriceRub: Float,
    )

    data class ComparedProduct(
        val name: String,
        val priceRub: Float?,
        val sizeText: String = "",
        val unitPricePerBase: Float? = null,
        val baseUnit: ShrinkflationAndBioAnalyzer.BaseUnit? = null,
        val unitPriceFormatted: String? = null,
    )

    enum class ComparisonWinner {
        FIRST,
        SECOND,
        TIE,
        INSUFFICIENT_DATA,
    }

    data class ShelfComparisonResult(
        val first: ComparedProduct,
        val second: ComparedProduct,
        val winner: ComparisonWinner,
        val savingsPct: Int,
        val savingsRub: Float,
        val comparedByUnit: Boolean,
        val verdictRu: String,
    )

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        activeStoreName = sp.getString(KEY_ACTIVE_STORE, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_STORES.first()

        records.clear()
        records.addAll(decodeRecords(sp.getString(KEY_RECORDS, null)))

        receipts.clear()
        receipts.addAll(decodeReceipts(sp.getString(KEY_RECEIPTS, null)))
        revision++
    }

    fun setActiveStore(storeName: String) {
        val cleaned = cleanField(storeName).uppercase().ifBlank { DEFAULT_STORES.first() }
        activeStoreName = cleaned
        prefs?.edit()?.putString(KEY_ACTIVE_STORE, cleaned)?.apply()
        revision++
    }

    fun normalizeItemKey(
        name: String,
        barcode: String? = null,
    ): String {
        val cleanBarcode = barcode?.trim().orEmpty()
        if (cleanBarcode.length >= 8 && cleanBarcode.all { it.isDigit() }) {
            return "ean:$cleanBarcode"
        }
        val normalizedName = PriceTagParser.normalizeForMatch(name)
        return "name:$normalizedName"
    }

    fun evaluatePriceAgainstHistory(
        itemKey: String,
        currentPriceRub: Float,
        currentStore: String,
        history: List<PriceRecord>,
    ): PriceVerdict? {
        if (itemKey.isBlank() || currentPriceRub <= 0f) return null
        val matching = history.filter { it.itemKey == itemKey && it.priceRub > 0f }
        if (matching.isEmpty()) return null

        val minRec = matching.minByOrNull { it.priceRub } ?: return null
        val latestRec = matching.maxByOrNull { it.timestampMs } ?: minRec

        return when {
            currentPriceRub <= minRec.priceRub - 2f -> {
                val delta = minRec.priceRub - currentPriceRub
                PriceVerdict(
                    kind = PriceVerdictKind.BEST_EVER,
                    badgeText = "ЛУЧШАЯ ЦЕНА! -${delta.roundToInt()} ₽ (В ${minRec.storeName} ${minRec.priceRub.roundToInt()} ₽)",
                    deltaRub = delta,
                    referenceStore = minRec.storeName,
                    referencePriceRub = minRec.priceRub,
                )
            }
            currentPriceRub <= latestRec.priceRub - 2f -> {
                val delta = latestRec.priceRub - currentPriceRub
                PriceVerdict(
                    kind = PriceVerdictKind.CHEAPER,
                    badgeText = "ДЕШЕВЛЕ НА ${delta.roundToInt()} ₽ (В ${latestRec.storeName} ${latestRec.priceRub.roundToInt()} ₽)",
                    deltaRub = delta,
                    referenceStore = latestRec.storeName,
                    referencePriceRub = latestRec.priceRub,
                )
            }
            currentPriceRub >= minRec.priceRub + 3f -> {
                val delta = currentPriceRub - minRec.priceRub
                PriceVerdict(
                    kind = PriceVerdictKind.MORE_EXPENSIVE,
                    badgeText = "ДОРОЖЕ НА ${delta.roundToInt()} ₽ (В ${minRec.storeName} БЫЛО ${minRec.priceRub.roundToInt()} ₽)",
                    deltaRub = delta,
                    referenceStore = minRec.storeName,
                    referencePriceRub = minRec.priceRub,
                )
            }
            currentPriceRub <= minRec.priceRub + 1f &&
                matching.any { !it.storeName.equals(currentStore, ignoreCase = true) || abs(it.priceRub - currentPriceRub) <= 1f } -> {
                PriceVerdict(
                    kind = PriceVerdictKind.BEST_EVER,
                    badgeText = "ЛУЧШАЯ ЦЕНА (${currentPriceRub.roundToInt()} ₽)",
                    deltaRub = 0f,
                    referenceStore = minRec.storeName,
                    referencePriceRub = minRec.priceRub,
                )
            }
            else -> null
        }
    }

    fun compareTwoProducts(
        first: ComparedProduct,
        second: ComparedProduct,
    ): ShelfComparisonResult {
        val canCompareUnit = first.unitPricePerBase != null &&
            second.unitPricePerBase != null &&
            first.unitPricePerBase > 0f &&
            second.unitPricePerBase > 0f &&
            first.baseUnit != null &&
            first.baseUnit == second.baseUnit

        val v1: Float
        val v2: Float
        val unitSuffix: String
        if (canCompareUnit) {
            v1 = first.unitPricePerBase!!
            v2 = second.unitPricePerBase!!
            unitSuffix = first.baseUnit!!.suffixRu
        } else if (first.priceRub != null && first.priceRub > 0f && second.priceRub != null && second.priceRub > 0f) {
            v1 = first.priceRub
            v2 = second.priceRub
            unitSuffix = "₽"
        } else {
            return ShelfComparisonResult(
                first = first,
                second = second,
                winner = ComparisonWinner.INSUFFICIENT_DATA,
                savingsPct = 0,
                savingsRub = 0f,
                comparedByUnit = false,
                verdictRu = "НЕТ ЦЕНЫ ДЛЯ СРАВНЕНИЯ",
            )
        }

        val diff = abs(v1 - v2)
        val higher = max(v1, v2).coerceAtLeast(0.01f)
        val pct = ((diff / higher) * 100f).roundToInt()

        if (diff < 1f && pct < 1) {
            return ShelfComparisonResult(
                first = first,
                second = second,
                winner = ComparisonWinner.TIE,
                savingsPct = 0,
                savingsRub = 0f,
                comparedByUnit = canCompareUnit,
                verdictRu = "ЦЕНЫ ОДИНАКОВЫЕ (${v1.roundToInt()} $unitSuffix)",
            )
        }

        val winner = if (v1 < v2) ComparisonWinner.FIRST else ComparisonWinner.SECOND
        val winnerName = if (winner == ComparisonWinner.FIRST) first.name else second.name
        return ShelfComparisonResult(
            first = first,
            second = second,
            winner = winner,
            savingsPct = pct,
            savingsRub = diff,
            comparedByUnit = canCompareUnit,
            verdictRu = "ВЫГОДНЕЕ: ${winnerName.uppercase()} (-$pct% · -${diff.roundToInt()} $unitSuffix)",
        )
    }

    fun evaluateForItem(
        name: String,
        priceRub: Float,
        barcode: String? = null,
        storeName: String = activeStoreName,
    ): PriceVerdict? {
        if (priceRub <= 0f) return null
        val snapshot = synchronized(records) { records.toList() }
        if (!barcode.isNullOrBlank()) {
            val eanKey = normalizeItemKey(name, barcode)
            evaluatePriceAgainstHistory(eanKey, priceRub, storeName, snapshot)?.let { return it }
        }
        val nameKey = normalizeItemKey(name, null)
        return evaluatePriceAgainstHistory(nameKey, priceRub, storeName, snapshot)
    }

    fun recordPrice(
        name: String,
        priceRub: Float,
        barcode: String? = null,
        storeName: String = activeStoreName,
        unitInfo: ShrinkflationAndBioAnalyzer.UnitPriceInfo? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (name.isBlank() || priceRub <= 0f) return
        val cleanName = cleanField(name)
        val cleanStore = cleanField(storeName).uppercase().ifBlank { activeStoreName }
        val keys = buildList {
            val ean = barcode?.trim().orEmpty()
            if (ean.length >= 8 && ean.all { it.isDigit() }) {
                add("ean:$ean")
            }
            val nKey = normalizeItemKey(cleanName, null)
            if (nKey.removePrefix("name:").isNotBlank()) {
                add(nKey)
            }
        }
        if (keys.isEmpty()) return

        synchronized(records) {
            keys.forEach { key ->
                records.removeAll {
                    it.itemKey == key && it.storeName.equals(cleanStore, ignoreCase = true)
                }
                records.add(
                    0,
                    PriceRecord(
                        itemKey = key,
                        displayName = cleanName,
                        priceRub = priceRub,
                        storeName = cleanStore,
                        timestampMs = nowMs,
                        unitPricePerBase = unitInfo?.pricePerBaseUnit,
                        baseUnitSuffix = unitInfo?.measure?.baseUnit?.suffixRu,
                    ),
                )
            }
            while (records.size > MAX_RECORDS) {
                records.removeAt(records.lastIndex)
            }
            persistRecordsLocked()
        }
        revision++
    }

    fun recordTripReceipt(
        spentRub: Float,
        budgetRub: Float,
        itemsCount: Int,
        savedRub: Float = 0f,
        storeName: String = activeStoreName,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (spentRub <= 0f || itemsCount <= 0) return
        val cleanStore = cleanField(storeName).uppercase().ifBlank { activeStoreName }
        synchronized(receipts) {
            receipts.add(
                0,
                TripReceipt(
                    timestampMs = nowMs,
                    storeName = cleanStore,
                    spentRub = spentRub,
                    budgetRub = budgetRub.coerceAtLeast(0f),
                    itemsCount = itemsCount,
                    savedRub = savedRub.coerceAtLeast(0f),
                ),
            )
            while (receipts.size > MAX_RECEIPTS) {
                receipts.removeAt(receipts.lastIndex)
            }
            persistReceiptsLocked()
        }
        revision++
    }

    fun weeklySpentTotal(nowMs: Long = System.currentTimeMillis()): Float {
        val cutoff = nowMs - WEEK_MS
        return synchronized(receipts) {
            receipts.filter { it.timestampMs >= cutoff }
                .sumOf { it.spentRub.toDouble() }
                .toFloat()
        }
    }

    fun weeklyTripCount(nowMs: Long = System.currentTimeMillis()): Int {
        val cutoff = nowMs - WEEK_MS
        return synchronized(receipts) {
            receipts.count { it.timestampMs >= cutoff }
        }
    }

    fun recentReceipts(limit: Int = 10): List<TripReceipt> = synchronized(receipts) {
        receipts.take(limit)
    }

    fun cheapestPricesSummary(limit: Int = 15): List<PriceRecord> = synchronized(records) {
        records
            .groupBy { it.itemKey }
            .values
            .mapNotNull { group -> group.minByOrNull { it.priceRub } }
            .sortedByDescending { it.timestampMs }
            .take(limit)
    }

    fun encodeRecords(list: List<PriceRecord>): String = list.joinToString("\n") { r ->
        listOf(
            cleanField(r.itemKey),
            cleanField(r.displayName),
            r.priceRub.toString(),
            cleanField(r.storeName),
            r.timestampMs.toString(),
            r.unitPricePerBase?.toString().orEmpty(),
            cleanField(r.baseUnitSuffix.orEmpty()),
        ).joinToString("|")
    }

    fun decodeRecords(raw: String?): List<PriceRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 5) return@mapNotNull null
            val key = p[0].trim()
            val name = p[1].trim()
            val price = p[2].toFloatOrNull() ?: return@mapNotNull null
            val store = p[3].trim().ifBlank { DEFAULT_STORES.first() }
            val ts = p[4].toLongOrNull() ?: 0L
            val unitPrice = p.getOrNull(5)?.toFloatOrNull()
            val suffix = p.getOrNull(6)?.trim()?.takeIf { it.isNotBlank() }
            if (key.isBlank() || name.isBlank() || price <= 0f) return@mapNotNull null
            PriceRecord(
                itemKey = key,
                displayName = name,
                priceRub = price,
                storeName = store,
                timestampMs = ts,
                unitPricePerBase = unitPrice,
                baseUnitSuffix = suffix,
            )
        }
    }

    fun encodeReceipts(list: List<TripReceipt>): String = list.joinToString("\n") { r ->
        listOf(
            r.timestampMs.toString(),
            cleanField(r.storeName),
            r.spentRub.toString(),
            r.budgetRub.toString(),
            r.itemsCount.toString(),
            r.savedRub.toString(),
        ).joinToString("|")
    }

    fun decodeReceipts(raw: String?): List<TripReceipt> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 5) return@mapNotNull null
            val ts = p[0].toLongOrNull() ?: return@mapNotNull null
            val store = p[1].trim().ifBlank { DEFAULT_STORES.first() }
            val spent = p[2].toFloatOrNull() ?: return@mapNotNull null
            val budget = p[3].toFloatOrNull() ?: 0f
            val count = p[4].toIntOrNull() ?: 0
            val saved = p.getOrNull(5)?.toFloatOrNull() ?: 0f
            TripReceipt(ts, store, spent, budget, count, saved)
        }
    }

    fun clear(context: Context) {
        synchronized(records) { records.clear() }
        synchronized(receipts) { receipts.clear() }
        activeStoreName = DEFAULT_STORES.first()
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        revision++
    }

    private fun persistRecordsLocked() {
        prefs?.edit()?.putString(KEY_RECORDS, encodeRecords(records))?.apply()
    }

    private fun persistReceiptsLocked() {
        prefs?.edit()?.putString(KEY_RECEIPTS, encodeReceipts(receipts))?.apply()
    }

    private fun cleanField(text: String): String =
        text.replace("|", " ").replace("\n", " ").trim()
}
