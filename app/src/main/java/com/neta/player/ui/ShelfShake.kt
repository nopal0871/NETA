package com.neta.player.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.math.sqrt

// Deteksi kocok HP; sensor hanya aktif selama rak terlihat.
@Composable
internal fun ShakeEffect(enabled: Boolean, onShake: () -> Unit) {
    val context = LocalContext.current
    val shake by rememberUpdatedState(onShake)
    DisposableEffect(enabled) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            var hits = 0
            var first = 0L
            var last = 0L
            var done = 0L

            override fun onSensorChanged(event: SensorEvent) {
                val (x, y, z) = event.values
                if (sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH < 2.2f) return
                val now = SystemClock.elapsedRealtime()
                if (now - done < 2000 || now - last < 100) return
                last = now
                if (now - first > 900) {
                    first = now
                    hits = 0
                }
                if (++hits >= 3) {
                    hits = 0
                    done = now
                    shake()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                if (enabled && sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            }

            override fun onPause(owner: LifecycleOwner) {
                manager.unregisterListener(listener)
            }
        }
        val lifecycle = (context as? LifecycleOwner)?.lifecycle
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            manager.unregisterListener(listener)
        }
    }
}
