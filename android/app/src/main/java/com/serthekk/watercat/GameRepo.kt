package com.serthekk.watercat

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * The game, on top of GameDb: goals, rewards, the wallet and the care streak. Applies
 * GameRules; every change goes through one lock, so a tap and a sync never race.
 * App-wide (created in WaterCatApp); keeps the water rewards in step with the cups.
 */
class GameRepo private constructor(private val ctx: Context) {
    private val db = GameDb.get(ctx)
    private val store = Store.get(ctx)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    init {
        scope.launch {
            ensureStarterPlan()
            lock.withLock { checkFriends() } // e.g. a 7-day streak from before friends existed
            // cups logged here, undone, or synced from the computer -> glass rewards + water goal
            store.state.map { s -> recentDays().map { d -> Triple(d, s.total(d), s.goalOn(d, today())) } }
                .distinctUntilChanged()
                .collect { days -> for ((d, cups, goal) in days) syncWater(d, cups, goal) }
        }
        // friends from the computer (synced as "friends"): merged with the ones she met here
        scope.launch {
            store.state.map { it.friendsJson }.distinctUntilChanged().collect { json -> if (json.isNotEmpty()) lock.withLock { pullFriends(json) } }
        }
    }

    private fun today() = dayKey(System.currentTimeMillis())
    private fun recentDays() = (0..2).map { dayKey(addDays(System.currentTimeMillis(), -it)) } // late syncs of the last days

    // --- flows for the screens ------------------------------------------------------
    val goals: Flow<List<GoalEntity>> = db.goals().observeActive()
    fun completions(date: String): Flow<Set<Long>> = db.completions().observeFor(date).map { l -> l.map { it.goalId }.toSet() }
    val ledger: Flow<List<Reward>> = db.ledger().observeAll().map { l -> l.map { it.toReward() } }
    val inventory: Flow<List<InventoryEntity>> = db.inventory().observe()
    val adoptedOn: Flow<String?> = db.meta().observe(ADOPTED)
    /** Garden decorations placed in her scene (ids of "decor:<id>" items she owns). */
    val decor: Flow<Set<String>> = db.meta().observe(DECOR).map { v -> v?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet() }
    val latestTrip: Flow<Adventures.Trip?> = db.adventures().observeLatest().map { it?.trip() }
    val journal: Flow<List<Adventures.Trip>> = db.adventures().observeClaimed().map { l -> l.map { it.trip() } }
    /** The friend living in her garden ("" = none). */
    val companion: Flow<String> = db.meta().observe(COMPANION).map { it ?: "" }
    /** Friends whose "new friend!" hello was already shown. */
    val greeted: Flow<Set<String>> = db.meta().observe(GREETED).map { v -> v?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet() }

    fun streak(today: String): Flow<GameRules.Streak> =
        combine(db.ledger().observeActiveDays(), db.meta().observe(BEST)) { days, best ->
            GameRules.careStreak(days.toSet(), today, best?.toIntOrNull() ?: 0)
        }

    // --- goals ----------------------------------------------------------------------
    suspend fun ensureStarterPlan() = lock.withLock {
        if (db.meta().get(SEEDED) != null) return@withLock
        StarterPlan.items.forEachIndexed { i, it -> db.goals().insert(GoalEntity(title = it.title, icon = it.icon, kind = it.kind, position = i)) }
        db.meta().put(MetaEntity(SEEDED, "1"))
        if (db.meta().get(ADOPTED) == null) db.meta().put(MetaEntity(ADOPTED, today()))
    }

    /** Checks / unchecks a goal for a day. Returns the reward when it was just checked (null otherwise). Water goals follow the cups. */
    suspend fun toggle(goal: GoalEntity, date: String = today()): Reward? = lock.withLock {
        if (goal.kind == "water") return@withLock null
        val done = db.completions().forDate(date).any { it.goalId == goal.id }
        if (done) {
            db.completions().delete(goal.id, date)
            db.ledger().deleteKeys(listOf("goal:${goal.id}:$date", "allgoals:$date"))
            null
        } else {
            db.completions().insert(CompletionEntity(goal.id, date))
            val r = GameRules.goalReward(goal.id, goal.sips, goal.title, date)
            db.ledger().insert(LedgerEntity.of(r))
            afterActivity(date)
            r
        }
    }

    suspend fun addGoal(title: String, icon: String, sips: Int = GameRules.DEFAULT_GOAL_SIPS): Long = lock.withLock {
        db.goals().insert(GoalEntity(title = title.trim().take(60), icon = icon.ifBlank { "⭐" }, sips = sips.coerceIn(1, 20), position = db.goals().nextPosition()))
    }

