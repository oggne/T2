package com.retail.shelf.data.navigation

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.retail.shelf.data.ar.HeadMotionTracker
import com.retail.shelf.data.vision.DepartmentClassifier
import com.retail.shelf.domain.manager.TargetManager.Department
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.PriorityQueue
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin 2D indoor topological map ("Нить Ариадны"):
 * builds a graph of visited aisles/departments using step + heading PDR,
 * automatically closes loops so dead-ends are bypassed, and computes Dijkstra shortest paths
 * back to any exit/checkout or previously discovered department without GPS.
 */
class AriadneGraph {

    data class MapNode(
        val id: Int,
        val x: Float,
        val y: Float,
        val department: Department? = null,
        val isExit: Boolean = false,
    )

    data class MapEdge(
        val fromId: Int,
        val toId: Int,
        val distanceMeters: Float,
    )

    data class ReturnGuidance(
        val pathNodes: List<MapNode>,
        val nextBearingDeg: Float,
        val remainingMeters: Float,
    )

    data class StoreMapSnapshot(
        val nodes: List<MapNode>,
        val edges: List<MapEdge>,
        val discoveredDepartments: Set<Department>,
    )

    private val nodesList = mutableListOf<MapNode>()
    private val edgesList = mutableListOf<MapEdge>()
    private val adjacency = HashMap<Int, MutableList<Pair<Int, Float>>>()

    var currentX: Float = 0f
        private set
    var currentY: Float = 0f
        private set
    var currentNodeId: Int = 0
        private set
    var totalDistanceMeters: Float = 0f
        private set

    private var lastTaggedDept: Department? = null
    private val visitedDepts = LinkedHashSet<Department>()
    private val discoveredDepts = LinkedHashSet<Department>()

    init {
        reset()
    }

    @Synchronized
    fun reset() {
        nodesList.clear()
        edgesList.clear()
        adjacency.clear()
        visitedDepts.clear()
        discoveredDepts.clear()

        val entry = MapNode(id = 0, x = 0f, y = 0f, department = Department.ENTRY, isExit = true)
        nodesList.add(entry)
        adjacency[0] = mutableListOf()
        currentX = 0f
        currentY = 0f
        currentNodeId = 0
        totalDistanceMeters = 0f
        lastTaggedDept = Department.ENTRY
    }

    @Synchronized
    fun recordStep(headingDeg: Float, stepLengthMeters: Float = DEFAULT_STEP_METERS) {
        val rad = headingDeg * (PI.toFloat() / 180f)
        currentX += sin(rad) * stepLengthMeters
        currentY += cos(rad) * stepLengthMeters
        totalDistanceMeters += stepLengthMeters

        val anchor = nodesList[currentNodeId]
        val distFromAnchor = hypot(currentX - anchor.x, currentY - anchor.y)
        if (distFromAnchor >= NODE_SPACING_METERS) {
            val newId = nodesList.size
            val newNode = MapNode(id = newId, x = currentX, y = currentY)
            nodesList.add(newNode)
            adjacency[newId] = mutableListOf()

            addBidirectionalEdge(currentNodeId, newId, distFromAnchor)

            // Loop-closure: connect to earlier nearby nodes to bypass dead-ends on return
            for (i in 0 until newId - 1) {
                val other = nodesList[i]
                val d = hypot(newNode.x - other.x, newNode.y - other.y)
                if (d <= LOOP_CLOSURE_RADIUS_METERS) {
                    addBidirectionalEdge(newId, other.id, d)
                }
            }
            currentNodeId = newId
        }
    }

    @Synchronized
    fun tagCurrentZone(department: Department) {
        val cur = nodesList[currentNodeId]
        val isExit = cur.isExit || department == Department.ENTRY || department == Department.CHECKOUT
        nodesList[currentNodeId] = cur.copy(department = department, isExit = isExit)
        lastTaggedDept = department
        visitedDepts.add(department)
        discoveredDepts.add(department)
    }

