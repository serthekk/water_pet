package com.serthekk.watercat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class GlyphLightsTest {
    private val now = 1_000_000_000L
    private fun ok(s: State, minute: Int = 12 * 60, dnd: Boolean = false, alarm: Boolean = false) = GlyphLights.allowed(s, minute, now, dnd, alarm)

    @Test fun lightsFollowTheirOwnDoNotDisturb() {
        val s = State()
        assertTrue(ok(s)) // on by default
        assertFalse(ok(s.copy(glyphEnabled = false)))
        assertTrue(ok(s.copy(glyphEnabled = false), alarm = true)) // alarms have their own switch
        assertFalse(ok(s.copy(glyphAlarms = false), alarm = true))
        // paused
        assertFalse(ok(s.copy(glyphPausedUntil = now + 1)))
        assertTrue(ok(s.copy(glyphPausedUntil = now)))
        // the time window (wraps past midnight), only when switched on
        val night = s.copy(glyphDnd = true, glyphDndStart = "22:00", glyphDndEnd = "08:00")
        assertFalse(ok(night, minute = 23 * 60))
        assertFalse(ok(night, minute = 7 * 60 + 59))
        assertTrue(ok(night, minute = 8 * 60))
        assertTrue(ok(s.copy(glyphDndStart = "00:00", glyphDndEnd = "23:59"), minute = 12 * 60)) // window set but off
        // the phone's own Do Not Disturb
        assertFalse(ok(s, dnd = true))
        assertTrue(ok(s.copy(glyphFollowSystemDnd = false), dnd = true))
    }

    @Test fun settingsSurviveSaving() {
        val s = State(glyphEnabled = false, glyphAlarms = false, glyphDnd = true, glyphDndStart = "21:30", glyphDndEnd = "07:15", glyphPausedUntil = 42, glyphFollowSystemDnd = false)
        assertEquals(s, State.fromJson(JSONObject(s.toJson().toString())))
        assertEquals(State(), State.fromJson(JSONObject())) // old saves: the defaults
    }

    @Test fun statusLine() {
        val t: (Long) -> String = { "T" }
        val h: (String) -> String = { it }
        assertEquals("💡 Lights are on for reminders and alarms.", GlyphLights.statusLine(State(), 600, now, false, t, h))
        assertEquals("⏸ Lights paused until T.", GlyphLights.statusLine(State(glyphPausedUntil = now + 5), 600, now, false, t, h))
        assertEquals("🌙 Lights' do not disturb until 08:00.", GlyphLights.statusLine(State(glyphDnd = true), 23 * 60, now, false, t, h))
        assertEquals("Lights are off.", GlyphLights.statusLine(State(glyphEnabled = false, glyphAlarms = false), 600, now, false, t, h))
    }
}
