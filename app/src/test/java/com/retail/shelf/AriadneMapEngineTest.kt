package com.retail.shelf

import com.retail.shelf.data.navigation.AriadneGraph
import com.retail.shelf.domain.manager.TargetManager.Department
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AriadneMapEngineTest {

    @Test
    fun `graph records steps, closes loops, and computes shortest exit path bypassing dead ends`() {
        val graph = AriadneGraph()

        // Walk North 6 steps (~3.9m) from ENTRY (0,0) -> creates nodes along North corridor
        repeat(6) { graph.recordStep(headingDeg = 0f) }
        graph.tagCurrentZone(Department.HARDWARE)

        // Detour East 4 steps (~2.6m) into a dead-end, then walk West 4 steps back to corridor
        repeat(4) { graph.recordStep(headingDeg = 90f) }
        repeat(4) { graph.recordStep(headingDeg = 270f) }

        // Walk North 3 more steps (~1.95m) into VEGETABLES
        repeat(3) { graph.recordStep(headingDeg = 0f) }
        graph.tagCurrentZone(Department.VEGETABLES)

        val exitGuidance = graph.computeShortestPathToExit()
        assertTrue(exitGuidance.pathNodes.isNotEmpty())
        assertTrue(exitGuidance.pathNodes.last().isExit)
        // Shortest path via loop closure should be far shorter than total walked distance
        assertTrue(
            "Shortest exit path (${exitGuidance.remainingMeters}m) should be shorter than total walked (${graph.totalDistanceMeters}m)",
            exitGuidance.remainingMeters < graph.totalDistanceMeters,
        )

        // Revisit check: VEGETABLES is no longer needed, HARDWARE is needed
        assertTrue(graph.isRevisitingClearedZone(neededDepts = setOf(Department.MEAT)))
        assertFalse(graph.isRevisitingClearedZone(neededDepts = setOf(Department.VEGETABLES)))

        // Can route back to previously discovered HARDWARE
        val hwRoute = graph.computeDirectionToDepartment(Department.HARDWARE)
        assertNotNull(hwRoute)
        assertEquals(Department.HARDWARE, hwRoute?.pathNodes?.last()?.department)
    }
}
