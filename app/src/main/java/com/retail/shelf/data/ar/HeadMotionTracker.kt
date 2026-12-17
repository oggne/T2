package com.retail.shelf.data.ar

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import androidx.compose.ui.geometry.Offset
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Lightweight 3DoF head-motion stabilizer using IMU rotation vector (or gyroscope fallback).
 * Computes sub-frame pixel offsets so AR contours and 3D scan masks stay locked to real-world
 * objects at 60-120 FPS between neural network frames on INMO Air 3 and phones.
 */
@Singleton
class HeadMotionTracker @Inject constructor(
    @ApplicationContext context: Context,
) : SensorEventListener {

    private data class OrientationSample(
        val timeMs: Long,
        val yawDeg: Float,
        val pitchDeg: Float,
    )

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val rotationSensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gyroSensor: Sensor? =
        if (rotationSensor == null) sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) else null

    private val rotationMatrix = FloatArray(9)
    private val remappedRotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private val history = ArrayDeque<OrientationSample>(32)

    @Volatile
    private var displayRotation: Int = Surface.ROTATION_0
    private var currentYawDeg = 0f
    private var currentPitchDeg = 0f
    private var lastGyroNs = 0L
    private var isActive = false
    private var activeLowPower = false

    init {
        val dm = context.applicationContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        displayRotation = dm?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    @Synchronized
    fun setDisplayRotation(rotation: Int) {
        if (displayRotation != rotation) {
            displayRotation = rotation
            history.clear()
        }
    }

    @Synchronized
    fun start(lowPower: Boolean = false) {
        if (isActive && activeLowPower == lowPower) return
        val sm = sensorManager ?: return
        val sensor = rotationSensor ?: gyroSensor ?: return
        if (isActive) {
            sm.unregisterListener(this)
        }
        val delay = if (lowPower) SensorManager.SENSOR_DELAY_UI else SensorManager.SENSOR_DELAY_GAME
        isActive = sm.registerListener(this, sensor, delay)
        activeLowPower = lowPower
    }

    @Synchronized
    fun stop() {
        if (!isActive) return
        sensorManager?.unregisterListener(this)
        isActive = false
        lastGyroNs = 0L
        history.clear()
    }

    @Synchronized
    fun getCurrentYawDeg(): Float = currentYawDeg

    @Synchronized
    fun getCurrentPitchDeg(): Float = currentPitchDeg

    @Synchronized
    fun getOrientationSnapshot(): Pair<Float, Float> = currentYawDeg to currentPitchDeg

    @Synchronized
    fun isTrackingActive(): Boolean = isActive

    @Synchronized
    fun getAngularDeltaDegSince(startYawDeg: Float, startPitchDeg: Float): Float {
        if (!isActive) return 0f
        val dYaw = normalizeAngleDelta(currentYawDeg - startYawDeg)
        val dPitch = normalizeAngleDelta(currentPitchDeg - startPitchDeg)
        return hypot(dYaw.toDouble(), dPitch.toDouble()).toFloat()
    }

    @Synchronized
    fun getUnclampedPixelShiftBetween(
        fromYawDeg: Float,
        fromPitchDeg: Float,
        frameWidth: Float,
        frameHeight: Float,
        horizontalFovDeg: Float = 55f,
    ): Pair<Float, Float> {
        if (!isActive || frameWidth <= 0f || frameHeight <= 0f) return 0f to 0f
        val dYaw = normalizeAngleDelta(currentYawDeg - fromYawDeg)
        val dPitch = normalizeAngleDelta(currentPitchDeg - fromPitchDeg)
        val vFov = horizontalFovDeg * (frameHeight / frameWidth)
        val dx = (-dYaw / horizontalFovDeg) * frameWidth
        val dy = (dPitch / vFov) * frameHeight
        return dx to dy
    }

    @Synchronized
    fun getPixelShiftSince(
        frameTimestampMs: Long,
        screenWidth: Float,
        screenHeight: Float,
        horizontalFovDeg: Float = 36f,
    ): Offset {
        if (!isActive || history.isEmpty() || screenWidth <= 0f || screenHeight <= 0f) {
            return Offset.Zero
        }

        val sample = findClosestSample(frameTimestampMs) ?: return Offset.Zero
        val dYaw = normalizeAngleDelta(currentYawDeg - sample.yawDeg)
        val dPitch = normalizeAngleDelta(currentPitchDeg - sample.pitchDeg)

        val vFov = horizontalFovDeg * (screenHeight / screenWidth)
        val dx = (-dYaw / horizontalFovDeg) * screenWidth
        val dy = (dPitch / vFov) * screenHeight

        return Offset(
            x = dx.coerceIn(-MAX_SHIFT_PX, MAX_SHIFT_PX),
            y = dy.coerceIn(-MAX_SHIFT_PX, MAX_SHIFT_PX),
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        val nowMs = System.currentTimeMillis()
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR,
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                val (axisX, axisY) = remapAxesForDisplayRotation(displayRotation)
                SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedRotationMatrix)
                SensorManager.getOrientation(remappedRotationMatrix, orientationAngles)
                val yaw = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
                val pitch = Math.toDegrees(orientationAngles[1].toDouble()).toFloat()
                recordSample(nowMs, yaw, pitch)
            }
            Sensor.TYPE_GYROSCOPE -> {
                if (lastGyroNs != 0L) {
                    val dt = (event.timestamp - lastGyroNs) * 1e-9f
                    if (dt in 0f..0.2f) {
                        val radToDeg = (180.0 / PI).toFloat()
                        val (rawYawRate, rawPitchRate) = when (displayRotation) {
                            Surface.ROTATION_90 -> -event.values[0] to -event.values[1]
                            Surface.ROTATION_180 -> event.values[1] to -event.values[0]
                            Surface.ROTATION_270 -> event.values[0] to event.values[1]
                            else -> -event.values[1] to event.values[0]
                        }
                        val yaw = currentYawDeg + rawYawRate * dt * radToDeg
                        val pitch = currentPitchDeg + rawPitchRate * dt * radToDeg
                        recordSample(nowMs, yaw, pitch)
                    }
                }
                lastGyroNs = event.timestamp
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Synchronized
    private fun recordSample(timeMs: Long, yaw: Float, pitch: Float) {
        currentYawDeg = yaw
        currentPitchDeg = pitch
        history.addLast(OrientationSample(timeMs, yaw, pitch))
        while (history.size > 30) {
            history.removeFirst()
        }
    }

    private fun findClosestSample(targetMs: Long): OrientationSample? {
        var best: OrientationSample? = null
        var bestDiff = Long.MAX_VALUE
        for (s in history) {
            val diff = abs(s.timeMs - targetMs)
            if (diff < bestDiff) {
                bestDiff = diff
                best = s
            }
        }
        return if (bestDiff <= 1200L) best else null
    }

    private fun normalizeAngleDelta(delta: Float): Float {
        var d = delta
        while (d > 180f) d -= 360f
        while (d < -180f) d += 360f
        return d
    }

    companion object {
        private const val MAX_SHIFT_PX = 120f

        /**
         * Maps device orientation for camera-forward rear-facing AR use (plane perpendicular
         * to line of sight), accounting for current screen rotation.
         */
        fun remapAxesForDisplayRotation(displayRotation: Int): Pair<Int, Int> {
            return when (displayRotation) {
                Surface.ROTATION_90 -> SensorManager.AXIS_Z to SensorManager.AXIS_MINUS_X
                Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Z
                Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Z to SensorManager.AXIS_X
                else -> SensorManager.AXIS_X to SensorManager.AXIS_Z
            }
        }
    }
}
