package com.serthekk.watercat

import kotlin.math.abs

/*
 * Adventures, as plain functions (AdventuresTest). Once today's energy bar is full she can
 * go out exploring, once a day. Where to is her choice: a quick stroll around the block, the
 * garden, or (as she grows) the pond and the rocky hill: longer trips, more 🐟. The trip is
 * stored (start + return time + story), so the countdown keeps going with the app closed.
 * When she is back she brings a little story, some 🐟 treats and a souvenir for her bag;
 * welcoming her home claims them. Some trips end with a new friend (Friends.kt).
 *
 * Story ids are stored in the database: never change or reuse one. Garden 0..99,
 * block 100.., pond 200.., hill 300.., friend meetings 900...
 */
object Adventures {
    const val TRIP_MS = 3 * 60 * 60 * 1000L // three hours out in the garden (the first place)

    /** Somewhere to explore. [minStage] = how grown she must be (Growth.STAGES). */
    data class Place(val id: String, val label: String, val icon: String, val hours: Int, val treats: IntRange, val minStage: Int, val blurb: String) {
        val tripMs get() = hours * 60 * 60 * 1000L
    }

    val PLACES = listOf(
        Place("block", "Around the block", "🏘️", 1, 4..7, 0, "A quick stroll past the neighbours"),
        Place("garden", "The garden", "🌼", 3, 8..15, 0, "Flowers, fences and butterflies"),
        Place("pond", "The pond", "🦆", 4, 11..18, 1, "Ducks, reeds and someone very calm"),
        Place("hill", "The rocky hill", "⛰️", 6, 15..24, 2, "A long climb with a view"),
    )

    fun place(id: String): Place = PLACES.firstOrNull { it.id == id } ?: PLACES[1]

    /** Something she found (goes in the bag as "souvenir:<id>"). */
    data class Souvenir(val id: String, val label: String, val icon: String)

    /** [place] = the spot she tells about, [area] = the Place she went to, [friend] = who she meets (Friends.kt). */
    data class Story(val id: Int, val place: String, val text: String, val souvenir: Souvenir, val area: String = "garden", val friend: String? = null)

    private val S = listOf(
        Souvenir("pebble", "Shiny pebble", "🪨"), Souvenir("feather", "Bird feather", "🪶"),
        Souvenir("clover", "Four-leaf clover", "🍀"), Souvenir("button", "Lost button", "🔘"),
        Souvenir("acorn", "Acorn", "🌰"), Souvenir("shell", "Snail shell", "🐚"),
        Souvenir("pinecone", "Pinecone", "🌲"), Souvenir("daisy", "Daisy", "🌼"),
        Souvenir("key", "Mystery key", "🗝️"), Souvenir("marble", "Blue marble", "🔵"),
        Souvenir("leaf", "Golden leaf", "🍂"), Souvenir("string", "Bit of string", "🧵"),
        // around the block
        Souvenir("penny", "Lucky penny", "🪙"), Souvenir("ticket", "Bus ticket", "🎟️"),
        Souvenir("crumb", "Croissant crumb", "🥐"), Souvenir("chalk", "Bit of chalk", "🖍️"),
        Souvenir("postcard", "Postcard", "📮"), Souvenir("sticker", "Gold star sticker", "⭐"),
        Souvenir("petal", "Rose petal", "🌹"),
        // the pond
        Souvenir("lotus", "Lotus flower", "🪷"), Souvenir("cattail", "Cattail", "🌾"),
        Souvenir("boat", "Paper boat", "⛵"), Souvenir("bubble", "A bubble (popped)", "🫧"),
        Souvenir("willow", "Willow leaf", "🍃"), Souvenir("jar", "Jar of pond water", "🫙"),
        // the rocky hill
        Souvenir("crystal", "Tiny crystal", "💎"), Souvenir("fog", "Wisp of cloud", "🌫️"),
        Souvenir("goatbell", "Goat bell", "🔔"), Souvenir("fossil", "Fossil", "🦴"),
        Souvenir("edelweiss", "Mountain flower", "🌸"), Souvenir("map", "Old map", "🗺️"),
        Souvenir("star", "Fallen star", "🌟"),
        // friends
        Souvenir("orange", "Little orange", "🍊"), Souvenir("fluff", "Chinchilla fluff", "☁️"),
    ).associateBy { it.id }

    private fun s(id: String) = S.getValue(id)