    suspend fun editGoal(goal: GoalEntity, title: String, icon: String, sips: Int) = lock.withLock {
        db.goals().update(goal.copy(title = title.trim().take(60).ifBlank { goal.title }, icon = icon.ifBlank { goal.icon }, sips = sips.coerceIn(1, 20)))
    }

    /** Removed goals are archived: what they earned stays in the wallet. */
    suspend fun removeGoal(goal: GoalEntity) = lock.withLock { db.goals().update(goal.copy(archived = true)) }

    /** New order (ids top to bottom). */
    suspend fun reorder(ids: List<Long>) = lock.withLock {
        val byId = db.goals().active().associateBy { it.id }
        db.goals().updateAll(ids.mapIndexedNotNull { i, id -> byId[id]?.copy(position = i) })
    }

    // --- water ----------------------------------------------------------------------
    private suspend fun syncWater(date: String, cups: Int, goal: Int) = lock.withLock {
        val (add, remove) = GameRules.waterDiff(date, cups, goal, db.ledger().keysFor(date).toSet())
        if (remove.isNotEmpty()) db.ledger().deleteKeys(remove.toList())
        add.forEach { db.ledger().insert(LedgerEntity.of(it)) }
        // the "Drink water" goal is checked while the day's water goal is reached
        val reached = goal in 1..cups
        for (g in db.goals().active().filter { it.kind == "water" }) {
            if (reached) db.completions().insert(CompletionEntity(g.id, date)) else db.completions().delete(g.id, date)
        }
        if (!reached) db.ledger().deleteKeys(listOf("allgoals:$date"))
        if (add.isNotEmpty()) afterActivity(date)
    }

    /** After something was done: the "every goal" bonus, streak milestones, the best streak. */
    private suspend fun afterActivity(date: String) {
        val goals = db.goals().active()
        val done = db.completions().forDate(date).map { it.goalId }.toSet()
        if (goals.isNotEmpty() && goals.all { it.id in done }) db.ledger().insert(LedgerEntity.of(GameRules.allGoalsReward(date)))
        if (date != today()) return
        val days = db.ledger().keysFor(date) // make sure today counts before the streak is read
        if (days.isEmpty()) return
        val best = db.meta().get(BEST)?.toIntOrNull() ?: 0
        val activeDays = mutableSetOf<String>()
        for (i in 0 until 400) {
            val d = dayKey(addDays(System.currentTimeMillis(), -i))
            if (db.ledger().keysFor(d).any { !it.startsWith("shop:") && !it.startsWith("allgoals:") && !it.startsWith("streak:") }) activeDays += d else if (i > 0) break
        }
        val s = GameRules.careStreak(activeDays, date, best)
        if (s.best > best) db.meta().put(MetaEntity(BEST, s.best.toString()))
        GameRules.milestoneReward(s.current, date)?.let { db.ledger().insert(LedgerEntity.of(it)) }
        checkFriends()
    }

    // --- adventures (step 5) ---------------------------------------------------------
    /** Sends her exploring to [area] (Adventures.PLACES), if today's bar is full, she hasn't been out today and she's grown enough for it. */
    suspend fun startAdventure(area: String = "garden"): Adventures.Trip? = lock.withLock {
        val now = System.currentTimeMillis()
        val today = today()
        val sips = db.ledger().sipsOn(today)
        val latest = db.adventures().latest()?.trip()
        if (Adventures.status(sips, today, latest?.takeIf { it.date == today || !it.claimed }, now) != Adventures.Status.Ready) return@withLock null
        val place = Adventures.place(area)
        val stage = Growth.stage(PetStats.ageDays(db.meta().get(ADOPTED) ?: today, today), db.ledger().sipsTotal())
        if (stage.index < place.minStage) return@withLock null
        val seed = now xor (now ushr 7)
        val visits = db.adventures().allStories().count { Adventures.areaOf(it) == place.id }
        val story = Adventures.pickStory(seed, db.adventures().recentStories().reversed(), place.id, visits, friendsMet())
        val e = AdventureEntity(date = today, startedAt = now, returnsAt = now + place.tripMs, storyId = story.id, treats = Adventures.treatsFor(seed, place.id))
        val id = db.adventures().insert(e)
        store.update { it.copy(adventureBackAt = e.returnsAt) }
        Scheduler.scheduleAdventureBack(ctx)
        e.copy(id = id).trip()
    }