    @Synchronized
    fun isRevisitingClearedZone(neededDepts: Set<Department>): Boolean {
        val curDept = nodesList[currentNodeId].department ?: return false
        if (curDept == Department.ENTRY || curDept == Department.CHECKOUT || curDept == Department.UNKNOWN) {
            return false
        }
        return curDept !in neededDepts && curDept in visitedDepts
    }

    @Synchronized
    fun computeShortestPathToExit(): ReturnGuidance {
        val exitIds = nodesList.filter { it.isExit }.map { it.id }.toSet()
        return computeShortestPathToAny(exitIds)
    }

    @Synchronized
    fun computeDirectionToDepartment(dept: Department): ReturnGuidance? {
        val targetIds = nodesList.filter { it.department == dept }.map { it.id }.toSet()
        if (targetIds.isEmpty()) return null
        return computeShortestPathToAny(targetIds)
    }

    private fun computeShortestPathToAny(targetIds: Set<Int>): ReturnGuidance {
        if (nodesList.isEmpty() || targetIds.isEmpty()) {
            return ReturnGuidance(emptyList(), 0f, 0f)
        }
        if (currentNodeId in targetIds) {
            val node = nodesList[currentNodeId]
            val distToOrigin = hypot(currentX - node.x, currentY - node.y)
            return ReturnGuidance(listOf(node), bearingBetween(currentX, currentY, node.x, node.y), distToOrigin)
        }

        val dist = FloatArray(nodesList.size) { Float.POSITIVE_INFINITY }
        val prev = IntArray(nodesList.size) { -1 }
        dist[currentNodeId] = 0f

        val pq = PriorityQueue<Pair<Int, Float>>(compareBy { it.second })
        pq.add(currentNodeId to 0f)

        var reachedTarget = -1
        while (pq.isNotEmpty()) {
            val (u, d) = pq.poll() ?: break
            if (d > dist[u]) continue
            if (u in targetIds) {
                reachedTarget = u
                break
            }
            val neighbors = adjacency[u].orEmpty()
            for ((v, w) in neighbors) {
                val nd = d + w
                if (nd < dist[v]) {
                    dist[v] = nd
                    prev[v] = u
                    pq.add(v to nd)
                }
            }
        }

        if (reachedTarget == -1) {
            // Direct fallback toward entry (0,0)
            val entry = nodesList[0]
            return ReturnGuidance(
                listOf(nodesList[currentNodeId], entry),
                bearingBetween(currentX, currentY, entry.x, entry.y),
                hypot(currentX - entry.x, currentY - entry.y),
            )
        }

        val path = ArrayList<MapNode>()
        var step = reachedTarget
        while (step != -1) {
            path.add(nodesList[step])
            step = prev[step]
        }
        path.reverse()

        val nextNode = path.getOrNull(1) ?: path.first()
        val bearing = bearingBetween(currentX, currentY, nextNode.x, nextNode.y)
        return ReturnGuidance(
            pathNodes = path,
            nextBearingDeg = bearing,
            remainingMeters = dist[reachedTarget],
        )
    }

    @Synchronized
    fun snapshotNodes(): List<MapNode> = nodesList.toList()

    @Synchronized
    fun snapshotEdges(): List<MapEdge> = edgesList.toList()

    @Synchronized
    fun snapshotVisitedDepartments(): Set<Department> = visitedDepts.toSet()

    @Synchronized
    fun snapshotDiscoveredDepartments(): Set<Department> = discoveredDepts.toSet()

    @Synchronized
    fun currentDepartment(): Department? = nodesList.getOrNull(currentNodeId)?.department ?: lastTaggedDept

    @Synchronized
    fun exportSnapshot(): StoreMapSnapshot = StoreMapSnapshot(
        nodes = nodesList.toList(),
        edges = edgesList.toList(),
        discoveredDepartments = discoveredDepts.toSet(),
    )

