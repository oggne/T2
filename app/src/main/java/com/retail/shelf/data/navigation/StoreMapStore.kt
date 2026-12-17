package com.retail.shelf.data.navigation

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.retail.shelf.domain.manager.TargetManager.Department
import java.util.Locale

/**
 * Pure-Kotlin serializer + SharedPreferences store for persistent store layouts («Карты Баз»).
 */
object StoreMapStore {
    private const val PREFS_NAME = "t2_store_maps"
    private const val KEY_ACTIVE_STORE = "active_store"
    private const val KEY_STORE_PREFIX = "map_"

    private var prefs: SharedPreferences? = null

    var savedStoreNames by mutableStateOf<List<String>>(emptyList())
        private set

    var activeStoreName by mutableStateOf<String?>(null)
        private set

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        activeStoreName = sp.getString(KEY_ACTIVE_STORE, null)?.takeIf { it.isNotBlank() }
        refreshNames()
    }

    fun saveStore(name: String, snapshot: AriadneGraph.StoreMapSnapshot) {
        val clean = name.trim().uppercase()
        if (clean.isEmpty()) return
        val encoded = encodeSnapshot(snapshot)
        prefs?.edit()
            ?.putString("$KEY_STORE_PREFIX$clean", encoded)
            ?.putString(KEY_ACTIVE_STORE, clean)
            ?.apply()
        activeStoreName = clean
        refreshNames()
    }

    fun loadStore(name: String): AriadneGraph.StoreMapSnapshot? {
        val clean = name.trim().uppercase()
        val raw = prefs?.getString("$KEY_STORE_PREFIX$clean", null) ?: return null
        return decodeSnapshot(raw)
    }

    fun selectStore(name: String?) {
        val clean = name?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        activeStoreName = clean
        prefs?.edit()?.apply {
            if (clean != null) putString(KEY_ACTIVE_STORE, clean) else remove(KEY_ACTIVE_STORE)
            apply()
        }
    }

    fun deleteStore(name: String) {
        val clean = name.trim().uppercase()
        prefs?.edit()?.apply {
            remove("$KEY_STORE_PREFIX$clean")
            if (activeStoreName == clean) {
                activeStoreName = null
                remove(KEY_ACTIVE_STORE)
            }
            apply()
        }
        refreshNames()
    }

    fun clearAllStores() {
        prefs?.edit()?.clear()?.apply()
        activeStoreName = null
        savedStoreNames = emptyList()
    }

    private fun refreshNames() {
        val all = prefs?.all?.keys.orEmpty()
        savedStoreNames = all
            .filter { it.startsWith(KEY_STORE_PREFIX) }
            .map { it.removePrefix(KEY_STORE_PREFIX) }
            .sorted()
    }

    /**
     * Pure-Kotlin deterministic line format so unit tests run on JVM without Robolectric.
     */
    fun encodeSnapshot(snapshot: AriadneGraph.StoreMapSnapshot): String {
        val sb = StringBuilder()
        val depts = snapshot.discoveredDepartments.joinToString(",") { it.name }
        sb.append("D:").append(depts).append('\n')
        for (n in snapshot.nodes) {
            sb.append("N:")
                .append(n.id).append('|')
                .append(String.format(Locale.US, "%.3f", n.x)).append('|')
                .append(String.format(Locale.US, "%.3f", n.y)).append('|')
                .append(n.department?.name ?: "").append('|')
                .append(if (n.isExit) "1" else "0")
                .append('\n')
        }
        for (e in snapshot.edges) {
            sb.append("E:")
                .append(e.fromId).append('|')
                .append(e.toId).append('|')
                .append(String.format(Locale.US, "%.3f", e.distanceMeters))
                .append('\n')
        }
        return sb.toString()
    }

    fun decodeSnapshot(raw: String): AriadneGraph.StoreMapSnapshot? {
        if (raw.isBlank()) return null
        val nodes = ArrayList<AriadneGraph.MapNode>()
        val edges = ArrayList<AriadneGraph.MapEdge>()
        val discovered = LinkedHashSet<Department>()

        for (line in raw.lineSequence()) {
            when {
                line.startsWith("D:") -> {
                    val body = line.removePrefix("D:")
                    if (body.isNotBlank()) {
                        body.split(',').forEach { token ->
                            runCatching { Department.valueOf(token.trim()) }.getOrNull()?.let {
                                discovered.add(it)
                            }
                        }
                    }
                }
                line.startsWith("N:") -> {
                    val parts = line.removePrefix("N:").split('|')
                    if (parts.size >= 5) {
                        val id = parts[0].toIntOrNull() ?: continue
                        val x = parts[1].toFloatOrNull() ?: continue
                        val y = parts[2].toFloatOrNull() ?: continue
                        val dept = parts[3].takeIf { it.isNotBlank() }?.let {
                            runCatching { Department.valueOf(it) }.getOrNull()
                        }
                        val isExit = parts[4] == "1"
                        nodes.add(AriadneGraph.MapNode(id = id, x = x, y = y, department = dept, isExit = isExit))
                    }
                }
                line.startsWith("E:") -> {
                    val parts = line.removePrefix("E:").split('|')
                    if (parts.size >= 3) {
                        val from = parts[0].toIntOrNull() ?: continue
                        val to = parts[1].toIntOrNull() ?: continue
                        val dist = parts[2].toFloatOrNull() ?: continue
                        edges.add(AriadneGraph.MapEdge(fromId = from, toId = to, distanceMeters = dist))
                    }
                }
            }
        }
        if (nodes.isEmpty()) return null
        return AriadneGraph.StoreMapSnapshot(nodes = nodes, edges = edges, discoveredDepartments = discovered)
    }
}
