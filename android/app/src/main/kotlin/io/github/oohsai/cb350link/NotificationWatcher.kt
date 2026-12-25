package io.github.oohsai.cb350link

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Finds unread messages and the distance to the next turn. Keeps no text, and the app has no internet permission. */
class NotificationWatcher : NotificationListenerService() {
    override fun onListenerConnected() = update()

    override fun onNotificationPosted(posted: StatusBarNotification) = update()

    override fun onNotificationRemoved(removed: StatusBarNotification) = update()

    override fun onListenerDisconnected() {
        Dash.unreadMessage = false
        Dash.navigating = false
        Dash.turnMetres = null
    }

    private fun update() {
        val active = activeNotifications?.map { it.notification } ?: return
        Dash.unreadMessage = active.any { it.category == Notification.CATEGORY_MESSAGE }
        val navigation = active.firstOrNull { it.category == Notification.CATEGORY_NAVIGATION }
        Dash.navigating = navigation != null
        Dash.turnMetres = navigation?.extras?.let { extras ->
            listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT)
                .firstNotNullOfOrNull { key -> extras.getCharSequence(key)?.let { parseMetres(it.toString()) } }
        }
    }
}
