package com.serthekk.watercat

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.widget.RemoteViews
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Home-screen widgets (plain RemoteViews, no extra library):
 *   SmallWidget (2x2) - her picture, today's cups, "💧 I drank!"
 *   WideWidget  (4x2) - her picture with her friend, cups + progress, care streak, adventure, "💧 I drank!"
 * The button logs a cup like the notification's button does. Widgets redraw when the cups,
 * the cat, the ledger, the trip or the friend change (Widgets.watch, from WaterCatApp), when
 * she's back from a trip (AlarmReceiver) and every 30 minutes (a new day).
 */
open class PetWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        Widgets.scope.launch { try { Widgets.render(ctx) } finally { pending.finish() } }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Widgets.ACTION_DRINK) {
            val party = Actions.addCup(ctx)
            val s = Store.get(ctx).now
            val today = dayKey(System.currentTimeMillis())
            Toast.makeText(ctx, if (party) "Goal reached! 🎉" else "💧 ${s.total(today)} / ${s.goalCups}", Toast.LENGTH_SHORT).show()
            Widgets.updateAll(ctx)
            return
        }
        super.onReceive(ctx, intent)
    }
}

class SmallWidget : PetWidget()
class WideWidget : PetWidget()

object Widgets {
    const val ACTION_DRINK = "com.serthekk.watercat.WIDGET_DRINK"
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun ids(ctx: Context, cls: Class<*>): IntArray =
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, cls))

    private fun any(ctx: Context) = ids(ctx, SmallWidget::class.java).isNotEmpty() || ids(ctx, WideWidget::class.java).isNotEmpty()

    /** Redraws every widget (soon, off the main thread). */
    fun updateAll(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { runCatching { render(app) } }
    }

    /** Keeps the widgets in step with the app's data while the process runs. */
    fun watch(ctx: Context) {
        val app = ctx.applicationContext
        val db = GameDb.get(app)
        scope.launch {
            combine(Store.get(app).state, db.adventures().observeLatest(), db.ledger().observeAll(), db.meta().observe("companion"), db.inventory().observe()) { a, b, c, d, e -> listOf(a, b, c.size, c.lastOrNull()?.key, d, e.size) }
                .collectLatest { delay(400); if (any(app)) runCatching { render(app) } }
        }
    }

    /** What the widgets show (one read of the store + database). */
    private data class Info(
        val name: String, val cups: Int, val goal: Int, val word: String,
        val streak: GameRules.Streak, val adventure: String, val away: Boolean, val friend: String?,
    )

    private suspend fun info(ctx: Context): Info {
        val s = Store.get(ctx).now
        val db = GameDb.get(ctx)
        val now = System.currentTimeMillis()
        val today = dayKey(now)
        val sips = db.ledger().sipsOn(today)
        val trip = db.adventures().latest()?.trip()?.takeIf { it.date == today || !it.claimed }
        val adv = Adventures.status(sips, today, trip, now)
        val best = db.meta().get("bestCareStreak")?.toIntOrNull() ?: 0
        val streak = GameRules.careStreak(db.ledger().activeDays().toSet(), today, best)
        val met = db.inventory().all().map { it.itemId }.filter { it.startsWith("friend:") }.map { it.removePrefix("friend:") }.toSet()
        val friend = db.meta().get("companion")?.takeIf { it in met }
        val me = s.cat(SpriteData.get(ctx))
        val line = when (adv) {
            Adventures.Status.NotEnoughEnergy -> "💧 ${sips.coerceAtMost(GameRules.ADVENTURE_SIPS)} / ${GameRules.ADVENTURE_SIPS} sips to go exploring"
            Adventures.Status.Ready -> "🧺 Ready to go exploring!"
            is Adventures.Status.Away -> "🐾 Exploring · back at ${timeText(ctx, trip?.returnsAt ?: now)}"
            Adventures.Status.Back -> "🎒 Back home! Open to welcome ${me.name}"
            Adventures.Status.DoneToday -> "🌙 Today's adventure is done"
        }
        return Info(me.name, s.total(today), s.goalCups, s.drinkWord, streak, line, adv is Adventures.Status.Away, friend)
    }

    /** Draws every placed widget. */
    suspend fun render(ctx: Context) {
        val manager = AppWidgetManager.getInstance(ctx)
        val small = ids(ctx, SmallWidget::class.java)
        val wide = ids(ctx, WideWidget::class.java)
        if (small.isEmpty() && wide.isEmpty()) return
        val i = info(ctx)
        val s = Store.get(ctx).now
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun drink(cls: Class<*>) = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, cls).setAction(ACTION_DRINK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val cupsLine = "${i.cups} / ${i.goal} ${i.word}" + if (i.cups >= i.goal) " 🎉" else ""
        if (small.isNotEmpty()) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_small)
            petBitmap(ctx, s, null, i.away)?.let { v.setImageViewBitmap(R.id.widget_pet, it) }
            v.setTextViewText(R.id.widget_cups, "💧 ${i.cups} / ${i.goal}")
            v.setOnClickPendingIntent(R.id.widget_root, open)
            v.setOnClickPendingIntent(R.id.widget_pet, open)
            v.setOnClickPendingIntent(R.id.widget_drink, drink(SmallWidget::class.java))
            manager.updateAppWidget(small, v)
        }
        if (wide.isNotEmpty()) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_wide)
            petBitmap(ctx, s, i.friend, i.away)?.let { v.setImageViewBitmap(R.id.widget_pet, it) }
            v.setTextViewText(R.id.widget_name, i.name)
            v.setTextViewText(R.id.widget_cups, "💧 $cupsLine")
            v.setProgressBar(R.id.widget_progress, 100, if (i.goal > 0) (i.cups * 100 / i.goal).coerceIn(0, 100) else 0, false)
            v.setTextViewText(R.id.widget_streak, when {
                i.streak.current == 0 -> "☀️ One little thing starts a streak"
                i.streak.doneToday -> "☀️ ${i.streak.current} day streak"
                else -> "☀️ ${i.streak.current} day streak · keep it going today"
            })
            v.setTextViewText(R.id.widget_adventure, i.adventure)
            v.setOnClickPendingIntent(R.id.widget_root, open)
            v.setOnClickPendingIntent(R.id.widget_pet, open)
            v.setOnClickPendingIntent(R.id.widget_drink, drink(WideWidget::class.java))
            manager.updateAppWidget(wide, v)
        }
    }

    /** Her picture (whole-pixel cells, no smoothing), her friend beside her, faded while she's out exploring. */
    fun petBitmap(ctx: Context, s: State, friend: String?, away: Boolean): Bitmap? {
        val sprites = SpriteData.get(ctx)
        val me = s.cat(sprites)
        val cal = Calendar.getInstance()
        val scene = sprites.renderScene(SceneOptions(look = me.look(), accessories = me.worn(),
            seasonal = sprites.seasonalFor(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))))
        var minX = Int.MAX_VALUE; var minY = Int.MAX_VALUE; var maxX = -1; var maxY = -1
        for (g in listOf(scene.under, scene.over)) for (y in g.indices) for (x in g[y].indices) if (g[y][x] != null) {
            minX = minOf(minX, x); maxX = max(maxX, x); minY = minOf(minY, y); maxY = max(maxY, y)
        }
        if (maxX < 0) return null
        val cell = 8
        val fs = friend?.let { FriendSprite.all(ctx)[it] }
        val fc = fs?.let { max(2, (cell * it.scale).roundToInt()) } ?: 0
        val catW = (maxX - minX + 1) * cell
        val catH = (maxY - minY + 1) * cell
        val fW = fs?.let { it.w * fc } ?: 0
        val fH = fs?.let { it.h * fc } ?: 0
        val gap = if (fs != null) cell else 0
        val bmp = Bitmap.createBitmap(fW + gap + catW, max(catH, fH), Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false }
        if (fs != null) {
            val oy = bmp.height - fH
            fs.rows.forEachIndexed { y, r -> r.forEachIndexed { x, ch -> fs.colors[ch]?.let { p.color = it; c.drawRect((x * fc).toFloat(), (oy + y * fc).toFloat(), ((x + 1) * fc).toFloat(), (oy + (y + 1) * fc).toFloat(), p) } } }
        }
        val ox = fW + gap - minX * cell
        val oy = bmp.height - catH - minY * cell
        for (g in listOf(scene.under, scene.over)) for (y in g.indices) for (x in g[y].indices) g[y][x]?.let {
            p.color = it
            if (away) p.alpha = 70
            c.drawRect((ox + x * cell).toFloat(), (oy + y * cell).toFloat(), (ox + (x + 1) * cell).toFloat(), (oy + (y + 1) * cell).toFloat(), p)
        }
        return bmp
    }
}