    /** Welcomes her home: her treats + the souvenir go in the wallet / bag (once). */
    suspend fun claimAdventure(trip: Adventures.Trip): Boolean = lock.withLock {
        if (System.currentTimeMillis() < trip.returnsAt) return@withLock false
        if (db.adventures().claim(trip.id, System.currentTimeMillis()) == 0) return@withLock false
        db.ledger().insert(LedgerEntity.of(Adventures.reward(trip)))
        val story = Adventures.story(trip.storyId)
        db.inventory().insert(InventoryEntity("souvenir:${story.souvenir.id}", "adventure"))
        story.friend?.let { db.inventory().insert(InventoryEntity("friend:$it", "adventure")) }
        checkFriends()
        store.update { it.copy(adventureBackAt = 0) }
        Scheduler.scheduleAdventureBack(ctx)
        Notifications.cancelAdventure(ctx)
        true
    }

    // --- shop (step 6) --------------------------------------------------------------
    suspend fun buy(itemId: String, price: Int, label: String): Boolean = lock.withLock { db.shop().buy(itemId, price, today(), "Bought $label") }

    suspend fun setDecor(id: String, placed: Boolean) = lock.withLock {
        val cur = db.meta().get(DECOR)?.split(',')?.filter { it.isNotBlank() }?.toMutableSet() ?: mutableSetOf()
        if (placed) cur += id else cur -= id
        db.meta().put(MetaEntity(DECOR, cur.sorted().joinToString(",")))
        checkFriends()
    }

    // --- friends ---------------------------------------------------------------------
    private suspend fun friendsMet(): Set<String> =
        db.inventory().all().map { it.itemId }.filter { it.startsWith("friend:") }.map { it.removePrefix("friend:") }.toSet()

    /** Friends whose conditions are now met move in (call inside the lock). */
    private suspend fun checkFriends() {
        val claimed = db.adventures().claimedStories()
        val facts = Friends.Facts(
            visits = claimed.groupingBy { Adventures.areaOf(it) }.eachCount(), adventures = claimed.size,
            bestStreak = db.meta().get(BEST)?.toIntOrNull() ?: 0,
            feeder = db.meta().get(DECOR)?.split(',')?.contains("feeder") == true,
        )
        for (id in Friends.earned(facts)) db.inventory().insert(InventoryEntity("friend:$id", "friend"))
        pushFriends()
    }

    /** The friends she met here + her companion -> the synced field (only when it changed). Inside the lock. */
    private suspend fun pushFriends() {
        val met = friendsMet().sorted()
        val companion = db.meta().get(COMPANION) ?: ""
        val cur = store.now.friendsJson
        if (cur.isEmpty() && met.isEmpty()) return
        val curO = runCatching { JSONObject(cur) }.getOrNull()
        val curMet = curO?.optJSONArray("met")?.let { a -> (0 until a.length()).map { a.optString(it) }.sorted() }
        if (curMet == met && curO.optString("companion") == companion) return
        val want = JSONObject().put("met", JSONArray(met)).put("companion", companion).toString()
        store.edit("friends") { it.copy(friendsJson = want) }
        SyncWorker.syncSoon(ctx)
    }

    /** Friends from the computer: they move in here too (never removed); her companion choice follows. Inside the lock. */
    private suspend fun pullFriends(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        val met = o.optJSONArray("met")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().filter { Friends.byId(it) != null }
        for (id in met) db.inventory().insert(InventoryEntity("friend:$id", "desktop"))
        val c = o.optString("companion")
        if ((c.isEmpty() || c in friendsMet()) && c != (db.meta().get(COMPANION) ?: "")) db.meta().put(MetaEntity(COMPANION, c))
        pushFriends() // the computer gets ours too, if we know more
    }

    /** Brings a friend into the garden ("" = nobody). Only friends she has met. */
    suspend fun setCompanion(id: String) = lock.withLock {
        if (id.isEmpty() || id in friendsMet()) db.meta().put(MetaEntity(COMPANION, id))
        pushFriends()
    }

    /** The "new friend!" hello was shown; the first friend also moves straight into the garden. */
    suspend fun greetFriend(id: String) = lock.withLock {
        val cur = db.meta().get(GREETED)?.split(',')?.filter { it.isNotBlank() }?.toMutableSet() ?: mutableSetOf()
        cur += id
        db.meta().put(MetaEntity(GREETED, cur.sorted().joinToString(",")))
        if (db.meta().get(COMPANION).isNullOrEmpty() && id in friendsMet()) db.meta().put(MetaEntity(COMPANION, id))
        pushFriends()
    }

    suspend fun adoptedOn(): String = db.meta().get(ADOPTED) ?: today()

    companion object {
        private const val SEEDED = "starterPlanSeeded"
        private const val ADOPTED = "adoptedOn"
        private const val BEST = "bestCareStreak"
        private const val DECOR = "decor"
        private const val COMPANION = "companion"
        private const val GREETED = "friendsGreeted"

        @Volatile private var instance: GameRepo? = null
        fun get(ctx: Context): GameRepo = instance ?: synchronized(this) { instance ?: GameRepo(ctx.applicationContext).also { instance = it } }
    }
}
