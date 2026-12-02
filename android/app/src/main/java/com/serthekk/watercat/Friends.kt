package com.serthekk.watercat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.min

/*
 * Friends: little animals that can come and live in her garden (one at a time, next to her).
 * Each one is met in its own way (FriendsTest):
 *   capybara   - the 3rd trip to the pond (Adventures story 900)
 *   chinchilla - the 2nd trip to the rocky hill (story 901)
 *   cockatiel  - a 7-day care streak
 *   fat birb   - the bird feeder in the garden + 10 adventures
 * Once met they stay (inventory "friend:<id>"), even if a streak ends later.
 * Pixel art in assets/friends.json; drawn with whole-pixel cells like the cat.
 */
object Friends {
    data class Friend(val id: String, val name: String, val about: String, val howTo: String, val lines: List<String>, val sound: String)

    val ALL = listOf(
        Friend("capybara", "Capybara", "Unbothered. Moisturized. Friends with absolutely everyone.",
            "Lives by the pond. Go to the pond 3 times (the pond opens when she's a young cat).",
            listOf("*sits in perfect peace*", "Capybara is vibing.", "🍊 (there is an orange on its head)", "Everyone is friends with the capybara.", "*slow blink*"), "purr"),
        Friend("chinchilla", "Chinchilla", "The softest thing in the world. Loves dust baths and tiny jumps.",
            "Hides on the rocky hill. Go there twice (the hill opens when she's a grown cat).",
            listOf("*does a tiny popcorn jump*", "So soft. So round. ☁️", "*rolls in the dust*", "Chinchilla would like a raisin.", "*wiggles whiskers*"), "squeak"),
        Friend("cockatiel", "Cockatiel", "Whistles the same tune all day. Crest goes up when happy.",
            "Moves in after a 7-day care streak.",
            listOf("🎵 *whistles a little tune*", "Pretty bird! Drink water!", "*crest goes up* !", "Peep! Hydrate! Peep!", "*head bob* *head bob*"), "chirp"),
        Friend("fatbirb", "Fat birb", "birb. Extremely round. Too round to fly, happy anyway.",
            "Put the bird feeder in the garden, then go on 10 adventures.",
            listOf("birb.", "*becomes slightly rounder*", "Too round to fly. Happy anyway.", "chirp (fat)", "*sits*"), "chirp"),
    )

    fun byId(id: String): Friend? = ALL.firstOrNull { it.id == id }

    /** Friends met on an adventure, and on which visit to their place. */
    private val MEET_ON = mapOf("capybara" to 3, "chinchilla" to 2)
    private val MEET_AT = mapOf("capybara" to "pond", "chinchilla" to "hill")
    fun meetOnVisit(id: String): Int = MEET_ON[id] ?: Int.MAX_VALUE

    /** What the conditions are measured on. */
    data class Facts(val visits: Map<String, Int> = emptyMap(), val adventures: Int = 0, val bestStreak: Int = 0, val feeder: Boolean = false)

    data class Need(val label: String, val have: Int, val need: Int) {
        val done get() = have >= need
        val text get() = if (need == 1) label else "$label: ${min(have, need)} / $need"
    }

    fun needs(id: String, f: Facts): List<Need> = when (id) {
        "cockatiel" -> listOf(Need("Best care streak (days)", f.bestStreak, 7))
        "fatbirb" -> listOf(Need("Bird feeder in the garden", if (f.feeder) 1 else 0, 1), Need("Adventures", f.adventures, 10))
        else -> MEET_AT[id]?.let { listOf(Need("Trips to ${Adventures.place(it).label.lowercase()}", f.visits[it] ?: 0, meetOnVisit(id))) } ?: emptyList()
    }

    /** Friends whose conditions are met by the numbers (the adventure ones join when she's welcomed home). */
    fun earned(f: Facts): Set<String> = setOf("cockatiel", "fatbirb").filter { id -> needs(id, f).all { it.done } }.toSet()

    fun facts(journal: List<Adventures.Trip>, bestStreak: Int, decor: Set<String>) = Facts(
        visits = journal.groupingBy { it.area }.eachCount(), adventures = journal.size, bestStreak = bestStreak, feeder = "feeder" in decor,
    )
}

/** One friend's pixel art (assets/friends.json). */
class FriendSprite(val rows: List<String>, val colors: Map<Char, Int>, private val lid: Char, val scale: Float) {
    val w get() = rows[0].length
    val h get() = rows.size

    /** Eyes closed: the top eye row becomes [lid], lower eye rows the outline. */
    val blink: List<String> by lazy {
        var top = -1
        rows.mapIndexed { y, r ->
            if ('E' !in r) r else {
                if (top < 0) top = y
                val to = if (y == top) lid else 'K'
                r.map { if (it == 'E' || it == 'W') to else it }.joinToString("")
            }
        }
    }

