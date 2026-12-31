package com.iannox.kibo.themes

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import kotlin.math.abs

/** How far the phone leans from how it is being held, each way from -1 to 1. */
internal class Tilt {
    var x = 0f
        private set
    var y = 0f
        private set
    private var restX = Float.NaN
    private var restY = 0f

    /** Takes where gravity pulls, in parts of it, along the screen's sides. */
    fun feed(pullX: Float, pullY: Float) {
        if (restX.isNaN()) {
            restX = pullX
            restY = pullY
        }
        // However one sits or lies down, that soon becomes the way it is held.
        restX += (pullX - restX) * REST_SPEED
        restY += (pullY - restY) * REST_SPEED
        x += (((pullX - restX) / FULL).coerceIn(-1f, 1f) - x) * SPEED
        y += (((pullY - restY) / FULL).coerceIn(-1f, 1f) - y) * SPEED
    }

    /** The next reading is the way it is held. */
    fun reset() {
        restX = Float.NaN
    }

    private companion object {
        /** About twenty degrees. */
        const val FULL = 0.35f
        const val SPEED = 0.15f
        const val REST_SPEED = 0.01f
    }
}

/** The [Tilt] of this phone; [onChange] runs as it changes enough to be seen. */
internal class TiltSensor(context: Context, private val onChange: () -> Unit) : SensorEventListener, DisplayManager.DisplayListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val displays = context.getSystemService(DisplayManager::class.java)
    private var tilt = Tilt()
    private var isOn = false
    private var rotation = Surface.ROTATION_0
    var x = 0f
        private set
    var y = 0f
        private set

    fun start() {
        if (isOn) return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        onDisplayChanged(Display.DEFAULT_DISPLAY)
        // Turned from one side to the other, the phone opens nothing anew.
        displays.registerDisplayListener(this, null)
        // Not from where it was left, which would show as a jump.
        tilt = Tilt()
        x = 0f
        y = 0f
        isOn = sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!isOn) return
        sensors.unregisterListener(this)
        displays.unregisterDisplayListener(this)
        isOn = false
    }

    override fun onDisplayChanged(display: Int) {
        val now = displays.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: return
        if (now != rotation) tilt.reset()
        rotation = now
    }

    override fun onDisplayAdded(display: Int) = Unit
    override fun onDisplayRemoved(display: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        val pullX = event.values[0] / SensorManager.GRAVITY_EARTH
        val pullY = event.values[1] / SensorManager.GRAVITY_EARTH
        when (rotation) {
            Surface.ROTATION_90 -> tilt.feed(-pullY, pullX)
            Surface.ROTATION_180 -> tilt.feed(-pullX, -pullY)
            Surface.ROTATION_270 -> tilt.feed(pullY, -pullX)
            else -> tilt.feed(pullX, pullY)
        }
        // In a hand it never stands quite still.
        if (abs(tilt.x - x) < SEEN && abs(tilt.y - y) < SEEN) return
        x = tilt.x
        y = tilt.y
        onChange()
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        const val SEEN = 0.01f
    }
}