    /** Her stories ({name} = her name, {they}/{them}/{their}/{They} = her pronouns; verbs after {they} stay in the past tense). */
    val STORIES: List<Story> = listOf(
        Story(0, "the old fence", "{name} followed a butterfly all the way to the old fence and found something sparkly in the grass.", s("pebble")),
        Story(1, "the bird bath", "{name} sat very still by the bird bath for an hour. No birds were caught, but a feather was.", s("feather")),
        Story(2, "the clover patch", "{name} rolled around in the clover patch and came back with a lucky souvenir stuck to {their} fur.", s("clover")),
        Story(3, "under the porch", "{name} explored under the porch, sneezed twice, and brought back a button nobody missed.", s("button")),
        Story(4, "the big oak", "A squirrel dropped something on {name}'s head under the big oak. {They} kept it, obviously.", s("acorn")),
        Story(5, "the flower bed", "{name} made friends with a very slow snail in the flower bed. It gave {them} its old house.", s("shell")),
        Story(6, "the hedge maze", "{name} got lost in the hedge for a while (on purpose) and found a pinecone at the end.", s("pinecone")),
        Story(7, "the sunny steps", "{name} napped on the sunny steps, then picked the prettiest flower for you.", s("daisy")),
        Story(8, "the garden shed", "{name} peeked into the garden shed and came back with a tiny key. What does it open?", s("key")),
        Story(9, "the puddle", "{name} inspected a puddle from every angle and fished out a marble.", s("marble")),
        Story(10, "the leaf pile", "{name} jumped into the leaf pile seven times. The best leaf came home.", s("leaf")),
        Story(11, "the washing line", "{name} wrestled the washing line and won a bit of string. A great victory.", s("string")),
        Story(12, "the vegetable patch", "{name} guarded the vegetable patch from a very suspicious beetle. Here is {their} reward.", s("clover")),
        Story(13, "the garden wall", "{name} walked the whole garden wall like a tightrope and found something at the end.", s("pebble")),
        // around the block
        Story(100, "the corner shop", "{name} sat outside the corner shop until someone said hello. On the way home {they} found a lucky penny.", s("penny"), "block"),
        Story(101, "the bus stop", "{name} waited at the bus stop for a while, decided buses were far too loud, and brought home a ticket anyway.", s("ticket"), "block"),
        Story(102, "the bakery", "{name} followed a wonderful smell all the way to the bakery and came back with crumbs on {their} whiskers.", s("crumb"), "block"),
        Story(103, "the playground", "{name} inspected the slide (once) and found a stub of chalk under the swings.", s("chalk"), "block"),
        Story(104, "the mailbox", "{name} sat on top of the mailbox like a little guard. The postman gave {them} a postcard.", s("postcard"), "block"),
        Story(105, "the neighbour's window", "{name} stared at the neighbour's cat through the window for a very long time. Rivals now. Here is a gold star for bravery.", s("sticker"), "block"),
        Story(106, "the flower stall", "{name} sniffed every pot at the flower stall and came home smelling of roses.", s("petal"), "block"),
        // the pond
        Story(200, "the lily pads", "{name} watched the frogs hop from lily pad to lily pad and brought back a lotus flower.", s("lotus"), "pond"),
        Story(201, "the reeds", "{name} hid in the reeds and pretended to be a tiger. A very fluffy tiger.", s("cattail"), "pond"),
        Story(202, "the little jetty", "{name} sat on the jetty with {their} paws tucked in. A paper boat drifted right up to {them}.", s("boat"), "pond"),
        Story(203, "the shallow edge", "{name} tapped the water with one paw, very carefully, and caught a bubble.", s("bubble"), "pond"),
        Story(204, "the duck family", "{name} counted the ducklings: seven. Then counted again: seven. Satisfied, {they} came home with a feather.", s("feather"), "pond"),
        Story(205, "the old willow", "{name} napped under the old willow while its leaves tickled {their} ears.", s("willow"), "pond"),
        Story(206, "the stepping stones", "{name} crossed all the stepping stones without getting wet. Almost.", s("jar"), "pond"),
        // the rocky hill
        Story(300, "the rocky path", "{name} climbed the rocky path and found a tiny crystal glittering between two stones.", s("crystal"), "hill"),
        Story(301, "the top of the hill", "{name} reached the very top and looked down at the whole town. It looked small. {They} felt big. A bit of cloud came home stuck to {their} ear.", s("fog"), "hill"),
        Story(302, "the goat pasture", "{name} met a goat. The goat was not impressed. {name} was not impressed either. They parted as equals.", s("goatbell"), "hill"),
        Story(303, "the old cave", "{name} peeked into a cave, heard an echo, and politely left with a fossil.", s("fossil"), "hill"),
        Story(304, "the windy ridge", "{name} let the wind blow {their} fur all the wrong way. Worth it.", s("edelweiss"), "hill"),
        Story(305, "the shepherd's hut", "{name} found an old map in the shepherd's hut. X marks the snack.", s("map"), "hill"),
        Story(306, "the night sky", "{name} stayed out until the first star came up, and brought one home (a very small one).", s("star"), "hill"),
        // meeting a friend (Friends.kt): told on the trip that reaches the friend's visit count
        Story(900, "the warm spring", "At the far side of the pond {name} met a capybara sitting very still in a warm spring, with an orange on its head. They sat together for an hour without saying anything. Best friends now.", s("orange"), "pond", friend = "capybara"),
        Story(901, "the rocks at the top", "Between the rocks {name} found a chinchilla rolling in the dust. It was the softest thing {name} had ever seen, and it followed {them} all the way home.", s("fluff"), "hill", friend = "chinchilla"),
    )