    @Synchronized
    fun importSnapshot(snapshot: StoreMapSnapshot) {
        if (snapshot.nodes.isEmpty()) {
            reset()
            return
        }
        nodesList.clear()
        edgesList.clear()
        adjacency.clear()
        visitedDepts.clear()
        discoveredDepts.clear()

        val sortedNodes = snapshot.nodes.sortedBy { it.id }
        sortedNodes.forEachIndexed { idx, node ->
            val normalized = node.copy(id = idx)
            nodesList.add(normalized)
            adjacency[idx] = mutableListOf()
        }
        snapshot.edges.forEach { edge ->
            if (edge.fromId in nodesList.indices && edge.toId in nodesList.indices && edge.fromId != edge.toId) {
                addBidirectionalEdge(edge.fromId, edge.toId, edge.distanceMeters)
            }
        }
        discoveredDepts.addAll(snapshot.discoveredDepartments)
        val entry = nodesList.first()
        currentNodeId = entry.id
        currentX = entry.x
        currentY = entry.y
        totalDistanceMeters = 0f
        lastTaggedDept = entry.department ?: Department.ENTRY
    }

    private fun addBidirectionalEdge(a: Int, b: Int, dist: Float) {
        val adjA = adjacency.getOrPut(a) { mutableListOf() }
        if (adjA.none { it.first == b }) {
            adjA.add(b to dist)
            adjacency.getOrPut(b) { mutableListOf() }.add(a to dist)
            edgesList.add(MapEdge(a, b, dist))
        }
    }

    companion object {
        const val DEFAULT_STEP_METERS = 0.65f
        const val NODE_SPACING_METERS = 1.4f
        const val LOOP_CLOSURE_RADIUS_METERS = 2.4f

        fun bearingBetween(x1: Float, y1: Float, x2: Float, y2: Float): Float {
            val dx = x2 - x1
            val dy = y2 - y1
            if (dx == 0f && dy == 0f) return 0f
            val deg = Math.toDegrees(atan2(dx.toDouble(), dy.toDouble())).toFloat()
            return ((deg % 360f) + 360f) % 360f
        }
    }
}

data class AriadneUiState(
    val nodes: List<AriadneGraph.MapNode> = emptyList(),
    val edges: List<AriadneGraph.MapEdge> = emptyList(),
    val currentX: Float = 0f,
    val currentY: Float = 0f,
    val currentHeadingDeg: Float = 0f,
    val currentDepartment: Department? = Department.ENTRY,
    val visitedDepartments: Set<Department> = emptySet(),
    val shortestExitPath: List<AriadneGraph.MapNode> = emptyList(),
    val targetBearingDeg: Float = 0f,
    val exitDistanceMeters: Float = 0f,
    val totalDistanceMeters: Float = 0f,
    val guidanceText: String = "РАЗВЕДКА МАРШРУТА",
    val revisitWarning: Boolean = false,
)

