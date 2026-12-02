package com.serthekk.watercat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nothing.ketchum.Common
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphManager
import java.util.Calendar

/*
 * The Glyph lights on the back of Nothing phones (Phone (2a) and others), through Nothing's
 * Glyph Developer Kit (glyph-matrix-sdk, downloaded by app/build.gradle.kts). For a phone on
 * silent: a water reminder makes the lights fill up like a glass of water, three times; an
 * alarm makes them breathe. Lights have their own "do not disturb": a time window, a pause,
 * and the phone's own Do Not Disturb.
 *
 * Nothing only lets foreground apps drive the lights, so each flash runs in a short
 * foreground service ([GlyphService], a few seconds). If the lights still stay dark, Nothing's
 * own Glyph settings can light up for WaterCat's notifications instead (Settings card).
 */
object GlyphLights {
    private const val TAG = "WaterCat/Glyph"

    /** A Nothing phone on Android 14+ (what the kit supports). */
    fun supported(): Boolean = Build.VERSION.SDK_INT >= 34 && Build.MANUFACTURER.equals("Nothing", ignoreCase = true)

    /** Whether the lights may flash now (pure: GlyphLightsTest). [minute] = minute of the day. */
    fun allowed(s: State, minute: Int, now: Long, systemDnd: Boolean, alarm: Boolean = false): Boolean = when {
        !(if (alarm) s.glyphAlarms else s.glyphEnabled) -> false
        s.glyphPausedUntil > now -> false
        s.glyphDnd && isQuietAt(minute, s.glyphDndStart, s.glyphDndEnd) -> false
        s.glyphFollowSystemDnd && systemDnd -> false
        else -> true
    }

    /** One line for Settings: why the lights are (not) on right now. */
    fun statusLine(s: State, minute: Int, now: Long, systemDnd: Boolean, time: (Long) -> String, hhmm: (String) -> String): String = when {
        !s.glyphEnabled && !s.glyphAlarms -> "Lights are off."
        s.glyphPausedUntil > now -> "⏸ Lights paused until ${time(s.glyphPausedUntil)}."
        s.glyphDnd && isQuietAt(minute, s.glyphDndStart, s.glyphDndEnd) -> "🌙 Lights' do not disturb until ${hhmm(s.glyphDndEnd)}."
        s.glyphFollowSystemDnd && systemDnd -> "🌙 The phone is on Do Not Disturb: lights stay off."
        else -> "💡 Lights are on for ${listOfNotNull("reminders".takeIf { s.glyphEnabled }, "alarms".takeIf { s.glyphAlarms }).joinToString(" and ")}."
    }

    fun systemDnd(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(NotificationManager::class.java).currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
    }.getOrDefault(false)

    private fun minuteNow(now: Long) = Calendar.getInstance().apply { timeInMillis = now }.let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

    /** Flashes the lights ("reminder" = water filling up, "alarm" = breathing), if allowed. [test] skips the rules. */
    fun flash(ctx: Context, pattern: String = "reminder", test: Boolean = false) {
        if (!supported()) return
        val now = System.currentTimeMillis()
        if (!test && !allowed(Store.get(ctx).now, minuteNow(now), now, systemDnd(ctx), alarm = pattern == "alarm")) return
        try {
            ctx.startForegroundService(Intent(ctx, GlyphService::class.java).putExtra(GlyphService.EXTRA_PATTERN, pattern))
        } catch (e: Exception) { // e.g. not allowed to start a foreground service right now
            Log.w(TAG, "could not start the lights", e)
        }
    }

    /** Pauses the lights until [until] (0 = resume). */
    fun pause(ctx: Context, until: Long) { Store.get(ctx).update { it.copy(glyphPausedUntil = until) } }
}

