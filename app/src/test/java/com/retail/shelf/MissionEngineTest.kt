package com.retail.shelf

import com.retail.shelf.domain.game.MissionEngine
import com.retail.shelf.domain.game.MissionOutcome
import com.retail.shelf.domain.game.MissionRank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionEngineTest {

    @Test
    fun `borsch preset contains 7 ingredients and valid budget`() {
        val borsch = MissionEngine.PRESETS.first { it.id == "borsch" }
        assertEquals(7, borsch.items.size)
        assertEquals(1500f, borsch.budgetRub)
        assertTrue(borsch.items.any { it.name.contains("Свёкла") })
        assertTrue(borsch.items.any { it.name.contains("Говядина") })
    }

    @Test
    fun `evaluateOutcome returns S, A, B, C, and F ranks accurately`() {
        // 100% acquired, within budget, high cover, reached exit -> S
        assertEquals(
            MissionOutcome.PERFECT_VICTORY to MissionRank.S,
            MissionEngine.evaluateOutcome(
                acquiredCount = 7,
                totalCount = 7,
                budgetExceeded = false,
                coverIntegrity = 100,
                timedOut = false,
                reachedExit = true,
            ),
        )

        // 100% acquired, budget exceeded -> A
        assertEquals(
            MissionOutcome.PERFECT_VICTORY to MissionRank.A,
            MissionEngine.evaluateOutcome(
                acquiredCount = 7,
                totalCount = 7,
                budgetExceeded = true,
                coverIntegrity = 100,
                timedOut = false,
                reachedExit = true,
            ),
        )

        // 6/7 (~85%) -> PARTIAL_SUCCESS B
        assertEquals(
            MissionOutcome.PARTIAL_SUCCESS to MissionRank.B,
            MissionEngine.evaluateOutcome(
                acquiredCount = 6,
                totalCount = 7,
                budgetExceeded = false,
                coverIntegrity = 90,
                timedOut = true,
                reachedExit = false,
            ),
        )

        // 4/7 (~57%) -> PARTIAL_SUCCESS C
        assertEquals(
            MissionOutcome.PARTIAL_SUCCESS to MissionRank.C,
            MissionEngine.evaluateOutcome(
                acquiredCount = 4,
                totalCount = 7,
                budgetExceeded = false,
                coverIntegrity = 80,
                timedOut = false,
                reachedExit = false,
            ),
        )

        // < 50% or 0 cover -> FAILED F
        assertEquals(
            MissionOutcome.FAILED to MissionRank.F,
            MissionEngine.evaluateOutcome(
                acquiredCount = 2,
                totalCount = 7,
                budgetExceeded = false,
                coverIntegrity = 80,
                timedOut = true,
                reachedExit = false,
            ),
        )
        assertEquals(
            MissionOutcome.FAILED to MissionRank.F,
            MissionEngine.evaluateOutcome(
                acquiredCount = 7,
                totalCount = 7,
                budgetExceeded = true,
                coverIntegrity = 0,
                timedOut = false,
                reachedExit = false,
            ),
        )
    }
}
