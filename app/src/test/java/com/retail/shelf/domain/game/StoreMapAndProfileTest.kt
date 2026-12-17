package com.retail.shelf.domain.game

import com.retail.shelf.data.navigation.AriadneGraph
import com.retail.shelf.data.navigation.StoreMapStore
import com.retail.shelf.domain.manager.TargetManager.Department
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreMapAndProfileTest {

    @Test
    fun `AriadneGraph snapshot encode and decode round-trips cleanly`() {
        val graph = AriadneGraph()
        repeat(4) { graph.recordStep(headingDeg = 0f, stepLengthMeters = 0.7f) }
        graph.tagCurrentZone(Department.DAIRY)
        repeat(4) { graph.recordStep(headingDeg = 90f, stepLengthMeters = 0.7f) }
        graph.tagCurrentZone(Department.VEGETABLES)

        val snap = graph.exportSnapshot()
        val encoded = StoreMapStore.encodeSnapshot(snap)
        val decoded = StoreMapStore.decodeSnapshot(encoded)
        assertNotNull(decoded)
        assertEquals(snap.nodes.size, decoded!!.nodes.size)
        assertEquals(snap.edges.size, decoded.edges.size)
        assertTrue(Department.DAIRY in decoded.discoveredDepartments)
        assertTrue(Department.VEGETABLES in decoded.discoveredDepartments)

        val restored = AriadneGraph()
        restored.importSnapshot(decoded)
        val dir = restored.computeDirectionToDepartment(Department.VEGETABLES)
        assertNotNull(dir)
        assertTrue(dir!!.remainingMeters > 0f)
    }

    @Test
    fun `PilotProgression calculates XP and rank tiers`() {
        assertEquals("K-600", PilotProgression.rankForXp(0).code)
        assertEquals("K-800", PilotProgression.rankForXp(250).code)
        assertEquals("K-1000", PilotProgression.rankForXp(1200).code)
        assertEquals("CYBERNET", PilotProgression.rankForXp(2500).code)

        val xp = PilotProgression.calculateMissionXp(
            outcome = MissionOutcome.PERFECT_VICTORY,
            rank = MissionRank.S,
            acquiredCount = 5,
            departmentsVisited = 3,
        )
        assertEquals(140 + 90 + 75 + 30, xp)
    }
}
