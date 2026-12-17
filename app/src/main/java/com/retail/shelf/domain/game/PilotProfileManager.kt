package com.retail.shelf.domain.game

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Pure-Kotlin T-800 progression math & rank table.
 */
object PilotProgression {

    data class PilotRank(
        val level: Int,
        val code: String,
        val titleRu: String,
        val minXp: Int,
        val nextXp: Int?,
    )

    private val RANKS = listOf(
        PilotRank(1, "K-600", "СТАЖЁР", 0, 250),
        PilotRank(2, "K-800", "РАЗВЕДЧИК", 250, 650),
        PilotRank(3, "K-850", "ОПЕРАТИВНИК", 650, 1200),
        PilotRank(4, "K-1000", "ЖИДКИЙ МЕТАЛЛ", 1200, 2000),
        PilotRank(5, "CYBERNET", "КИБЕР-СТРАТЕГ", 2000, null),
    )

    fun rankForXp(xp: Int): PilotRank {
        return RANKS.lastOrNull { xp >= it.minXp } ?: RANKS.first()
    }

    fun calculateMissionXp(
        outcome: MissionOutcome,
        rank: MissionRank,
        acquiredCount: Int,
        departmentsVisited: Int,
    ): Int {
        val base = when (outcome) {
            MissionOutcome.PERFECT_VICTORY -> 140
            MissionOutcome.PARTIAL_SUCCESS -> 75
            MissionOutcome.FAILED -> 25
        }
        val rankBonus = when (rank) {
            MissionRank.S -> 90
            MissionRank.A -> 55
            MissionRank.B -> 30
            MissionRank.C -> 15
            MissionRank.F -> 0
        }
        val itemXp = acquiredCount.coerceAtLeast(0) * 15
        val exploreXp = departmentsVisited.coerceAtLeast(0) * 10
        return base + rankBonus + itemXp + exploreXp
    }
}

data class PilotProfile(
    val totalXp: Int = 0,
    val missionsCompleted: Int = 0,
    val perfectMissions: Int = 0,
    val totalDistanceMeters: Float = 0f,
) {
    val rank: PilotProgression.PilotRank get() = PilotProgression.rankForXp(totalXp)
}

object PilotProfileManager {
    private const val PREFS_NAME = "t2_pilot_profile"
    private const val KEY_XP = "total_xp"
    private const val KEY_MISSIONS = "missions_completed"
    private const val KEY_PERFECT = "perfect_missions"
    private const val KEY_DISTANCE = "total_distance"

    private var prefs: SharedPreferences? = null

    var profile by mutableStateOf(PilotProfile())
        private set

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        profile = PilotProfile(
            totalXp = sp.getInt(KEY_XP, 0),
            missionsCompleted = sp.getInt(KEY_MISSIONS, 0),
            perfectMissions = sp.getInt(KEY_PERFECT, 0),
            totalDistanceMeters = sp.getFloat(KEY_DISTANCE, 0f),
        )
    }

    fun recordMissionResult(summary: MissionSummary): Int {
        val earned = PilotProgression.calculateMissionXp(
            outcome = summary.outcome,
            rank = summary.rank,
            acquiredCount = summary.acquiredCount,
            departmentsVisited = summary.departmentsVisited,
        )
        val cur = profile
        val updated = cur.copy(
            totalXp = cur.totalXp + earned,
            missionsCompleted = cur.missionsCompleted + 1,
            perfectMissions = cur.perfectMissions + if (summary.outcome == MissionOutcome.PERFECT_VICTORY) 1 else 0,
            totalDistanceMeters = cur.totalDistanceMeters + summary.distanceMeters,
        )
        profile = updated
        prefs?.edit()?.apply {
            putInt(KEY_XP, updated.totalXp)
            putInt(KEY_MISSIONS, updated.missionsCompleted)
            putInt(KEY_PERFECT, updated.perfectMissions)
            putFloat(KEY_DISTANCE, updated.totalDistanceMeters)
            apply()
        }
        return earned
    }

    fun resetProfile() {
        profile = PilotProfile()
        prefs?.edit()?.clear()?.apply()
    }
}
