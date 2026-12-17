package com.retail.shelf.domain.game

import com.retail.shelf.data.navigation.AriadneMapEngine
import com.retail.shelf.data.navigation.StoreMapStore
import com.retail.shelf.data.vision.PriceHistoryStore
import com.retail.shelf.domain.manager.TargetManager
import com.retail.shelf.domain.manager.TargetManager.Department
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

enum class MissionDifficulty(
    val titleRu: String,
    val descRu: String,
    val secPerItem: Int,
    val baseSec: Int,
    val hasCountdown: Boolean,
    val strictCover: Boolean,
) {
    RECON("РАЗВЕДКА", "Без лимита времени · на рекорд", 0, 0, false, false),
    STANDARD("ОПЕРАЦИЯ", "Таймер + контроль бюджета", 120, 120, true, false),
    HARDCORE("КИБОРГ", "Жёсткий таймер + шкала прикрытия", 60, 90, true, true),
}

enum class MissionPhase { IDLE, HUNTING, EXTRACTION, FINISHED }

enum class MissionOutcome { PERFECT_VICTORY, PARTIAL_SUCCESS, FAILED }

enum class MissionRank { S, A, B, C, F }

data class MissionPreset(
    val id: String,
    val codename: String,
    val subtitle: String,
    val budgetRub: Float,
    val items: List<TargetManager.TargetItem>,
)

data class MissionSummary(
    val codename: String,
    val outcome: MissionOutcome,
    val rank: MissionRank,
    val acquiredCount: Int,
    val totalCount: Int,
    val elapsedSeconds: Int,
    val spentBudget: Float,
    val totalBudget: Float,
    val coverIntegrity: Int,
    val distanceMeters: Float,
    val departmentsVisited: Int,
    val missingItems: List<TargetManager.TargetItem>,
    val xpEarned: Int = 0,
)

data class MissionState(
    val phase: MissionPhase = MissionPhase.IDLE,
    val codename: String = "ОПЕРАЦИЯ: СВОЯ",
    val difficulty: MissionDifficulty = MissionDifficulty.STANDARD,
    val totalItemsCount: Int = 0,
    val acquiredCount: Int = 0,
    val remainingSeconds: Int = 0,
    val elapsedSeconds: Int = 0,
    val coverIntegrity: Int = 100,
    val summary: MissionSummary? = null,
)

