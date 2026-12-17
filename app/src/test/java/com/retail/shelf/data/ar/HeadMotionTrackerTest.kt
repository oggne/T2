package com.retail.shelf.data.ar

import android.hardware.SensorManager
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Test

class HeadMotionTrackerTest {

    @Test
    fun `remapAxesForDisplayRotation maps all four screen rotations`() {
        assertEquals(
            SensorManager.AXIS_X to SensorManager.AXIS_Z,
            HeadMotionTracker.remapAxesForDisplayRotation(Surface.ROTATION_0),
        )
        assertEquals(
            SensorManager.AXIS_Z to SensorManager.AXIS_MINUS_X,
            HeadMotionTracker.remapAxesForDisplayRotation(Surface.ROTATION_90),
        )
        assertEquals(
            SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Z,
            HeadMotionTracker.remapAxesForDisplayRotation(Surface.ROTATION_180),
        )
        assertEquals(
            SensorManager.AXIS_MINUS_Z to SensorManager.AXIS_X,
            HeadMotionTracker.remapAxesForDisplayRotation(Surface.ROTATION_270),
        )
    }
}
