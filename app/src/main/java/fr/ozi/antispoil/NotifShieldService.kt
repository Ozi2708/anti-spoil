package fr.ozi.antispoil

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Retire les notifications qui spoilent et les garde de côté dans l'appli. */
class NotifShieldService : NotificationListenerService() {

    private val storeListener: () -> Unit = { sweepActive() }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Store.init(applicationContext)
        Store.addListener(storeListener)
        sweepActive()
    }

    override fun onListenerDisconnected() {
        Store.removeListener(storeListener)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) handle(sbn)
    }

    private fun sweepActive() {
        val active = try {
            activeNotifications
        } catch (_: Exception) {
            null
        } ?: return
        for (sbn in active) handle(sbn)
    }

    private fun handle(sbn: StatusBarNotification) {
        if (!Store.enabled.value || !Store.filterNotifs.value) return
        if (sbn.packageName == packageName) return
        if (sbn.packageName in Store.excludedApps.value) return
        if (!sbn.isClearable) return

        val n = sbn.notification ?: return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val parts = ArrayList<String>()
        parts.add(title)
        ex.getCharSequence(Notification.EXTRA_TEXT)?.let { parts.add(it.toString()) }
        ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { parts.add(it.toString()) }
        ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.let { parts.add(it.toString()) }
        ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.let { parts.add(it.toString()) }
        ex.getCharSequence(Notification.EXTRA_INFO_TEXT)?.let { parts.add(it.toString()) }
        ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { parts.add(it.toString()) }
        n.tickerText?.let { parts.add(it.toString()) }

        val full = parts.joinToString(" ")
        val cs = Matcher.check(full) ?: return

        try {
            cancelNotification(sbn.key)
        } catch (_: Exception) {
            return
        }

        val body = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        Store.addHidden(
            HiddenNotif(
                time = sbn.postTime,
                pkg = sbn.packageName,
                appLabel = appLabel(sbn.packageName),
                title = title,
                text = body,
                shieldName = "${cs.shield.emoji} ${cs.shield.name}",
            ),
        )
    }

    private fun appLabel(pkg: String): String = try {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg
    }
}