@Singleton
class MissionEngine @Inject constructor(
    private val ariadneMapEngine: AriadneMapEngine,
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var timerJob: Job? = null
    private var lastRevisitPenaltyMs = 0L

    private val _state = MutableStateFlow(MissionState())
    val state: StateFlow<MissionState> = _state.asStateFlow()

    fun startMission(
        preset: MissionPreset?,
        difficulty: MissionDifficulty,
    ) {
        timerJob?.cancel()

        if (preset != null && preset.id != "custom") {
            TargetManager.targets.clear()
            TargetManager.completedTargets.clear()
            TargetManager.spentBudget = 0f
            TargetManager.totalBudget = preset.budgetRub
            preset.items.forEach { item ->
                TargetManager.targets.add(item.copy())
            }
            TargetManager.persist()
        } else if (TargetManager.targets.isEmpty() && TargetManager.completedTargets.isEmpty()) {
            TargetManager.loadInitialTargets(false)
        }

        val pendingCount = TargetManager.targets.size
        val alreadyDone = TargetManager.completedTargets.size
        val total = max(1, pendingCount + alreadyDone)
        val countdownSec = if (difficulty.hasCountdown) {
            difficulty.baseSec + pendingCount * difficulty.secPerItem
        } else {
            0
        }

        val savedSnapshot = StoreMapStore.activeStoreName?.let { StoreMapStore.loadStore(it) }
        if (savedSnapshot != null) {
            ariadneMapEngine.loadMapSnapshot(savedSnapshot)
        } else {
            ariadneMapEngine.resetMap()
        }
        ariadneMapEngine.startSession()

        _state.value = MissionState(
            phase = if (pendingCount == 0 && alreadyDone > 0) MissionPhase.EXTRACTION else MissionPhase.HUNTING,
            codename = preset?.codename ?: "ОПЕРАЦИЯ: ЗАКУПКА",
            difficulty = difficulty,
            totalItemsCount = total,
            acquiredCount = alreadyDone,
            remainingSeconds = countdownSec,
            elapsedSeconds = 0,
            coverIntegrity = 100,
            summary = null,
        )

        startTicker()
    }

    fun ensureActiveMissionIfNeeded() {
        if (_state.value.phase == MissionPhase.IDLE) {
            startMission(preset = null, difficulty = MissionDifficulty.STANDARD)
        }
    }

    fun onTargetAcquired(budgetExceeded: Boolean) {
        val cur = _state.value
        if (cur.phase != MissionPhase.HUNTING && cur.phase != MissionPhase.EXTRACTION) return

        val pendingLeft = TargetManager.targets.size
        val acquiredNow = TargetManager.completedTargets.size
        val total = max(cur.totalItemsCount, pendingLeft + acquiredNow)
        val newCover = if (cur.difficulty.strictCover && budgetExceeded) {
            (cur.coverIntegrity - 15).coerceAtLeast(0)
        } else {
            cur.coverIntegrity
        }

        val nextPhase = if (pendingLeft == 0 && acquiredNow > 0) {
            MissionPhase.EXTRACTION
        } else {
            cur.phase
        }

        _state.value = cur.copy(
            phase = nextPhase,
            totalItemsCount = total,
            acquiredCount = acquiredNow,
            coverIntegrity = newCover,
        )

        if (cur.difficulty.strictCover && newCover <= 0) {
            finishMission(reachedExit = false, timedOut = false)
        }
    }

    fun onRevisitClearedZone() {
        val cur = _state.value
        if (!cur.difficulty.strictCover || cur.phase != MissionPhase.HUNTING) return
        val now = System.currentTimeMillis()
        if (now - lastRevisitPenaltyMs < 15_000L) return
        lastRevisitPenaltyMs = now

        val newCover = (cur.coverIntegrity - 5).coerceAtLeast(0)
        _state.value = cur.copy(coverIntegrity = newCover)
        if (newCover <= 0) {
            finishMission(reachedExit = false, timedOut = false)
        }
    }

    fun finishMission(
        reachedExit: Boolean = true,
        timedOut: Boolean = false,
    ) {
        timerJob?.cancel()
        val cur = _state.value
        val mapState = ariadneMapEngine.state.value
        ariadneMapEngine.stopSession()

        val acquired = TargetManager.completedTargets.size
        val missing = TargetManager.targets.toList()
        val total = max(1, acquired + missing.size)
        val budgetExceeded = TargetManager.totalBudget > 0f && TargetManager.spentBudget > TargetManager.totalBudget

        val (outcome, rank) = evaluateOutcome(
            acquiredCount = acquired,
            totalCount = total,
            budgetExceeded = budgetExceeded,
            coverIntegrity = cur.coverIntegrity,
            timedOut = timedOut,
            reachedExit = reachedExit,
        )

        val baseSummary = MissionSummary(
            codename = cur.codename,
            outcome = outcome,
            rank = rank,
            acquiredCount = acquired,
            totalCount = total,
            elapsedSeconds = cur.elapsedSeconds,
            spentBudget = TargetManager.spentBudget,
            totalBudget = TargetManager.totalBudget,
            coverIntegrity = cur.coverIntegrity,
            distanceMeters = mapState.totalDistanceMeters,
            departmentsVisited = mapState.visitedDepartments.size,
            missingItems = missing,
        )
        val xpEarned = PilotProfileManager.recordMissionResult(baseSummary)
        val summary = baseSummary.copy(xpEarned = xpEarned)

        if (acquired > 0 && TargetManager.spentBudget > 0f) {
            PriceHistoryStore.recordTripReceipt(
                spentRub = TargetManager.spentBudget,
                budgetRub = TargetManager.totalBudget,
                itemsCount = acquired,
            )
            val fullBasket = TargetManager.completedTargets.toList() + missing
            WeeklyGroceryPlanner.saveLastWeeklyBasket(fullBasket, TargetManager.totalBudget)
        }

        _state.value = cur.copy(
            phase = MissionPhase.FINISHED,
            acquiredCount = acquired,
            totalItemsCount = total,
            summary = summary,
        )
    }

    fun resumeHunting() {
        val cur = _state.value
        val pending = TargetManager.targets.size
        val phase = if (pending > 0) MissionPhase.HUNTING else MissionPhase.EXTRACTION
        val extraTime = if (cur.difficulty.hasCountdown && cur.remainingSeconds <= 15) 120 else cur.remainingSeconds
        ariadneMapEngine.startSession()
        _state.value = cur.copy(
            phase = phase,
            remainingSeconds = extraTime,
            coverIntegrity = max(35, cur.coverIntegrity),
            summary = null,
        )
        startTicker()
    }

    fun resetMission() {
        timerJob?.cancel()
        ariadneMapEngine.stopSession()
        _state.value = MissionState()
    }

    private fun startTicker() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (true) {
                delay(1000L)
                val cur = _state.value
                if (cur.phase != MissionPhase.HUNTING && cur.phase != MissionPhase.EXTRACTION) break

                val nextElapsed = cur.elapsedSeconds + 1
                val nextRemaining = if (cur.difficulty.hasCountdown) {
                    (cur.remainingSeconds - 1).coerceAtLeast(0)
                } else {
                    0
                }

                _state.value = cur.copy(
                    elapsedSeconds = nextElapsed,
                    remainingSeconds = nextRemaining,
                )

                if (cur.difficulty.hasCountdown && nextRemaining <= 0) {
                    finishMission(reachedExit = false, timedOut = true)
                    break
                }
            }
        }
    }

    companion object {
        val PRESETS: List<MissionPreset> = listOf(
            MissionPreset(
                id = "borsch",
                codename = "ОПЕРАЦИЯ: БОРЩ",
                subtitle = "7 ингредиентов · овощи, мясо, молочное, специи",
                budgetRub = 1500f,
                items = listOf(
                    TargetManager.TargetItem("Свёкла", 1f, 65f, department = Department.VEGETABLES),
                    TargetManager.TargetItem("Капуста", 1f, 90f, department = Department.VEGETABLES),
                    TargetManager.TargetItem("Картофель", 1f, 110f, department = Department.VEGETABLES),
                    TargetManager.TargetItem("Морковь", 1f, 60f, department = Department.VEGETABLES),
                    TargetManager.TargetItem("Говядина", 1f, 550f, department = Department.MEAT),
                    TargetManager.TargetItem("Сметана", 1f, 130f, department = Department.DAIRY),
                    TargetManager.TargetItem("Специи и чеснок", 1f, 95f, department = Department.GROCERY),
                ),
            ),
            MissionPreset(
                id = "breakfast",
                codename = "ОПЕРАЦИЯ: ЗАВТРАК",
                subtitle = "5 товаров · молочное, выпечка, напитки",
                budgetRub = 1200f,
                items = listOf(
                    TargetManager.TargetItem("Молоко", 1f, 120f, department = Department.DAIRY),
                    TargetManager.TargetItem("Хлеб", 1f, 60f, department = Department.BAKERY),
                    TargetManager.TargetItem("Яйца", 1f, 140f, department = Department.DAIRY),
                    TargetManager.TargetItem("Сыр", 1f, 260f, department = Department.DAIRY),
                    TargetManager.TargetItem("Кофе", 1f, 420f, department = Department.DRINKS),
                ),
            ),
            MissionPreset(
                id = "custom",
                codename = "СВОЯ МИССИЯ",
                subtitle = "Ваш текущий список покупок и бюджет",
                budgetRub = 3000f,
                items = emptyList(),
            ),
        )

        fun evaluateOutcome(
            acquiredCount: Int,
            totalCount: Int,
            budgetExceeded: Boolean,
            coverIntegrity: Int,
            timedOut: Boolean,
            reachedExit: Boolean,
        ): Pair<MissionOutcome, MissionRank> {
            val safeTotal = max(1, totalCount)
            val ratio = acquiredCount.toFloat() / safeTotal.toFloat()

            if (coverIntegrity <= 0 || (timedOut && ratio < 0.5f) || ratio < 0.5f) {
                return MissionOutcome.FAILED to MissionRank.F
            }

            if (acquiredCount >= safeTotal) {
                val rank = if (!budgetExceeded && coverIntegrity >= 85 && reachedExit && !timedOut) {
                    MissionRank.S
                } else {
                    MissionRank.A
                }
                return MissionOutcome.PERFECT_VICTORY to rank
            }

            val rank = if (ratio >= 0.75f) MissionRank.B else MissionRank.C
            return MissionOutcome.PARTIAL_SUCCESS to rank
        }
    }
}