/** Plays one light pattern for a few seconds, then lets go of the lights and stops. */
class GlyphService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var gm: GlyphManager? = null
    private var done = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        if (gm != null) return START_NOT_STICKY // already playing
        val pattern = intent?.getStringExtra(EXTRA_PATTERN) ?: "reminder"
        done = false
        try {
            val m = GlyphManager.getInstance(applicationContext)
            gm = m
            m.init(object : GlyphManager.Callback {
                override fun onServiceConnected(name: ComponentName) {
                    try {
                        register(m)
                        m.openSession()
                        play(m, pattern)
                    } catch (e: Exception) {
                        Log.w(TAG, "lights refused", e)
                        finish()
                    }
                }

                override fun onServiceDisconnected(name: ComponentName) = finish()
            })
        } catch (e: Throwable) { // not a Nothing phone after all, or the system service is missing
            Log.w(TAG, "no Glyph service", e)
            finish()
        }
        handler.postDelayed({ finish() }, 12_000) // never hold the lights for long
        return START_NOT_STICKY
    }

    private fun register(m: GlyphManager) {
        val device = when {
            Common.is23111() -> Glyph.DEVICE_23111 // Phone (2a)
            Common.is23113() -> Glyph.DEVICE_23113 // Phone (2a) Plus
            Common.is22111() -> Glyph.DEVICE_22111
            Common.is20111() -> Glyph.DEVICE_20111
            Common.is24111() -> Glyph.DEVICE_24111
            Common.is25111() -> Glyph.DEVICE_25111
            Common.is25131() -> Glyph.DEVICE_25131
            else -> null
        }
        if (device != null) m.register(device) else m.register()
    }

    private fun play(m: GlyphManager, pattern: String) {
        if (pattern == "alarm") { // every zone breathes a few times
            val frame = m.getGlyphFrameBuilder().buildChannelA().buildChannelB().buildChannelC().buildPeriod(900).buildCycles(5).buildInterval(150).build()
            m.animate(frame)
            handler.postDelayed({ finish() }, 6_000)
            return
        }
        // a glass filling up: the long strip rises 0 -> 100 %, three times
        val frame = m.getGlyphFrameBuilder().buildChannelC().build()
        val roundMs = 1_400L
        for (round in 0 until 3) {
            for (step in 0..20) handler.postDelayed({ if (!done) runCatching { m.displayProgress(frame, step * 5) } }, round * roundMs + step * 40L)
            handler.postDelayed({ if (!done) runCatching { m.turnOff() } }, round * roundMs + 21 * 40L + 350)
        }
        handler.postDelayed({ finish() }, 3 * roundMs + 200)
    }

    private fun finish() {
        if (done) return
        done = true
        handler.removeCallbacksAndMessages(null)
        gm?.let { m ->
            runCatching { m.turnOff() }
            runCatching { m.closeSession() }
            runCatching { m.unInit() }
        }
        gm = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        finish()
        super.onDestroy()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Glyph lights", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shows for a moment while the lights flash"
            setShowBadge(false)
        })
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_cat).setContentTitle("💡 Glyph lights").setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, n)
    }

    companion object {
        const val EXTRA_PATTERN = "pattern"
        private const val TAG = "WaterCat/Glyph"
        private const val CHANNEL = "glyph"
        private const val ID = 7301
    }
}

/** Settings → 💡 Glyph lights (only on Nothing phones). */
@Composable
internal fun GlyphCard(s: State, now: Long) {
    val ctx = LocalContext.current
    val store = Store.get(ctx)
    if (!GlyphLights.supported()) return
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    SectionCard("💡 Glyph lights") {
        Text("On silent? The lights on the back flash when it's time to drink: they fill up like a glass of water.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(GlyphLights.statusLine(s, minute, now, GlyphLights.systemDnd(ctx), { timeText(ctx, it) }, { formatHHMM(ctx, it) }), fontWeight = FontWeight.SemiBold)
        ToggleRow("Flash for water reminders", null, s.glyphEnabled) { v -> store.update { it.copy(glyphEnabled = v) } }
        ToggleRow("Flash for alarms", null, s.glyphAlarms) { v -> store.update { it.copy(glyphAlarms = v) } }
        HorizontalDivider()
        Text("🌙 Do not disturb (lights only)", fontWeight = FontWeight.Bold)
        ToggleRow("Lights off at set times", "Sound and notifications stay as they are; only the lights stop.", s.glyphDnd) { v -> store.update { it.copy(glyphDnd = v) } }
        if (s.glyphDnd) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("From", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            OutlinedButton({ pickTime(ctx, s.glyphDndStart) { v -> store.update { it.copy(glyphDndStart = v) } } }) { Text(formatHHMM(ctx, s.glyphDndStart)) }
            Text("  to  ")
            OutlinedButton({ pickTime(ctx, s.glyphDndEnd) { v -> store.update { it.copy(glyphDndEnd = v) } } }) { Text(formatHHMM(ctx, s.glyphDndEnd)) }
        }
        ToggleRow("Follow the phone's Do Not Disturb", "When the phone is on Do Not Disturb, the lights stay off too.", s.glyphFollowSystemDnd) { v -> store.update { it.copy(glyphFollowSystemDnd = v) } }
        if (s.glyphPausedUntil > now) {
            OutlinedButton({ GlyphLights.pause(ctx, 0) }) { Text("Resume lights") }
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ GlyphLights.pause(ctx, now + 3_600_000L) }) { Text("Pause 1 h") }
            OutlinedButton({
                val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, toMinutes(s.quietEnd) / 60); set(Calendar.MINUTE, toMinutes(s.quietEnd) % 60); set(Calendar.SECOND, 0) }
                GlyphLights.pause(ctx, c.timeInMillis)
            }) { Text("Until tomorrow") }
        }
        HorizontalDivider()
        OutlinedButton({
            GlyphLights.flash(ctx, "reminder", test = true)
            Toast.makeText(ctx, "Watch the back of the phone 💡", Toast.LENGTH_SHORT).show()
        }) { Text("Test lights") }
        Text("Lights stay dark? Check Settings → Glyph Interface is on. You can also let Nothing light up for WaterCat itself: Settings → Glyph Interface → Notifications → add WaterCat as Essential (that light stays on until you look).",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
