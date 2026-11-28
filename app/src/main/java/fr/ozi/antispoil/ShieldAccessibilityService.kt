package fr.ozi.antispoil

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Lit le texte affiché à l'écran (dans toutes les applis), repère les spoils
 * et demande au CoverManager de poser des caches par-dessus.
 * Gère aussi le mode soirée (applis entièrement masquées) et la lecture du texte
 * incrusté dans les vidéos (capture de la fenêtre + reconnaissance de texte sur le téléphone).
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

        private const val OCR_INTERVAL_MS = 1500L
        private const val OCR_AFTER_SWIPE_MS = 250L
        private const val OCR_MAX_WIDTH = 1080
        private const val UNLOCK_MS = 10L * 60 * 1000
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

    /** Applis ouvertes « quand même » pendant le mode soirée : pkg → fin du déblocage. */
    private val unlockedUntil = ConcurrentHashMap<String, Long>()
    private val labels = ConcurrentHashMap<String, String>()

    // ---- Lecture des vidéos ----
    private data class OcrHit(val pkg: String, val label: String)

    @Volatile private var ocrHit: OcrHit? = null
    @Volatile private var ocrDirty = false
    @Volatile private var ocrBusy = false
    @Volatile private var ocrScheduled = false
    @Volatile private var fgPkg: String? = null
    @Volatile private var fgWinId = -1
    private var ocrExecutor: ExecutorService? = null
    private var recognizer: TextRecognizer? = null
    private val ocrTask = Runnable {
        ocrScheduled = false
        runOcr()
    }

    private val storeListener: () -> Unit = {
        revealed.clear()
        requestScan(0)
    }

    private val scanTask = Runnable {
        scheduled = false
        lastScan = SystemClock.uptimeMillis()
        Diag.scans++
        Diag.lastScanAt = System.currentTimeMillis()
        val result = try {
            collectHits()
        } catch (t: Throwable) {
            Diag.lastError = t.toString() + (t.stackTrace.firstOrNull()?.let { " @ $it" } ?: "")
            null
        }
        if (result != null) {
            main.post {
                covers?.showBlock(result.block)
                covers?.show(result.hits)
                Diag.coversShown = covers?.count ?: 0
            }
        }
        maybeScheduleOcr(OCR_INTERVAL_MS)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Store.init(applicationContext)
        covers = CoverManager(
            this,
            onReveal = { key ->
                revealed.add(key)
                requestScan(0)
            },
            onBlockAction = { action, pkg -> handleBlockAction(action, pkg) },
        )
        val t = HandlerThread("antispoil-scan").also { it.start() }
        scanThread = t
        scanHandler = Handler(t.looper)
        ocrExecutor = Executors.newSingleThreadExecutor()
        recognizer = try {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } catch (e: Throwable) {
            Diag.ocrError = e.toString()
            null
        }
        instance = this
        Diag.connectedAt = System.currentTimeMillis()
        Store.addListener(storeListener)
        requestScan(0)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || scanHandler == null) return
        Diag.events++
        val type = event.eventType

        // Vidéo masquée par la lecture d'image : un swipe = peut-être une autre vidéo → on relit vite.
        val hit = ocrHit
        if (hit != null && event.packageName?.toString() == hit.pkg &&
            (type == AccessibilityEvent.TYPE_VIEW_SCROLLED || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        ) {
            if (Build.VERSION.SDK_INT >= 34) {
                ocrDirty = true
                scanHandler?.post { maybeScheduleOcr(OCR_AFTER_SWIPE_MS) }
            } else {
                ocrHit = null // avant Android 14 on ne peut pas relire sous notre cache
            }
        }

        when (type) {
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
        try {
            recognizer?.close()
        } catch (_: Throwable) {
        }
        recognizer = null
        ocrExecutor?.shutdown()
        ocrExecutor = null
    }

    /** Affiche un cache de test au milieu de l'écran pendant 4 secondes. */
    fun showTestCover() {
        main.post { covers?.showTest() }
    }

    private fun handleBlockAction(action: BlockAction, pkg: String) {
        when (action) {
            BlockAction.QUIT -> performGlobalAction(GLOBAL_ACTION_HOME)
            BlockAction.SEEN -> Store.markSeen()
            BlockAction.UNLOCK -> {
                unlockedUntil[pkg] = System.currentTimeMillis() + UNLOCK_MS
                requestScan(0)
                scanHandler?.postDelayed({ requestScan(0) }, UNLOCK_MS + 1000)
            }
        }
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

    private fun label(pkg: String): String = labels.getOrPut(pkg) {
        try {
            val pm = packageManager
            @Suppress("DEPRECATION")
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            "Cette appli"
        }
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

    private fun collectHits(): ScanResult {
        val wins = try {
            windows
        } catch (_: Exception) {
            emptyList<AccessibilityWindowInfo>()
        }
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels
        val now = System.currentTimeMillis()

        val enabled = Store.enabled.value
        val shields = Store.compiled
        val excluded = Store.excludedApps.value
        val blockApps = Store.blockApps.value
        val block = if (enabled) Store.currentBlock(now) else null
        val ctx = ScanCtx(shields, Store.wholeBlock.value, screenH)
        val winInfos = ArrayList<Diag.WinInfo>()
        var blockInfo: BlockInfo? = null
        var fgFound = false
        val currentOcr = ocrHit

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
            val isApp = win.type == AccessibilityWindowInfo.TYPE_APPLICATION
            val full = winRect.width() >= screenW * 0.9f && winRect.height() >= screenH * 0.9f
            // Une fenêtre système plein écran inactive (ex. volet replié) ne masque rien.
            val occludes = win.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
                !(win.type == AccessibilityWindowInfo.TYPE_SYSTEM && full && !win.isActive && !win.isFocused)

            if (isApp && root != null && pkg != packageName && !fgFound) {
                fgFound = true
                if (fgPkg != pkg) {
                    // Changement d'appli : la vidéo repérée avant ne compte plus
                    if (currentOcr != null && currentOcr.pkg != pkg) ocrHit = null
                }
                fgPkg = pkg
                fgWinId = win.id
            }

            var note = ""
            when {
                win.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> note = "ignorée (cache)"
                win.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD -> note = "ignorée (clavier)"
                root == null -> note = "contenu illisible"
                pkg == packageName -> note = "ignorée (Anti-Spoil)"
                pkg in excluded -> note = "ignorée (appli ignorée)"
                block != null && isApp && pkg in blockApps && blockInfo == null &&
                    (unlockedUntil[pkg] ?: 0L) < now -> {
                    blockInfo = BlockInfo(pkg, label(pkg), Rect(winRect), block.name, Soiree.untilText(block))
                    note = "masquée (mode soirée)"
                }
                !enabled -> note = "bouclier en pause"
                shields.isEmpty() -> note = "aucun bouclier actif"
                ctx.out.size >= MAX_COVERS || ctx.budget <= 0 -> note = "limite atteinte"
                else -> {
                    val before = ctx.out.size
                    // Vidéo repérée par la lecture d'image : on cache toute la fenêtre de l'appli.
                    val oh = ocrHit
                    if (isApp && oh != null && oh.pkg == pkg) {
                        ctx.out.add(Hit("ocr:$pkg", Rect(winRect), oh.label))
                    }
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
                            time = now,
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
        if (!fgFound) {
            fgPkg = null
            fgWinId = -1
        }
        Diag.lastWindows = winInfos
        Diag.lastError = null
        return ScanResult(if (enabled) ctx.out else emptyList(), blockInfo)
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

    // ------------------------------------------------------------------
    // Lecture du texte incrusté dans les vidéos
    // ------------------------------------------------------------------

    /** Planifie une lecture d'image si on est dans une appli vidéo (thread de scan). */
    private fun maybeScheduleOcr(delay: Long) {
        val h = scanHandler ?: return
        if (ocrBusy || recognizer == null) return
        if (!Store.ocrEnabled.value || !Store.enabled.value || Store.compiled.isEmpty()) return
        val p = fgPkg ?: return
        if (p !in Store.blockApps.value || p in Store.excludedApps.value) return
        val hit = ocrHit
        if (hit != null && hit.pkg == p && !ocrDirty) return // vidéo déjà cachée : on attend le swipe
        if (ocrScheduled) {
            if (delay >= OCR_INTERVAL_MS) return
            h.removeCallbacks(ocrTask)
        }
        ocrScheduled = true
        h.postDelayed(ocrTask, delay)
    }

    private fun runOcr() {
        val p = fgPkg ?: return
        val winId = fgWinId
        val exec = ocrExecutor ?: return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) return // écran éteint : on s'arrête, les prochains événements relanceront
        // Avant Android 14, la capture inclut nos caches : on ne relit pas par-dessus.
        if (Build.VERSION.SDK_INT < 34 && Diag.coversShown > 0) return

        ocrBusy = true
        val cb = object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val bmp = try {
                    toSoftwareBitmap(result)
                } catch (t: Throwable) {
                    Diag.ocrError = t.toString()
                    null
                }
                val rec = recognizer
                if (bmp == null || rec == null) {
                    ocrDone()
                    return
                }
                rec.process(InputImage.fromBitmap(bmp, 0))
                    .addOnSuccessListener(exec) { vt -> onOcrText(p, vt.text) }
                    .addOnFailureListener(exec) { e -> Diag.ocrError = e.toString() }
                    .addOnCompleteListener(exec) {
                        bmp.recycle()
                        ocrDone()
                    }
            }

            override fun onFailure(errorCode: Int) {
                Diag.ocrError = "capture refusée (code $errorCode)"
                ocrDone()
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 34 && winId >= 0) {
                takeScreenshotOfWindow(winId, exec, cb)
            } else {
                takeScreenshot(Display.DEFAULT_DISPLAY, exec, cb)
            }
        } catch (t: Throwable) {
            Diag.ocrError = t.toString()
            ocrBusy = false
        }
    }

    private fun ocrDone() {
        ocrBusy = false
        scanHandler?.post { maybeScheduleOcr(OCR_INTERVAL_MS) }
    }

    private fun toSoftwareBitmap(r: ScreenshotResult): Bitmap? {
        val hb = r.hardwareBuffer
        try {
            val hw = Bitmap.wrapHardwareBuffer(hb, r.colorSpace) ?: return null
            val sw = hw.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            hw.recycle()
            if (sw.width <= OCR_MAX_WIDTH) return sw
            val scaled = Bitmap.createScaledBitmap(sw, OCR_MAX_WIDTH, sw.height * OCR_MAX_WIDTH / sw.width, true)
            sw.recycle()
            return scaled
        } finally {
            hb.close()
        }
    }

    private fun onOcrText(pkg: String, text: String) {
        Diag.ocrRuns++
        Diag.lastOcrAt = System.currentTimeMillis()
        Diag.lastOcrText = text.replace('\n', ' ').take(160)
        Diag.ocrError = null
        val cs = Matcher.check(text)
        val cur = ocrHit
        if (cs != null) {
            Diag.lastOcrMatch = cs.shield.name
            ocrHit = OcrHit(pkg, "${cs.shield.emoji} ${cs.shield.name} · vidéo")
            ocrDirty = false
            if (cur == null || cur.pkg != pkg) requestScan(0)
        } else {
            Diag.lastOcrMatch = null
            if (cur != null && cur.pkg == pkg && ocrDirty) {
                ocrHit = null
                ocrDirty = false
                requestScan(0)
            }
        }
    }
}
