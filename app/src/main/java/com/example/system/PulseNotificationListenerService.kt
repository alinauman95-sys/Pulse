package com.example.system

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import java.util.LinkedHashMap

data class CapturedSystemNotification(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val postedAtMs: Long,
    val canReply: Boolean = false,
    val quickActions: List<String> = emptyList()
)

class PulseNotificationListenerService : NotificationListenerService() {

    private data class StoredActions(
        val replyAction: Notification.Action?,
        val replyInput: RemoteInput?,
        val quickActions: List<Notification.Action>
    )

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance === this) {
            instance = null
            synchronized(actionLock) { cachedActions.clear() }
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            synchronized(actionLock) { cachedActions.clear() }
        }
        super.onDestroy()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        synchronized(actionLock) { cachedActions.remove(key) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName.orEmpty()
        if (pkg.isBlank() || pkg == applicationContext.packageName) return

        val notification = sbn.notification ?: return
        val flags = notification.flags
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0 ||
            (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        ) {
            return
        }

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty().take(120)
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val bodyText = (bigText.ifBlank {
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        }).take(260)

        if (title.isBlank() && bodyText.isBlank()) return

        val fingerprint = "$pkg|$title|$bodyText"
        val now = SystemClock.elapsedRealtime()
        val isDuplicate = synchronized(dedupLock) {
            if (fingerprint == lastFingerprint && now - lastPostedElapsedMs < 2000L) {
                true
            } else {
                lastFingerprint = fingerprint
                lastPostedElapsedMs = now
                false
            }
        }
        if (isDuplicate) {
            return
        }

        val appName = resolveAppLabel(pkg)
        val key = sbn.key.orEmpty().take(180)
        if (key.isBlank()) return

        val actions = notification.actions.orEmpty()
        var replyAction: Notification.Action? = null
        var replyInput: RemoteInput? = null
        val quickList = mutableListOf<Notification.Action>()
        for (act in actions) {
            val remoteInputs = act.remoteInputs
            if (replyAction == null && remoteInputs != null && remoteInputs.isNotEmpty()) {
                val input = remoteInputs.firstOrNull { it.allowFreeFormInput } ?: remoteInputs.first()
                if (act.actionIntent != null) {
                    replyAction = act
                    replyInput = input
                    continue
                }
            }
            val label = act.title?.toString()?.trim().orEmpty()
            if (label.isNotBlank() && act.actionIntent != null && quickList.size < 3) {
                quickList.add(act)
            }
        }

        synchronized(actionLock) {
            if (replyAction != null || quickList.isNotEmpty()) {
                cachedActions[key] = StoredActions(replyAction, replyInput, quickList)
                while (cachedActions.size > MAX_CACHED_ACTIONS) {
                    val eldestKey = cachedActions.keys.firstOrNull() ?: break
                    cachedActions.remove(eldestKey)
                }
            } else {
                cachedActions.remove(key)
            }
        }

        onNotificationCallback?.invoke(
            CapturedSystemNotification(
                key = key,
                packageName = pkg.take(120),
                appName = appName,
                title = title,
                text = bodyText,
                postedAtMs = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
                canReply = replyAction != null && replyInput != null,
                quickActions = quickList.map { it.title.toString().trim().take(24) }
            )
        )
    }

    private fun resolveAppLabel(packageName: String): String {
        return runCatching {
            val pm = applicationContext.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().trim().take(48)
        }.getOrDefault(packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }.take(48))
    }

    companion object {
        private const val MAX_CACHED_ACTIONS = 24

        @Volatile
        var instance: PulseNotificationListenerService? = null
            private set

        @Volatile
        private var onNotificationCallback: ((CapturedSystemNotification) -> Unit)? = null

        private val dedupLock = Any()
        private var lastFingerprint: String = ""
        private var lastPostedElapsedMs: Long = 0L

        private val actionLock = Any()
        private val cachedActions = LinkedHashMap<String, StoredActions>(16, 0.75f, true)

        fun setNotificationCallback(callback: ((CapturedSystemNotification) -> Unit)?) {
            onNotificationCallback = callback
        }

        fun dismissByKey(key: String): Pair<Boolean, String> {
            val cleanKey = key.trim()
            if (cleanKey.isBlank()) return false to "Missing notification key"
            val service = instance
                ?: return false to "Enable Notification Access for PulseLink in Target Settings"
            return runCatching {
                service.cancelNotification(cleanKey)
                synchronized(actionLock) { cachedActions.remove(cleanKey) }
                true to "Notification dismissed on Target"
            }.getOrElse { err ->
                false to (err.localizedMessage ?: "Failed to dismiss notification")
            }
        }

        fun sendReplyByKey(key: String, replyText: String): Pair<Boolean, String> {
            val cleanKey = key.trim()
            val cleanReply = replyText.trim().take(500)
            if (cleanKey.isBlank() || cleanReply.isBlank()) {
                return false to "Missing notification key or empty reply"
            }
            val service = instance
                ?: return false to "Enable Notification Access for PulseLink in Target Settings"
            val stored = synchronized(actionLock) { cachedActions[cleanKey] }
                ?: return false to "Notification is no longer replyable on Target"
            val action = stored.replyAction
            val input = stored.replyInput
            val intent = action?.actionIntent
            if (action == null || input == null || intent == null) {
                return false to "Inline reply action unavailable"
            }
            return runCatching {
                val fillIntent = Intent()
                val results = Bundle().apply {
                    putCharSequence(input.resultKey, cleanReply)
                }
                RemoteInput.addResultsToIntent(arrayOf(input), fillIntent, results)
                intent.send(service.applicationContext, 0, fillIntent)
                true to "Reply sent via Target notification"
            }.getOrElse { err ->
                false to (err.localizedMessage ?: "Failed to send notification reply")
            }
        }

        fun triggerQuickActionByKey(key: String, actionLabel: String): Pair<Boolean, String> {
            val cleanKey = key.trim()
            val cleanLabel = actionLabel.trim()
            if (cleanKey.isBlank() || cleanLabel.isBlank()) {
                return false to "Missing notification key or action label"
            }
            val service = instance
                ?: return false to "Enable Notification Access for PulseLink in Target Settings"
            val stored = synchronized(actionLock) { cachedActions[cleanKey] }
                ?: return false to "Notification actions expired on Target"
            val targetAction = stored.quickActions.firstOrNull {
                it.title?.toString()?.trim().equals(cleanLabel, ignoreCase = true)
            } ?: return false to "Action '$cleanLabel' not found on notification"
            val intent = targetAction.actionIntent
                ?: return false to "Action intent unavailable"
            return runCatching {
                intent.send(service.applicationContext, 0, null)
                true to "Triggered '$cleanLabel' on Target"
            }.getOrElse { err ->
                false to (err.localizedMessage ?: "Failed to trigger notification action")
            }
        }

        fun isListenerEnabled(context: Context): Boolean {
            return runCatching {
                NotificationManagerCompat.getEnabledListenerPackages(context)
                    .contains(context.packageName)
            }.getOrDefault(false)
        }
    }
}
