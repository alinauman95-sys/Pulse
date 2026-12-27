package com.example.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.PairingStore
import com.example.model.RemoteAction
import com.example.mqtt.MqttWebSocketClient
import com.example.mqtt.PulseTopics
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

class PulseControlWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidgetView(context, appWidgetManager, appWidgetId, statusOverride = null)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val actionName = intent.action ?: return
        if (actionName !in WIDGET_COMMAND_ACTIONS) return
        val appContext = context.applicationContext
        if (!isValidWidgetToken(appContext, intent)) return

        var actionPayload: String? = null
        val remoteAction = when (actionName) {
            ACTION_WIDGET_RING -> RemoteAction.FIND_RING_START
            ACTION_WIDGET_TORCH -> {
                val prefs = appContext.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
                val nextOn = !prefs.getBoolean(KEY_TORCH_ON, false)
                prefs.edit().putBoolean(KEY_TORCH_ON, nextOn).apply()
                if (nextOn) RemoteAction.TORCH_ON else RemoteAction.TORCH_OFF
            }
            ACTION_WIDGET_LOCATE -> RemoteAction.LOCATE_PING
            ACTION_WIDGET_LOCK -> RemoteAction.NAV_LOCK
            ACTION_WIDGET_GUARD -> {
                val prefs = appContext.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
                val nextOn = !prefs.getBoolean(KEY_GUARD_ON, false)
                prefs.edit().putBoolean(KEY_GUARD_ON, nextOn).apply()
                actionPayload = "{\"enabled\":$nextOn,\"lens\":\"BACK\"}"
                RemoteAction.GUARD_MODE
            }
            else -> null
        } ?: return

        val store = PairingStore(appContext)
        val snap = store.currentSnapshot()
        val target = snap.activeTarget
        if (target == null) {
            refreshAllWidgets(appContext, statusOverride = "Pair Target first")
            return
        }

        refreshAllWidgets(appContext, statusOverride = "Sending ${remoteAction.title}...")
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val client = MqttWebSocketClient(snap.effectiveBrokerUrl)
            try {
                val connected = CompletableDeferred<Boolean>()
                client.startPersistentSession(
                    clientId = "${snap.controllerClientId}_w${UUID.randomUUID().toString().take(4)}",
                    subscriptions = emptyList(),
                    will = null,
                    onConnected = {
                        val cmdId = "wid-${UUID.randomUUID().toString().take(8)}"
                        val signedJson = PulseTopics.buildSignedCommandJson(
                            commandId = cmdId,
                            action = remoteAction,
                            payload = actionPayload,
                            secretPin = target.secretPin
                        )
                        val published = client.publish(
                            topic = PulseTopics.command(target.deviceId),
                            payload = signedJson,
                            qos = 1,
                            retain = false
                        )
                        connected.complete(published)
                    }
                )
                val ok = withTimeoutOrNull(6500L) { connected.await() } == true
                if (ok) {
                    delay(450L)
                    refreshAllWidgets(appContext, statusOverride = "Sent ${remoteAction.title}")
                } else {
                    refreshAllWidgets(appContext, statusOverride = "Offline / Timeout")
                }
            } catch (_: Throwable) {
                refreshAllWidgets(appContext, statusOverride = "Send Failed")
            } finally {
                runCatching { client.shutdown() }
                runCatching { pending.finish() }
            }
        }
    }

    companion object {
        const val ACTION_WIDGET_RING = "com.example.action.WIDGET_RING"
        const val ACTION_WIDGET_TORCH = "com.example.action.WIDGET_TORCH"
        const val ACTION_WIDGET_LOCATE = "com.example.action.WIDGET_LOCATE"
        const val ACTION_WIDGET_LOCK = "com.example.action.WIDGET_LOCK"
        const val ACTION_WIDGET_GUARD = "com.example.action.WIDGET_GUARD"
        private const val WIDGET_PREFS = "pulselink_widget_prefs"
        private const val KEY_TORCH_ON = "torch_on"
        private const val KEY_GUARD_ON = "guard_on"
        private const val KEY_LAST_SUMMARY = "last_telemetry_summary"
        private const val KEY_WIDGET_TOKEN = "widget_auth_token"
        internal const val EXTRA_WIDGET_TOKEN = "extra_widget_token"

        private val WIDGET_COMMAND_ACTIONS = setOf(
            ACTION_WIDGET_RING,
            ACTION_WIDGET_TORCH,
            ACTION_WIDGET_LOCATE,
            ACTION_WIDGET_LOCK,
            ACTION_WIDGET_GUARD
        )

        fun saveWidgetTelemetry(
            context: Context,
            online: Boolean,
            batteryPct: Int?,
            charging: Boolean,
            transportLabel: String
        ) {
            val summary = if (!online) {
                "Offline"
            } else if (batteryPct != null) {
                "Online • $batteryPct%${if (charging) "+" else ""} • $transportLabel"
            } else {
                "Online • $transportLabel"
            }
            context.applicationContext
                .getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_SUMMARY, summary)
                .apply()
            refreshAllWidgets(context)
        }

        fun readLastTelemetrySummary(context: Context): String {
            return context.applicationContext
                .getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LAST_SUMMARY, "")
                .orEmpty()
        }

        internal fun getOrCreateWidgetToken(context: Context): String {
            val prefs = context.applicationContext.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            val existing = prefs.getString(KEY_WIDGET_TOKEN, null)
            if (!existing.isNullOrBlank() && existing.length >= 32) {
                return existing
            }
            val bytes = ByteArray(24)
            java.security.SecureRandom().nextBytes(bytes)
            val created = bytes.joinToString("") { "%02x".format(it) }
            prefs.edit().putString(KEY_WIDGET_TOKEN, created).apply()
            return created
        }

        internal fun isValidWidgetToken(context: Context, intent: Intent?): Boolean {
            val provided = intent?.getStringExtra(EXTRA_WIDGET_TOKEN).orEmpty()
            if (provided.isBlank()) return false
            val expected = getOrCreateWidgetToken(context)
            return java.security.MessageDigest.isEqual(
                expected.toByteArray(java.nio.charset.StandardCharsets.UTF_8),
                provided.toByteArray(java.nio.charset.StandardCharsets.UTF_8)
            )
        }

        fun refreshAllWidgets(context: Context, statusOverride: String? = null) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, PulseControlWidgetProvider::class.java)
            )
            for (id in ids) {
                updateWidgetView(appContext, manager, id, statusOverride)
            }
        }

        private fun updateWidgetView(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int,
            statusOverride: String?
        ) {
            val snap = PairingStore(context.applicationContext).currentSnapshot()
            val target = snap.activeTarget
            val views = RemoteViews(context.packageName, R.layout.widget_pulse_control)
            views.setTextViewText(
                R.id.widget_target_name,
                target?.displayName ?: "PulseLink"
            )
            val cachedSummary = readLastTelemetrySummary(context)
            views.setTextViewText(
                R.id.widget_sub_label,
                when {
                    target == null -> "Open app to pair a Target"
                    cachedSummary.isNotBlank() -> cachedSummary
                    else -> "Target ID: ${target.deviceId}"
                }
            )
            views.setTextViewText(
                R.id.widget_status_text,
                statusOverride ?: if (target != null) {
                    if (cachedSummary.startsWith("Offline")) "Offline" else "Ready"
                } else "Unpaired"
            )

            views.setOnClickPendingIntent(
                R.id.widget_btn_ring,
                buildActionIntent(context, ACTION_WIDGET_RING, 101)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_torch,
                buildActionIntent(context, ACTION_WIDGET_TORCH, 102)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_locate,
                buildActionIntent(context, ACTION_WIDGET_LOCATE, 103)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_guard,
                buildActionIntent(context, ACTION_WIDGET_GUARD, 106)
            )
            val openIntent = PendingIntent.getActivity(
                context,
                104,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_btn_open, openIntent)
            manager.updateAppWidget(appWidgetId, views)
        }

        private fun buildActionIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val token = getOrCreateWidgetToken(context)
            val intent = Intent(context, PulseControlWidgetProvider::class.java).apply {
                this.action = action
                putExtra(EXTRA_WIDGET_TOKEN, token)
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }
}
