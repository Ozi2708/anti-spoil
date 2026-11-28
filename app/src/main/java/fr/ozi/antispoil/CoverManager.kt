package fr.ozi.antispoil

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/** Une zone à cacher trouvée à l'écran. */
data class Hit(val key: String, val rect: Rect, val label: String)

private const val TEST_KEY = "__test__"

/**
 * Gère les caches posés par-dessus les autres applis.
 * Chaque cache = une fenêtre « transparente aux touchers » (on peut scroller à travers)
 * + une petite pastille « Voir » touchable pour révéler.
 * Toujours appelé sur le thread principal.
 */
class CoverManager(
    private val service: AccessibilityService,
    private val onReveal: (String) -> Unit,
) {
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = service.resources.displayMetrics.density
    private val entries = HashMap<String, Entry>()

    private class Entry(val cover: CoverView, val pill: PillView, val rect: Rect)

    val count: Int get() = entries.size

    /** Cache de démonstration (écran Diagnostic) : prouve que l'affichage par-dessus fonctionne. */
    fun showTest() {
        val key = TEST_KEY
        if (entries.containsKey(key)) return
        val dm = service.resources.displayMetrics
        val top = dm.heightPixels * 2 / 5
        val r = Rect(dm.widthPixels / 10, top, dm.widthPixels * 9 / 10, top + (96 * density).toInt())
        addEntry(Hit(key, r, "Test d'affichage réussi"))
        android.os.Handler(service.mainLooper).postDelayed({
            entries.remove(key)?.let { removeEntry(it) }
        }, 4000)
    }

    fun show(hits: List<Hit>) {
        val wanted = HashMap<String, Hit>(hits.size)
        for (h in hits) wanted[h.key] = h

        val it = entries.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key == TEST_KEY) continue
            if (!wanted.containsKey(e.key)) {
                removeEntry(e.value)
                it.remove()
            }
        }

        for (h in hits) {
            val existing = entries[h.key]
            if (existing == null) {
                addEntry(h)
            } else {
                existing.cover.label = h.label
                if (existing.rect != h.rect) {
                    existing.rect.set(h.rect)
                    layout(existing)
                }
            }
        }
    }

    /** Pendant un scroll : on décale tout de suite les caches de la zone qui défile. */
    fun shiftWithin(area: Rect?, dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        for (e in entries.values) {
            if (area != null && !Rect.intersects(area, e.rect)) continue
            e.rect.offset(dx, dy)
            layout(e)
        }
    }

    fun clear() {
        for (e in entries.values) removeEntry(e)
        entries.clear()
    }

    private fun addEntry(h: Hit) {
        val cover = CoverView(service, h.label)
        val pill = PillView(service) { reveal(h.key) }
        val entry = Entry(cover, pill, Rect(h.rect))
        try {
            wm.addView(cover, coverParams(entry.rect))
            wm.addView(pill, pillParams(entry.rect))
            entries[h.key] = entry
        } catch (_: Exception) {
            removeEntry(entry)
        }
    }

    private fun reveal(key: String) {
        entries.remove(key)?.let { removeEntry(it) }
        onReveal(key)
    }

    private fun removeEntry(e: Entry) {
        safeRemove(e.cover)
        safeRemove(e.pill)
    }

    private fun safeRemove(v: View) {
        try {
            if (v.isAttachedToWindow) wm.removeViewImmediate(v)
        } catch (_: Exception) {
        }
    }

    private fun layout(e: Entry) {
        try {
            if (e.cover.isAttachedToWindow) wm.updateViewLayout(e.cover, coverParams(e.rect))
            if (e.pill.isAttachedToWindow) wm.updateViewLayout(e.pill, pillParams(e.rect))
        } catch (_: Exception) {
        }
    }

    private fun baseParams(x: Int, y: Int, w: Int, h: Int, touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            w.coerceAtLeast(1),
            h.coerceAtLeast(1),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = x
            this.y = y
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            windowAnimations = 0
            title = "AntiSpoil"
        }
    }

    private fun coverParams(r: Rect) = baseParams(r.left, r.top, r.width(), r.height(), touchable = false)

    private fun pillParams(r: Rect): WindowManager.LayoutParams {
        if (r.height() >= (CoverView.BIG_DP * density).toInt() && r.width() >= (160 * density).toInt()) {
            // Grand cache (vidéo plein écran) : pastille centrée sous le texte.
            val w = (132 * density).toInt()
            val h = (44 * density).toInt()
            return baseParams(r.centerX() - w / 2, r.centerY() + (52 * density).toInt(), w, h, touchable = true)
        }
        val margin = (4 * density).toInt()
        val h = minOf((30 * density).toInt(), (r.height() - 2 * margin).coerceAtLeast((18 * density).toInt()))
        val w = minOf((72 * density).toInt(), r.width())
        val x = (r.right - w - margin).coerceAtLeast(r.left)
        val y = if (r.height() >= h + 2 * margin) r.top + margin else r.top
        return baseParams(x, y, w, h, touchable = true)
    }
}

