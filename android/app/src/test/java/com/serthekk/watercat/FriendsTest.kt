package com.serthekk.watercat

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FriendsTest {
    private val sprites = FriendSprite.parse(JSONObject(File("src/main/assets/friends.json").readText()))

    @Test fun everyFriendHasCleanPixelArt() {
        val raw = JSONObject(File("src/main/assets/friends.json").readText())
        for (f in Friends.ALL) {
            val sp = sprites[f.id]
            assertNotNull("sprite for ${f.id}", sp)
            sp!!
            assertTrue("${f.id}: rows of one width", sp.rows.all { it.length == sp.w })
            val colors = raw.getJSONObject(f.id).getJSONObject("colors").keys().asSequence().map { it[0] }.toSet()
            assertTrue("${f.id}: every letter has a colour", sp.rows.all { r -> r.all { it == '.' || it in colors } })
            assertTrue("${f.id}: has eyes", sp.rows.any { 'E' in it })
            assertNotEquals("${f.id}: blinks", sp.rows, sp.blink)
            assertTrue("${f.id}: a blink has no eyes", sp.blink.none { 'E' in it })
            assertTrue(sp.scale in 0.3f..1f)
            assertTrue(f.lines.isNotEmpty() && f.about.isNotBlank() && f.howTo.isNotBlank())
        }
        assertEquals(Friends.ALL.map { it.id }.toSet(), sprites.keys)
    }

    @Test fun meetingFriends() {
        val none = Friends.Facts()
        assertTrue(Friends.earned(none).isEmpty())
        assertEquals(setOf("cockatiel"), Friends.earned(Friends.Facts(bestStreak = 7)))
        assertTrue(Friends.earned(Friends.Facts(adventures = 30)).isEmpty()) // the fat birb needs the feeder too
        assertTrue(Friends.earned(Friends.Facts(feeder = true, adventures = 9)).isEmpty())
        assertEquals(setOf("fatbirb"), Friends.earned(Friends.Facts(feeder = true, adventures = 10)))
        // the adventure friends are never "earned" by numbers alone: they come with their story
        assertFalse("capybara" in Friends.earned(Friends.Facts(visits = mapOf("pond" to 9))))
        assertEquals("Trips to the pond: 1 / 3", Friends.needs("capybara", Friends.Facts(visits = mapOf("pond" to 1))).single().text)
        assertTrue(Friends.needs("fatbirb", Friends.Facts(feeder = true)).first().done)
    }

    @Test fun theMeetingTripComesOnTheRightVisit() {
        assertEquals(null, Adventures.pickStory(5, emptyList(), "pond", visits = 0).friend)
        assertEquals(null, Adventures.pickStory(5, emptyList(), "pond", visits = 1).friend)
        assertEquals("capybara", Adventures.pickStory(5, emptyList(), "pond", visits = 2).friend)
        assertEquals("capybara", Adventures.pickStory(5, emptyList(), "pond", visits = 7).friend) // missed it somehow: still comes
        assertEquals(null, Adventures.pickStory(5, emptyList(), "pond", visits = 2, friends = setOf("capybara")).friend)
        assertEquals("chinchilla", Adventures.pickStory(5, emptyList(), "hill", visits = 1).friend)
        assertEquals(null, Adventures.pickStory(5, emptyList(), "garden", visits = 99).friend)
        assertEquals("pond", Adventures.pickStory(5, emptyList(), "pond").area)
    }

    @Test fun placesAndStories() {
        val ids = Adventures.STORIES.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue((0..13).all { it in ids }) // stored ids from before places existed
        for (p in Adventures.PLACES) {
            assertTrue("${p.id} has stories", Adventures.STORIES.count { it.area == p.id && it.friend == null } >= 6)
            assertTrue((0L..300L).all { Adventures.treatsFor(it, p.id) in p.treats })
            val s = Adventures.pickStory(11, emptyList(), p.id)
            assertEquals(p.id, s.area)
        }
        assertTrue(Adventures.STORIES.all { s -> Adventures.PLACES.any { it.id == s.area } })
        assertTrue(Adventures.STORIES.mapNotNull { it.friend }.all { Friends.byId(it) != null })
        assertTrue(Adventures.STORIES.none { "{" in Adventures.tell(it, "X", "female") || "{" in Adventures.tell(it, "X", "unspecified") })
        assertEquals("pond", Adventures.areaOf(900))
        assertEquals("garden", Adventures.areaOf(4))
        assertEquals(Adventures.TRIP_MS, Adventures.place("garden").tripMs)
        assertTrue(Adventures.PLACES.zipWithNext().all { (a, b) -> a.minStage <= b.minStage })
        assertTrue(Adventures.STORIES.all { it.souvenir.id in Adventures.souvenirs })
    }

    @Test fun friendsSyncWithTheComputer() {
        val mine = State(friendsJson = """{"met":["capybara"],"companion":"capybara"}""", stamps = mapOf("friends" to 500L))
        val sent = SyncProtocol.request(mine, 1000, "Phone").getJSONObject("settings").getJSONObject("friends")
        assertEquals(500L, sent.getLong("t"))
        assertEquals("capybara", sent.getJSONObject("v").getJSONArray("met").getString(0))
        assertTrue(SyncProtocol.request(State(), 1000, "Phone").getJSONObject("settings").getJSONObject("friends").isNull("v"))
        val answer = JSONObject().put("settings", JSONObject().put("friends", JSONObject()
            .put("v", JSONObject().put("met", org.json.JSONArray(listOf("capybara", "chinchilla"))).put("companion", "chinchilla")).put("t", 900L)))
        val merged = SyncProtocol.apply(mine, mine, answer, 1000)
        assertEquals("chinchilla", JSONObject(merged.friendsJson).getString("companion"))
        assertEquals(900L, merged.stamps["friends"])
        val junk = JSONObject().put("settings", JSONObject().put("friends", JSONObject().put("v", JSONObject().put("x", 1)).put("t", 950L)))
        assertEquals(mine.friendsJson, SyncProtocol.apply(mine, mine, junk, 1000).friendsJson) // not a friends list: ignored
        assertTrue("friends" in SYNC_FIELDS)
    }
}