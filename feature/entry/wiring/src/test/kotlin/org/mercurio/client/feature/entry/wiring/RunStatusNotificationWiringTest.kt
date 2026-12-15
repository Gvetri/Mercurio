package org.mercurio.client.feature.entry.wiring

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.RUN_STATUS_NOTIFICATION_EXTRA_CONNECTION_ID
import org.mercurio.client.feature.entry.domain.RUN_STATUS_NOTIFICATION_EXTRA_SESSION_ID
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.SessionId
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RunStatusNotificationWiringTest {
    private val connection = connectionScopeFor("https://gateway.example/profile")

    @Test
    fun settings_store_defaults_to_disabled_and_round_trips() {
        val context = RuntimeEnvironment.getApplication()
        val store = SharedPreferencesRunStatusNotificationSettingsStore(context)

        assertFalse(store.loadEnabled())
        store.saveEnabled(true)
        assertTrue(SharedPreferencesRunStatusNotificationSettingsStore(context).loadEnabled())
        store.saveEnabled(false)
        assertFalse(SharedPreferencesRunStatusNotificationSettingsStore(context).loadEnabled())
    }

    @Test
    fun permission_requires_runtime_request_only_when_platform_permission_is_missing() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val permission = AndroidRunStatusNotificationPermission(context)
        assertTrue(permission.requiresRuntimePermissionRequest())

        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(AndroidRunStatusNotificationPermission(context).requiresRuntimePermissionRequest())
    }

    @Test
    fun permission_can_post_tracks_platform_notification_setting() {
        val context = RuntimeEnvironment.getApplication()
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val permission = AndroidRunStatusNotificationPermission(context)

        shadowOf(notificationManager).setNotificationsEnabled(true)
        assertTrue(permission.canPost())

        shadowOf(notificationManager).setNotificationsEnabled(false)
        assertFalse(permission.canPost())
    }

    @Test
    fun notifier_posts_fixed_text_for_terminal_success_only() {
        val context = RuntimeEnvironment.getApplication()
        val notifier = SystemRunStatusNotifier(context)
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val shadow = shadowOf(notificationManager)
        val run = Run(RunId("run-secret"), SessionId("session-secret"), "succeeded")

        notifier.postTerminal(run, RunPresentationState.SUCCEEDED, connection)

        val notification = notificationOf(shadow, run)
        assertEquals(
            "Mercurio",
            notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
        )
        assertEquals(
            "Run succeeded",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
    }

    @Test
    fun notifier_posts_fixed_text_for_terminal_failure_only() {
        val context = RuntimeEnvironment.getApplication()
        val notifier = SystemRunStatusNotifier(context)
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val shadow = shadowOf(notificationManager)
        val run = Run(RunId("run-failure-secret"), SessionId("session-secret"), "failed")

        notifier.postTerminal(run, RunPresentationState.FAILED, connection)

        val notification = notificationOf(shadow, run)
        assertEquals(
            "Run failed",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
    }

    @Test
    fun notification_content_never_contains_run_or_session_identifiers() {
        val context = RuntimeEnvironment.getApplication()
        val notifier = SystemRunStatusNotifier(context)
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val shadow = shadowOf(notificationManager)
        val run = Run(RunId("run-sensitive-identifier"), SessionId("session-sensitive-identifier"), "succeeded")

        notifier.postTerminal(run, RunPresentationState.SUCCEEDED, connection)

        val notification = notificationOf(shadow, run)
        val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        assertEquals("Run succeeded", text)
        assertFalse(text.contains(run.id.value))
        assertFalse(text.contains(run.sessionId.value))
        assertFalse(title.contains(run.id.value))
        assertFalse(title.contains(run.sessionId.value))
    }

    @Test
    fun notification_routing_metadata_carries_the_connection_and_session_ids() {
        val context = RuntimeEnvironment.getApplication()
        registerLaunchActivity(context)
        val notifier = SystemRunStatusNotifier(context)
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val shadow = shadowOf(notificationManager)
        val run = Run(RunId("run-routing"), SessionId("session-routing"), "succeeded")

        notifier.postTerminal(run, RunPresentationState.SUCCEEDED, connection)

        val notification = notificationOf(shadow, run)
        val contentIntent = requireNotNull(notification.contentIntent) { "Expected a notification content intent." }
        val routed = shadowOf(contentIntent).savedIntent
        assertEquals(connection.value, routed.getStringExtra(RUN_STATUS_NOTIFICATION_EXTRA_CONNECTION_ID))
        assertEquals(run.sessionId.value, routed.getStringExtra(RUN_STATUS_NOTIFICATION_EXTRA_SESSION_ID))
    }

    @Test
    fun two_connections_on_one_host_keep_separate_notifications_for_one_run_id() {
        val context = RuntimeEnvironment.getApplication()
        val notifier = SystemRunStatusNotifier(context)
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val shadow = shadowOf(notificationManager)
        val defaultConnection = connectionScopeFor("https://gateway.example/profile", "default")
        val betaConnection = connectionScopeFor("https://gateway.example/profile", "beta")
        val run = Run(RunId("run-shared"), SessionId("session-1"), "succeeded")

        notifier.postTerminal(run, RunPresentationState.SUCCEEDED, defaultConnection)
        notifier.postTerminal(run, RunPresentationState.SUCCEEDED, betaConnection)

        assertEquals(2, shadow.allNotifications.size)
        assertEquals("Run succeeded", notificationText(shadow, defaultConnection, run))
        assertEquals("Run succeeded", notificationText(shadow, betaConnection, run))
    }

    @Test
    fun notifier_posts_nothing_for_non_notifiable_states() {
        val context = RuntimeEnvironment.getApplication()
        val notifier = SystemRunStatusNotifier(context)
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val shadow = shadowOf(notificationManager)
        val run = Run(RunId("run-running"), SessionId("session-1"), "running")

        notifier.postTerminal(run, RunPresentationState.RUNNING, connection)
        notifier.postTerminal(run, RunPresentationState.CANCELLED, connection)
        notifier.postTerminal(run, RunPresentationState.UNCERTAIN, connection)
        notifier.postTerminal(run, RunPresentationState.COMPLETING, connection)
        notifier.postTerminal(run, RunPresentationState.STARTING, connection)

        assertTrue(shadow.allNotifications.isEmpty())
    }

    private fun notificationOf(
        shadow: org.robolectric.shadows.ShadowNotificationManager,
        run: Run,
    ): Notification =
        requireNotNull(shadow.getNotification(connection.value, run.id.value.hashCode())) {
            "Expected a notification tagged with the connection id."
        }

    private fun notificationText(
        shadow: org.robolectric.shadows.ShadowNotificationManager,
        notificationConnection: org.mercurio.client.feature.entry.domain.ConnectionId,
        run: Run,
    ): String? {
        val notification =
            requireNotNull(shadow.getNotification(notificationConnection.value, run.id.value.hashCode()))
        return notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
    }

    private fun registerLaunchActivity(context: android.content.Context) {
        val packageManager = shadowOf(context.packageManager)
        val component = ComponentName(context.packageName, "org.mercurio.client.MainActivity")
        packageManager.addActivityIfNotPresent(component)
        packageManager.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
    }
}
