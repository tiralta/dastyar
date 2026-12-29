package ir.dastyar.agent

import android.app.NotificationManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.location.LocationManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings

/**
 * 2.32.49 §148 — the phone values the app reads ITSELF for [OutcomeContract] SETTING clauses (Blolabel rule 1: measure the value, never
 * screen similarity). Read once when a task starts (before) and again when success is claimed (after). No permission beyond the ones the
 * app already holds (ACCESS_WIFI_STATE); each value is optional: a value that cannot be read is simply absent (the clause then counts only
 * the action's own verified/OK result). Never throws.
 */
object EvidenceProbe {
    private fun put(m: MutableMap<OutcomeContract.Knob, Int>, k: OutcomeContract.Knob, f: () -> Int?) {
        try { f()?.let { m[k] = it } } catch (_: Throwable) {}
    }

    fun read(c: Context): Map<OutcomeContract.Knob, Int> {
        val m = HashMap<OutcomeContract.Knob, Int>()
        val cr = c.contentResolver
        val am = c.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        put(m, OutcomeContract.Knob.BRIGHTNESS) { EvidenceWatcher.brightnessPercent(Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS)) }
        put(m, OutcomeContract.Knob.VOLUME) {
            am?.let { if (Build.VERSION.SDK_INT >= 23 && it.isStreamMute(AudioManager.STREAM_MUSIC)) 0
                else EvidenceWatcher.percent(it.getStreamVolume(AudioManager.STREAM_MUSIC), it.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) }
        }
        put(m, OutcomeContract.Knob.RING) {
            am?.let { if (it.ringerMode != AudioManager.RINGER_MODE_NORMAL) 0
                else EvidenceWatcher.percent(it.getStreamVolume(AudioManager.STREAM_RING), it.getStreamMaxVolume(AudioManager.STREAM_RING)) }
        }
        put(m, OutcomeContract.Knob.WIFI) { (c.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.let { if (it.isWifiEnabled) 1 else 0 } }
        put(m, OutcomeContract.Knob.BLUETOOTH) { when (Settings.Global.getInt(cr, Settings.Global.BLUETOOTH_ON, -1)) { 0 -> 0; 1 -> 1; else -> null } }
        put(m, OutcomeContract.Knob.AIRPLANE) { if (Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, 0) != 0) 1 else 0 }
        put(m, OutcomeContract.Knob.ROTATION) { if (Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0) != 0) 1 else 0 }
        put(m, OutcomeContract.Knob.DND) {
            (c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.currentInterruptionFilter?.let { f ->
                when (f) { NotificationManager.INTERRUPTION_FILTER_ALL -> 0; NotificationManager.INTERRUPTION_FILTER_UNKNOWN -> null; else -> 1 }
            }
        }
        put(m, OutcomeContract.Knob.LOCATION) {
            if (Build.VERSION.SDK_INT >= 28) (c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.let { if (it.isLocationEnabled) 1 else 0 } else null
        }
        put(m, OutcomeContract.Knob.DARK) {
            when ((c.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.nightMode) {
                UiModeManager.MODE_NIGHT_YES -> 1
                UiModeManager.MODE_NIGHT_NO -> 0
                else -> if ((c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) 1 else 0
            }
        }
        return m
    }

    /** one compact line for the diagnostics log (numbers only) */
    fun line(m: Map<OutcomeContract.Knob, Int>?): String = m?.entries?.joinToString(" ") { "${it.key.name.lowercase()}=${it.value}" } ?: "-"
}