/** Le cache lui-même (ne capte pas les touchers). */
@SuppressLint("ViewConstructor")
class CoverView(ctx: Context, initialLabel: String) : View(ctx) {
    var label: String = initialLabel
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    private val d = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(28, 22, 48) }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(139, 92, 246)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
    }
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 14 * d
        typeface = Typeface.DEFAULT_BOLD
    }
    private val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 214, 200, 255)
        textSize = 12 * d
    }
    private val box = RectF()

    companion object {
        /** Au-delà de cette hauteur (dp), affichage « grand cache » centré. */
        const val BIG_DP = 160
    }

    private val bigTitle = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22 * resources.displayMetrics.density
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val bigSub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 214, 200, 255)
        textSize = 15 * resources.displayMetrics.density
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val inset = border.strokeWidth / 2
        box.set(inset, inset, w - inset, h - inset)
        val r = minOf(12 * d, h / 2)
        c.drawRoundRect(box, r, r, bg)
        c.drawRoundRect(box, r, r, border)

        if (h >= BIG_DP * d && w >= 160 * d) {
            val cx = w / 2
            val cy = h / 2
            val maxW = w - 48 * d
            val t = TextUtils.ellipsize("🛡️ Spoil masqué", bigTitle, maxW, TextUtils.TruncateAt.END).toString()
            c.drawText(t, cx, cy - 24 * d, bigTitle)
            val s = TextUtils.ellipsize(label, bigSub, maxW, TextUtils.TruncateAt.END).toString()
            c.drawText(s, cx, cy + 4 * d, bigSub)
            val hint = TextUtils.ellipsize("Swipe pour passer à la suite", bigSub, maxW, TextUtils.TruncateAt.END).toString()
            c.drawText(hint, cx, cy + 130 * d, bigSub)
            return
        }

        val pad = 12 * d
        val avail = w - pad * 2 - 80 * d
        if (avail < 48 * d) {
            // Trop étroit : juste le bouclier, la pastille « Voir » prend le reste.
            titlePaint.textSize = minOf(14 * d, h * 0.55f).coerceAtLeast(9 * d)
            c.drawText("🛡️", pad * 0.6f, h / 2 - (titlePaint.descent() + titlePaint.ascent()) / 2, titlePaint)
            titlePaint.textSize = 14 * d
            return
        }
        if (h < 26 * d) {
            titlePaint.textSize = (h * 0.55f).coerceAtLeast(9 * d)
            val t = TextUtils.ellipsize("🛡️ Spoil masqué", titlePaint, avail, TextUtils.TruncateAt.END).toString()
            c.drawText(t, pad, h / 2 - (titlePaint.descent() + titlePaint.ascent()) / 2, titlePaint)
            titlePaint.textSize = 14 * d
            return
        }
        val title = TextUtils.ellipsize("🛡️ Spoil masqué", titlePaint, avail, TextUtils.TruncateAt.END).toString()
        if (h < 48 * d || label.isBlank()) {
            c.drawText(title, pad, h / 2 - (titlePaint.descent() + titlePaint.ascent()) / 2, titlePaint)
        } else {
            val sub = TextUtils.ellipsize(label, subPaint, avail, TextUtils.TruncateAt.END).toString()
            val block = titlePaint.textSize + 6 * d + subPaint.textSize
            val top = (h - block) / 2
            c.drawText(title, pad, top - titlePaint.ascent(), titlePaint)
            c.drawText(sub, pad, top + titlePaint.textSize + 6 * d - subPaint.ascent(), subPaint)
        }
    }
}

/** Pastille « Voir » : seule partie touchable, pour révéler le contenu caché. */
@SuppressLint("ViewConstructor")
class PillView(ctx: Context, private val onTap: () -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(139, 92, 246) }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12 * d
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val box = RectF()
    private var armed = false
    private val disarm = Runnable {
        armed = false
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        box.set(0f, 0f, w, h)
        c.drawRoundRect(box, h / 2, h / 2, bg)
        text.textSize = minOf(12 * d, h * 0.45f)
        val label = if (armed) "Sûr ?" else "👁 Voir"
        c.drawText(label, w / 2, h / 2 - (text.descent() + text.ascent()) / 2, text)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            if (armed) {
                removeCallbacks(disarm)
                onTap()
            } else {
                armed = true
                invalidate()
                postDelayed(disarm, 3000)
            }
        }
        return true
    }
}