    private val byId = STORIES.associateBy { it.id }

    /** A story by its stored id (an unknown id, from a newer app version, falls back to the first). */
    fun story(id: Int): Story = byId[id] ?: STORIES[0]

    /** The Place a stored trip went to. */
    fun areaOf(storyId: Int): String = story(storyId).area

    /**
     * A story she hasn't told recently, for a trip to [area] (seeded, so the same trip always
     * has the same story). [visits] = earlier trips to that area; when a friend lives there who
     * isn't in [friends] yet, the trip that reaches their visit count is the meeting.
     */
    fun pickStory(seed: Long, recent: List<Int>, area: String = "garden", visits: Int = 0, friends: Set<String> = emptySet()): Story {
        STORIES.firstOrNull { it.area == area && it.friend != null && it.friend !in friends && visits + 1 >= Friends.meetOnVisit(it.friend) }?.let { return it }
        val here = STORIES.filter { it.area == area && it.friend == null }.ifEmpty { STORIES.filter { it.area == "garden" } }
        val fresh = here.filter { it.id !in recent.takeLast(6) }.ifEmpty { here }
        return fresh[abs((seed xor (seed ushr 17)) % fresh.size).toInt()]
    }

    /** Every souvenir by id (what "souvenir:<id>" in the bag is). */
    val souvenirs: Map<String, Souvenir> get() = S

    fun treatsFor(seed: Long, area: String = "garden"): Int {
        val r = place(area).treats
        return r.first + abs((seed * 31 + 7) % (r.last - r.first + 1)).toInt()
    }

    fun tell(story: Story, name: String, gender: String): String {
        val (they, them, their) = PetStats.pronounWords(gender)
        return story.text.replace("{name}", name).replace("{They}", they.replaceFirstChar { it.uppercase() }).replace("{they}", they)
            .replace("{them}", them).replace("{their}", their)
    }

    /** Where today's adventure stands. */
    sealed class Status {
        data object NotEnoughEnergy : Status()
        data object Ready : Status() // the bar is full: she can go
        data class Away(val remainingMs: Long, val progress: Float) : Status()
        data object Back : Status() // home, waiting to be welcomed
        data object DoneToday : Status()
    }

    /** startedAt / returnsAt / claimed of today's trip (null = none yet). */
    data class Trip(val id: Long, val date: String, val startedAt: Long, val returnsAt: Long, val storyId: Int, val treats: Int, val claimed: Boolean) {
        val area get() = areaOf(storyId)
    }

    fun status(sipsToday: Int, today: String, trip: Trip?, now: Long): Status = when {
        trip != null && !trip.claimed && now < trip.returnsAt ->
            Status.Away(trip.returnsAt - now, ((now - trip.startedAt).toFloat() / (trip.returnsAt - trip.startedAt)).coerceIn(0f, 1f))
        trip != null && !trip.claimed -> Status.Back // also a trip from yesterday that was never welcomed
        trip != null && trip.date == today -> Status.DoneToday
        sipsToday >= GameRules.ADVENTURE_SIPS -> Status.Ready
        else -> Status.NotEnoughEnergy
    }

    /** "2:41:09" (hours not padded, like a countdown). */
    fun countdown(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        return "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
    }

    fun reward(trip: Trip) = Reward("adventure:${trip.id}", trip.date, 0, trip.treats, "Adventure")
}
