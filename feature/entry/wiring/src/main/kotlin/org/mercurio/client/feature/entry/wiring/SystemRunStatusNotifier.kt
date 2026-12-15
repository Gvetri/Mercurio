package org.mercurio.client.feature.entry.wiring

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RUN_STATUS_NOTIFICATION_EXTRA_CONNECTION_ID
import org.mercurio.client.feature.entry.domain.RUN_STATUS_NOTIFICATION_EXTRA_SESSION_ID
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.RunStatusNotifier

/**
 * Best-effort system notification for a terminal observed Run.
 *
 * All notification content is derived from [RunPresentationState] only; Run and
 * Session identifiers, raw status text, prompts, responses, credentials,
 * headers, tool data, and endpoint data are never included in the content. The
 * notification tag and the launch-intent extras carry the connection id and the
 * Session id as routing metadata, so a tap routes only to the connection the Run
 * belongs to.
 */
class SystemRunStatusNotifier(
    context: Context,
) : RunStatusNotifier {
    private val applicationContext = context.applicationContext
    private val notificationManager =
        applicationContext.getSystemService(NotificationManager::class.java)

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    applicationContext.getString(R.string.run_status_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun postTerminal(
        run: Run,
        state: RunPresentationState,
        connectionId: ConnectionId,
    ) {
        val text = state.notificationTextRes()?.let(applicationContext::getString) ?: return

        @Suppress("DEPRECATION")
        val builder =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(applicationContext, CHANNEL_ID)
            } else {
                Notification.Builder(applicationContext)
            }
        val contentIntent =
            applicationContext.launchIntent()?.apply {
                putExtra(RUN_STATUS_NOTIFICATION_EXTRA_CONNECTION_ID, connectionId.value)
                putExtra(RUN_STATUS_NOTIFICATION_EXTRA_SESSION_ID, run.sessionId.value)
            }
        val notification =
            builder
                .setSmallIcon(R.drawable.ic_run_status_notification)
                .setContentTitle(applicationContext.getString(R.string.run_status_notification_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .apply {
                    if (contentIntent != null) {
                        setContentIntent(
                            PendingIntent.getActivity(
                                applicationContext,
                                pendingIntentRequestCode(connectionId, run),
                                contentIntent,
                                PendingIntent.FLAG_IMMUTABLE,
                            ),
                        )
                    }
                }.build()
        notificationManager.notify(connectionId.value, run.id.value.hashCode(), notification)
    }

    private fun Context.launchIntent() = packageManager.getLaunchIntentForPackage(packageName)

    private fun pendingIntentRequestCode(
        connectionId: ConnectionId,
        run: Run,
    ): Int = (connectionId.value + "|" + run.id.value).hashCode()

    private fun RunPresentationState.notificationTextRes(): Int? =
        when (this) {
            RunPresentationState.SUCCEEDED -> R.string.run_status_notification_succeeded
            RunPresentationState.FAILED -> R.string.run_status_notification_failed
            RunPresentationState.STARTING,
            RunPresentationState.RUNNING,
            RunPresentationState.COMPLETING,
            RunPresentationState.CANCELLED,
            RunPresentationState.UNCERTAIN,
            -> null
        }

    private companion object {
        const val CHANNEL_ID = "run_status"
    }
}
