package com.retail.shelf.data.vision

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import com.retail.shelf.domain.manager.SettingsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BarcodeProductRepository @Inject constructor(
    @ApplicationContext context: Context,
) {
    data class ProductInfo(
        val barcode: String,
        val name: String,
        val brand: String? = null,
        val quantity: String? = null,
        val nutriScore: String? = null,
        val sugarPer100g: Float? = null,
        val proteinPer100g: Float? = null,
        val additivesCount: Int? = null,
        val isPrefixOnly: Boolean = false,
    )

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cache = ConcurrentHashMap<String, ProductInfo>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val failedBarcodes = ConcurrentHashMap.newKeySet<String>()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    init {
        loadPersistedCache()
    }

    fun getCached(barcode: String): ProductInfo? {
        cache[barcode]?.let { return it }
        OfflineBarcodeCatalog.lookupExact(barcode)?.let { item ->
            val info = ProductInfo(
                barcode = item.barcode,
                name = item.name,
                brand = item.brand,
                quantity = item.quantity,
            )
            cache[barcode] = info
            return info
        }
        OfflineBarcodeCatalog.lookupBrandByPrefix(barcode)?.let { prefixMatch ->
            return ProductInfo(
                barcode = barcode,
                name = "${prefixMatch.brand} (${prefixMatch.defaultCategory})",
                brand = prefixMatch.brand,
                isPrefixOnly = true,
            )
        }
        return null
    }

    /**
     * Self-learning offline catalog: persists a user-confirmed or OCR-matched barcode
     * locally so subsequent offline scans recognize it instantly without internet.
     */
    fun learnOfflineProduct(
        barcode: String,
        name: String,
        brand: String? = null,
        quantity: String? = null,
    ) {
        val cleanBarcode = barcode.trim()
        val cleanName = name.trim()
        if (cleanBarcode.length < 6 || cleanName.isBlank()) return
        val existing = cache[cleanBarcode]
        val info = ProductInfo(
            barcode = cleanBarcode,
            name = cleanName,
            brand = brand?.takeIf { it.isNotBlank() } ?: existing?.brand,
            quantity = quantity?.takeIf { it.isNotBlank() } ?: existing?.quantity,
            nutriScore = existing?.nutriScore,
            sugarPer100g = existing?.sugarPer100g,
            proteinPer100g = existing?.proteinPer100g,
            additivesCount = existing?.additivesCount,
            isPrefixOnly = false,
        )
        cache[cleanBarcode] = info
        failedBarcodes.remove(cleanBarcode)
        persistItem(info)
    }

    fun prefetchIfNeeded(barcode: String) {
        if (barcode.length < 6) return
        if (cache.containsKey(barcode) || failedBarcodes.contains(barcode)) return
        if (OfflineBarcodeCatalog.lookupExact(barcode) != null) {
            getCached(barcode)
            return
        }
        if (SettingsManager.isOfflineOnlyMode) return
        if (!inFlight.add(barcode)) return

        scope.launch {
            try {
                val fetched = fetchFromOpenFoodFacts(barcode)
                if (fetched != null) {
                    cache[barcode] = fetched
                    persistItem(fetched)
                } else {
                    failedBarcodes.add(barcode)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Lookup failed for $barcode: ${e.message}")
            } finally {
                inFlight.remove(barcode)
            }
        }
    }

    private fun fetchFromOpenFoodFacts(barcode: String): ProductInfo? {
        val url = URL(
            "https://world.openfoodfacts.org/api/v2/product/$barcode.json" +
                "?fields=product_name_ru,product_name,brands,quantity,nutriscore_grade,nutriments,additives_n"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", "T2RetailVisor/2.0 (Android)")
            connectTimeout = 3000
            readTimeout = 3000
        }
        return try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val json = JSONObject(body)
            if (json.optInt("status", 0) != 1) return null
            val product = json.optJSONObject("product") ?: return null
            val nameRu = product.optString("product_name_ru", "").trim()
            val nameFallback = product.optString("product_name", "").trim()
            val name = nameRu.ifBlank { nameFallback }
            if (name.isBlank()) return null

            val brand = product.optString("brands", "").trim().takeIf { it.isNotBlank() }
            val qty = product.optString("quantity", "").trim().takeIf { it.isNotBlank() }
            val nutriScore = product.optString("nutriscore_grade", "").trim().uppercase().takeIf { it.length == 1 }
            val nutriments = product.optJSONObject("nutriments")
            val sugars = nutriments?.optDouble("sugars_100g", Double.NaN)?.takeIf { !it.isNaN() }?.toFloat()
            val proteins = nutriments?.optDouble("proteins_100g", Double.NaN)?.takeIf { !it.isNaN() }?.toFloat()
            val additives = if (product.has("additives_n")) product.optInt("additives_n", -1).takeIf { it >= 0 } else null

            ProductInfo(
                barcode = barcode,
                name = name,
                brand = brand,
                quantity = qty,
                nutriScore = nutriScore,
                sugarPer100g = sugars,
                proteinPer100g = proteins,
                additivesCount = additives,
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun loadPersistedCache() {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val code = keys.next()
                val item = obj.optJSONObject(code) ?: continue
                val name = item.optString("name", "")
                if (name.isNotBlank()) {
                    cache[code] = ProductInfo(
                        barcode = code,
                        name = name,
                        brand = item.optString("brand", "").takeIf { it.isNotBlank() },
                        quantity = item.optString("quantity", "").takeIf { it.isNotBlank() },
                        nutriScore = item.optString("nutriScore", "").takeIf { it.isNotBlank() },
                        sugarPer100g = if (item.has("sugar")) item.optDouble("sugar").toFloat() else null,
                        proteinPer100g = if (item.has("protein")) item.optDouble("protein").toFloat() else null,
                        additivesCount = if (item.has("additives")) item.optInt("additives") else null,
                    )
                }
            }
        }
    }

    @Synchronized
    private fun persistItem(info: ProductInfo) {
        runCatching {
            val root = prefs.getString(KEY_ITEMS, null)?.let { JSONObject(it) } ?: JSONObject()
            root.put(
                info.barcode,
                JSONObject().apply {
                    put("name", info.name)
                    put("brand", info.brand ?: "")
                    put("quantity", info.quantity ?: "")
                    put("nutriScore", info.nutriScore ?: "")
                    info.sugarPer100g?.let { put("sugar", it.toDouble()) }
                    info.proteinPer100g?.let { put("protein", it.toDouble()) }
                    info.additivesCount?.let { put("additives", it) }
                },
            )
            prefs.edit().putString(KEY_ITEMS, root.toString()).apply()
        }
    }

    companion object {
        private const val TAG = "BarcodeRepo"
        private const val PREFS_NAME = "t2_barcode_cache"
        private const val KEY_ITEMS = "items"
    }
}