@Singleton
class AriadneMapEngine @Inject constructor(
    @ApplicationContext context: Context,
    private val headMotionTracker: HeadMotionTracker,
) : SensorEventListener {

    private val graph = AriadneGraph()
    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val stepSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val accelSensor: Sensor? =
        if (stepSensor == null) sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null

    private var isRunning = false
    private var activeLowPower = false
    private var lastAccelStepMs = 0L
    private var accelBaseline = 9.81f
    private var latestNeededDepts: Set<Department> = emptySet()
    private var latestExtractionMode = false

    private val _state = MutableStateFlow(buildUiState())
    val state: StateFlow<AriadneUiState> = _state.asStateFlow()

    @Synchronized
    fun startSession(lowPower: Boolean = false) {
        if (isRunning && activeLowPower == lowPower) return
        headMotionTracker.start(lowPower)
        val sm = sensorManager
        if (sm != null) {
            if (isRunning) {
                sm.unregisterListener(this)
            }
            val delay = if (lowPower) SensorManager.SENSOR_DELAY_UI else SensorManager.SENSOR_DELAY_GAME
            val registeredStep = stepSensor?.let {
                runCatching { sm.registerListener(this, it, delay) }.getOrDefault(false)
            } ?: false
            if (!registeredStep) {
                val fallback = accelSensor ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                fallback?.let {
                    runCatching { sm.registerListener(this, it, delay) }
                }
            }
        }
        isRunning = true
        activeLowPower = lowPower
        publishState()
    }

    @Synchronized
    fun stopSession() {
        if (!isRunning) return
        sensorManager?.unregisterListener(this)
        isRunning = false
    }

    @Synchronized
    fun resetMap() {
        graph.reset()
        publishState()
    }

    @Synchronized
    fun exportMapSnapshot(): AriadneGraph.StoreMapSnapshot = graph.exportSnapshot()

    @Synchronized
    fun loadMapSnapshot(snapshot: AriadneGraph.StoreMapSnapshot) {
        graph.importSnapshot(snapshot)
        publishState()
    }

    @Synchronized
    fun onVisionContext(
        ocrTexts: List<String>,
        objectLabels: List<String>,
        neededDepts: Set<Department>,
        isExtractionMode: Boolean,
    ) {
        latestNeededDepts = neededDepts
        latestExtractionMode = isExtractionMode

        val reading = DepartmentClassifier.classifyScene(ocrTexts, objectLabels)
        if (reading != null) {
            graph.tagCurrentZone(reading.department)
        }
        publishState()
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> {
                onStepDetected()
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val mag = sqrt(
                    event.values[0] * event.values[0] +
                        event.values[1] * event.values[1] +
                        event.values[2] * event.values[2],
                )
                accelBaseline = accelBaseline * 0.9f + mag * 0.1f
                val delta = mag - accelBaseline
                val now = System.currentTimeMillis()
                if (delta > 2.3f && now - lastAccelStepMs > 460L) {
                    lastAccelStepMs = now
                    onStepDetected()
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Synchronized
    private fun onStepDetected() {
        val heading = headMotionTracker.getCurrentYawDeg()
        graph.recordStep(heading)
        publishState()
    }

    private fun publishState() {
        _state.value = buildUiState()
    }

    private fun buildUiState(): AriadneUiState {
        val currentDept = graph.currentDepartment()
        val visited = graph.snapshotVisitedDepartments()
        val discovered = graph.snapshotDiscoveredDepartments()
        val exitGuidance = graph.computeShortestPathToExit()

        var targetBearing = exitGuidance.nextBearingDeg
        if (!latestExtractionMode) {
            val cleanNeeded = latestNeededDepts.filter {
                it != Department.UNKNOWN && it != Department.ENTRY && it != Department.CHECKOUT
            }
            val knownNeeded = cleanNeeded.firstOrNull { it in discovered && it != currentDept }
            if (knownNeeded != null) {
                graph.computeDirectionToDepartment(knownNeeded)?.let {
                    targetBearing = it.nextBearingDeg
                }
            }
        }

        val guidance = DepartmentClassifier.buildTacticalGuidance(
            currentDept = currentDept,
            neededDepts = latestNeededDepts,
            discoveredDepts = discovered,
            isExtractionMode = latestExtractionMode,
            exitDistanceMeters = exitGuidance.remainingMeters,
        )

        return AriadneUiState(
            nodes = graph.snapshotNodes(),
            edges = graph.snapshotEdges(),
            currentX = graph.currentX,
            currentY = graph.currentY,
            currentHeadingDeg = headMotionTracker.getCurrentYawDeg(),
            currentDepartment = currentDept,
            visitedDepartments = visited,
            shortestExitPath = exitGuidance.pathNodes,
            targetBearingDeg = targetBearing,
            exitDistanceMeters = exitGuidance.remainingMeters,
            totalDistanceMeters = graph.totalDistanceMeters,
            guidanceText = guidance,
            revisitWarning = !latestExtractionMode && graph.isRevisitingClearedZone(latestNeededDepts),
        )
    }
}
