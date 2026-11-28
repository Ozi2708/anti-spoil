package fr.ozi.antispoil

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.graphics.Region
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.ConcurrentHashMap

/**
 * Lit le texte affiché à l'écran (dans toutes les applis), repère les spoils
 * et demande au CoverManager de poser des caches par-dessus.
 */
class ShieldAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ShieldAccessibilityService? = null
            private set

        private const val MIN_INTERVAL_MS = 120L
        private const val SCROLL_INTERVAL_MS = 40L
        private const val MAX_NODES = 2500
        private const val MAX_COVERS = 20
        private const val MAX_CONTAINER_TEXT_NODES = 80
        private const val MAX_SAMPLES = 30
    }

    private val main = Handler(Looper.getMainLooper())
    private var scanThread: HandlerThread? = null
    private var scanHandler: Handler? = null
    private var covers: CoverManager? = null

    @Volatile
    private var scheduled = false

    @Volatile
    private var lastScan = 0L

    /** Contenus révélés par l'utilisateur (on ne les recache pas). */
    private val revealed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val storeListener: () -> Unit = {
        revealed.clear()
        requestScan(0)
    }

    private val scanTask = Runnable {
        scheduled = false
        lastScan = SystemClock.uptimeMillis()
        Diag.scans++
        Diag.lastScanAt = System.currentTimeMillis()
        val hits = try {
            collectHits()
        } catch (t: Throwable) {
            Diag.lastError = t.toString() + (t.stackTrace.firstOrNull()?.let { " @ $it" } ?: "")
            null
        }
        if (hits != null) {
            main.post {
                covers?.show(hits)
                Diag.coversShown = covers?.count ?: 0
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Store.init(applicationContext)
        covers = CoverManager(this) { key ->
            revealed.add(key)
            requestScan(0)
        }
        val t = HandlerThread("antispoil-scan").also { it.start() }
        scanThread = t
        scanHandler = Handler(t.looper)
        instance = this
        Diag.connectedAt = System.currentTimeMillis()
        Store.addListener(storeListener)
        requestScan(0)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || scanHandler == null) return
        Diag.events++
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val dx = event.scrollDeltaX
                val dy = event.scrollDeltaY
                // -1 = valeur « non renseignée » par l'appli
                if ((dx != -1 || dy != -1) && (dx != 0 || dy != 0)) {
                    val area = Rect()
                    val src = event.source
                    if (src != null) src.getBoundsInScreen(area)
                    covers?.shiftWithin(
                        if (src != null) area else null,
                        if (dx == -1) 0 else -dx,
                        if (dy == -1) 0 else -dy,
                    )
                }
                requestScan(SCROLL_INTERVAL_MS)
            }
            // Changement d'écran / d'appli : on rescanne tout de suite
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> requestScan(0)
            // (inclut les mouvements de nos propres caches : pas d'urgence)
            else -> requestScan(MIN_INTERVAL_MS)
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        Store.removeListener(storeListener)
        instance = null
        covers?.clear()
        scanHandler?.removeCallbacksAndMessages(null)
        scanThread?.quitSafely()
        scanHandler = null
        scanThread = null
    }

    /** Affiche un cache de test au milieu de l'écran pendant 4 secondes. */
    fun showTestCover() {
        main.post { covers?.showTest() }
    }

    /** Planifie un scan, au plus tôt `interval` ms après le précédent. */
    private fun requestScan(interval: Long) {
        val h = scanHandler ?: return
        val since = SystemClock.uptimeMillis() - lastScan
        val wait = (interval - since).coerceAtLeast(0L)
        if (scheduled) {
            if (interval > 0L) return
            h.removeCallbacks(scanTask)
        }
        scheduled = true
        h.postDelayed(scanTask, wait)
    }

    // ------------------------------------------------------------------
    // Scan de l'écran (thread de scan)
    // ------------------------------------------------------------------

    private class ScanCtx(
        val shields: List<CompiledShield>,
        val whole: Boolean,
        val screenH: Int,
        val out: ArrayList<Hit> = ArrayList(),
        val seen: HashMap<String, Int> = HashMap(),
        var budget: Int = MAX_NODES,
        var nodes: Int = 0,
        var texts: Int = 0,
        val samples: ArrayList<String> = ArrayList(),
    )

    private fun collectHits(): List<Hit> {
        val wins = try {
            windows
        } catch (_: Exception) {
            emptyList<AccessibilityWindowInfo>()
        }
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels

        val enabled = Store.enabled.value
        val shields = Store.compiled
        val excluded = Store.excludedApps.value
        val ctx = ScanCtx(shields, Store.wholeBlock.value, screenH)
        val winInfos = ArrayList<Diag.WinInfo>()

        // Du plus haut au plus bas : une fenêtre du dessus (clavier, volet de notifs…) masque celles du dessous.
        val occluded = Region()
        for (win in wins.sortedByDescending { it.layer }) {
            val winRect = Rect()
            win.getBoundsInScreen(winRect)
            val root = try {
                win.root
            } catch (_: Exception) {
                null
            }
            val pkg = root?.packageName?.toString() ?: "?"
            val full = winRect.width() >= screenW * 0.9f && winRect.height() >= screenH * 0.9f
            // Une fenêtre système plein écran inactive (ex. volet replié) ne masque rien.
            val occludes = win.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
                !(win.type == AccessibilityWindowInfo.TYPE_SYSTEM && full && !win.isActive && !win.isFocused)

            var note = ""
            when {
                win.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> note = "ignorée (cache)"
                win.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD -> note = "ignorée (clavier)"
                root == null -> note = "contenu illisible"
                pkg == packageName -> note = "ignorée (Anti-Spoil)"
                pkg in excluded -> note = "ignorée (appli ignorée)"
                !enabled -> note = "bouclier en pause"
                shields.isEmpty() -> note = "aucun bouclier actif"
                ctx.out.size >= MAX_COVERS || ctx.budget <= 0 -> note = "limite atteinte"
                else -> {
                    val before = ctx.out.size
                    ctx.nodes = 0
                    ctx.texts = 0
                    ctx.samples.clear()
                    walk(root, winRect, ctx)
                    var hiddenByWindow = 0
                    // On retire ce qui est entièrement sous une fenêtre du dessus
                    if (!occluded.isEmpty) {
                        var i = ctx.out.size - 1
                        while (i >= before) {
                            val visible = Region(ctx.out[i].rect)
                            visible.op(occluded, Region.Op.DIFFERENCE)
                            if (visible.isEmpty) {
                                ctx.out.removeAt(i)
                                hiddenByWindow++
                            } else {
                                val b = visible.bounds
                                if (b != ctx.out[i].rect) ctx.out[i] = ctx.out[i].copy(rect = b)
                            }
                            i--
                        }
                    }
                    val found = ctx.out.size - before
                    note = "${ctx.nodes} éléments, ${ctx.texts} textes, $found spoil(s)"
                    Diag.record(
                        Diag.AppScan(
                            pkg = pkg,
                            time = System.currentTimeMillis(),
                            nodes = ctx.nodes,
                            texts = ctx.texts,
                            hits = found + hiddenByWindow,
                            hiddenByWindow = hiddenByWindow,
                            samples = ArrayList(ctx.samples),
                        ),
                    )
                }
            }
            winInfos.add(Diag.WinInfo(pkg, win.type, win.layer, winRect.toShortString(), note))
            if (occludes) occluded.op(winRect, Region.Op.UNION)
        }
        Diag.lastWindows = winInfos
        Diag.lastError = null
        return if (enabled) ctx.out else emptyList()
    }

    private fun walk(root: AccessibilityNodeInfo, winRect: Rect, ctx: ScanCtx) {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && ctx.budget > 0 && ctx.out.size < MAX_COVERS) {
            val node = stack.removeLast()
            ctx.budget--
            ctx.nodes++
            if (node !== root && !node.isVisibleToUser) continue

            if (checkNode(node, winRect, ctx)) continue // déjà caché : inutile de descendre

            for (i in node.childCount - 1 downTo 0) {
                val child = try {
                    node.getChild(i)
                } catch (_: Exception) {
                    null
                }
                if (child != null) stack.addLast(child)
            }
        }
    }

    /** true si ce nœud (ou son bloc) a été caché. */
    private fun checkNode(node: AccessibilityNodeInfo, winRect: Rect, ctx: ScanCtx): Boolean {
        if (node.isEditable) return false // ne jamais cacher un champ où l'on tape
        val text = buildString {
            node.text?.let { append(it) }
            node.contentDescription?.let {
                if (isNotEmpty()) append(' ')
                append(it)
            }
        }
        if (text.isBlank()) return false
        ctx.texts++
        if (ctx.samples.size < MAX_SAMPLES) ctx.samples.add(text.replace('\n', ' ').take(90))

        val w = TextNorm.words(text)
        for (cs in ctx.shields) {
            if (!cs.matchesSubject(w)) continue

            val container = if (ctx.whole || cs.shield.resultsOnly) findContainer(node, ctx.screenH) else node

            if (cs.shield.resultsOnly) {
                var spoil = cs.matchesSpoil(w, TextNorm.fold(text))
                if (!spoil && container !== node) {
                    val ct = gatherText(container)
                    spoil = cs.matchesSpoil(TextNorm.words(ct), TextNorm.fold(ct))
                }
                if (!spoil) continue
            }

            val target = if (ctx.whole) container else node
            val rect = Rect()
            target.getBoundsInScreen(rect)
            if (!rect.intersect(winRect)) return false
            val d = resources.displayMetrics.density
            if (rect.width() < 8 * d || rect.height() < 8 * d) return false
            // Déjà couvert par un cache plus grand ?
            if (ctx.out.any { it.rect.contains(rect) }) return true

            val base = text.hashCode().toString() + ":" + cs.shield.id
            val n = (ctx.seen[base] ?: 0) + 1
            ctx.seen[base] = n
            val key = "$base#$n"
            if (key in revealed) return false

            ctx.out.add(Hit(key, rect, "${cs.shield.emoji} ${cs.shield.name}"))
            return true
        }
        return false
    }

    /**
     * Remonte jusqu'à l'élément de liste qui contient ce texte (le « post » entier),
     * pour cacher aussi l'image / la miniature qui va avec.
     */
    private fun findContainer(node: AccessibilityNodeInfo, screenH: Int): AccessibilityNodeInfo {
        var cur = node
        val r = Rect()
        repeat(24) {
            val parent = try {
                cur.parent
            } catch (_: Exception) {
                null
            } ?: return node
            val cls = parent.className?.toString().orEmpty()
            val isList = parent.collectionInfo != null ||
                cls.contains("Pager") || cls.contains("RecyclerView") ||
                cls.contains("ListView") || cls.contains("GridView")
            if (isList || parent.isScrollable) {
                // Liste ou pager (fil, Reels, TikTok, Shorts) : on cache l'élément entier,
                // même s'il fait tout l'écran (c'est la vidéo elle-même qui spoile).
                if (isList) return cur
                // Simple page qui défile (article) : on ne cache pas tout l'écran pour une mention.
                cur.getBoundsInScreen(r)
                return if (r.height() <= screenH * 0.75f) cur else node
            }
            cur = parent
        }
        return node
    }

    /** Texte d'un bloc (limité), pour le mode « Seulement les résultats ». */
    private fun gatherText(root: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var count = 0
        while (stack.isNotEmpty() && count < MAX_CONTAINER_TEXT_NODES && sb.length < 4000) {
            val n = stack.removeLast()
            count++
            n.text?.let { sb.append(it).append(' ') }
            n.contentDescription?.let { sb.append(it).append(' ') }
            for (i in n.childCount - 1 downTo 0) {
                val c = try {
                    n.getChild(i)
                } catch (_: Exception) {
                    null
                }
                if (c != null) stack.addLast(c)
            }
        }
        return sb.toString()
    }
}