    companion object {
        @Volatile private var loaded: Map<String, FriendSprite>? = null

        fun parse(json: JSONObject): Map<String, FriendSprite> = json.keys().asSequence().filter { !it.startsWith("_") }.associateWith { id ->
            val o = json.getJSONObject(id)
            val c = o.getJSONObject("colors")
            val rows = o.getJSONArray("rows").let { a -> (0 until a.length()).map { a.getString(it) } }
            FriendSprite(rows, c.keys().asSequence().associate { it[0] to hexColor(c.getString(it)) }, o.getString("lid")[0], o.getDouble("scale").toFloat())
        }

        fun all(ctx: android.content.Context): Map<String, FriendSprite> = loaded ?: synchronized(this) {
            loaded ?: parse(JSONObject(ctx.assets.open("friends.json").bufferedReader().use { it.readText() })).also { loaded = it }
        }
    }
}

internal fun DrawScope.drawFriend(sp: FriendSprite, rows: List<String>, x0: Float, y0: Float, cell: Float, tint: Color? = null) {
    rows.forEachIndexed { y, r ->
        r.forEachIndexed { x, ch -> sp.colors[ch]?.let { drawRect(tint ?: Color(it), Offset(x0 + x * cell, y0 + y * cell), Size(cell, cell)) } }
    }
}

/** A friend as a still picture (Friends list). [locked] = a dark silhouette. */
@Composable
internal fun FriendThumb(id: String, modifier: Modifier = Modifier, locked: Boolean = false) {
    val sp = FriendSprite.all(LocalContext.current)[id] ?: return
    Canvas(modifier) {
        val cell = floor(min(size.width / sp.w, size.height / sp.h)).coerceAtLeast(1f)
        drawFriend(sp, sp.rows, floor((size.width - sp.w * cell) / 2), floor((size.height - sp.h * cell) / 2), cell, if (locked) Color(0x553B2F2F) else null)
    }
}

/** Where the hot spring sits in the scene (fractions of its size); the capybara bathes in it. */
internal object HotSpring {
    const val X = 0.62f
    const val W = 0.36f
    const val Y = 0.845f
    const val H = 0.12f
    val WATER = Color(0xFF8FD3D8)
    val STONE = Color(0xFF9C9488)
}

/**
 * Her friend in the scene (fills the scene; draw it between the background and her). Blinks,
 * hops when tapped ([onTap] gets the friend), sleeps at night. A capybara with the hot spring
 * placed sits in it.
 */
@Composable
internal fun FriendLayer(id: String, modifier: Modifier, sleeping: Boolean, hotSpring: Boolean, onTap: (Friends.Friend) -> Unit) {
    val sp = FriendSprite.all(LocalContext.current)[id] ?: return
    val friend = Friends.byId(id) ?: return
    val tap by rememberUpdatedState(onTap)
    var blink by remember { mutableStateOf(false) }
    var hopAt by remember { mutableLongStateOf(0L) }
    var clock by remember { mutableLongStateOf(0L) }
    LaunchedEffect(sleeping) {
        if (sleeping) { blink = true; return@LaunchedEffect }
        while (true) { blink = false; delay(2500L + (Math.random() * 3500).toLong()); blink = true; delay(170) }
    }
    LaunchedEffect(hopAt) {
        if (hopAt == 0L) return@LaunchedEffect
        while (System.currentTimeMillis() - hopAt < 400) { withFrameMillis { }; clock = System.currentTimeMillis() }
        clock = System.currentTimeMillis()
    }
    val bathing = hotSpring && id == "capybara"
    val box = remember { arrayOf(Rect.Zero) } // where she was last drawn (for taps; not state: no redraw)
    Canvas(modifier.pointerInput(id) {
        detectTapGestures { p -> if (box[0].contains(p)) { hopAt = System.currentTimeMillis(); tap(friend) } }
    }) {
        val w = size.width
        val h = size.height
        // the cat is 30 cells across 66 % of the scene; friends are drawn a bit smaller
        val cell = floor(w * 0.66f / 30f * sp.scale).coerceAtLeast(1f)
        val t = clock - hopAt
        val hop = if (hopAt == 0L || t < 0 || t >= 320) 0 else when ((t / 80).toInt()) { 0 -> 1; 1 -> 2; 2 -> 1; else -> 0 }
        val x0 = floor(if (bathing) w * (HotSpring.X + HotSpring.W / 2) - sp.w * cell / 2 else w * 0.04f)
        val bottom = if (bathing) h * (HotSpring.Y + HotSpring.H * 0.62f) else h * 0.95f
        val y0 = floor(bottom - sp.h * cell) - hop * cell
        box[0] = Rect(x0, y0, x0 + sp.w * cell, y0 + sp.h * cell)
        drawFriend(sp, if (blink) sp.blink else sp.rows, x0, y0, cell)
        if (bathing) { // the water in front of her lower half
            val top = y0 + hop * cell + sp.h * cell * 0.55f
            drawOval(HotSpring.WATER, Offset(x0 - 2 * cell, top), Size(sp.w * cell + 4 * cell, h * (HotSpring.Y + HotSpring.H) - top))
            drawOval(HotSpring.STONE, Offset(w * HotSpring.X, h * (HotSpring.Y + HotSpring.H * 0.55f)), Size(w * HotSpring.W, h * HotSpring.H * 0.45f))
        }
    }
}
