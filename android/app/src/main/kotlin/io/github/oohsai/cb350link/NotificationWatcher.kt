package io.github.oohsai.cb350link

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Finds unread messages, and the distance and direction of the next turn. Keeps no text, and the app has no internet permission. */
class NotificationWatcher : NotificationListenerService() {
    private val arrows by lazy { MapsArrows(this) }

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
        val texts = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT)
            .mapNotNull { navigation?.extras?.getCharSequence(it)?.toString() }
        Dash.turnMetres = texts.firstNotNullOfOrNull(::parseMetres)
        val turn = texts.firstNotNullOfOrNull(::parseTurn)
            ?: navigation?.getLargeIcon()?.loadDrawable(this)?.let(arrows::turn)
            ?: Turn.OTHER
        if (turn != Dash.turn) Dash.note("Next turn: $turn")
        Dash.turn = turn
    }
}
