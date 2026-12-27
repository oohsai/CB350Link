package io.github.oohsai.cb350link

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.os.Bundle
import io.github.oohsai.cb350link.MapsArrows.Companion.drawable

/**
 * Stands in for Google Maps: posts a navigation notification with an arrow from the installed Maps app.
 * Arguments: "title" and "arrow". With no title, it checks every Maps arrow and removes the notification.
 */
class TurnPoster : Instrumentation() {
    private lateinit var arguments: Bundle

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        this.arguments = arguments
        start()
    }

    override fun onStart() {
        val answer = try {
            arguments.getString("title")?.let { post(it, arguments.getString("arrow")!!) } ?: check()
        } catch (failure: Exception) {
            "FAIL $failure"
        }
        finish(Activity.RESULT_OK, Bundle().apply { putString("answer", answer) })
    }

    private val maps get() = targetContext.packageManager.getResourcesForApplication(MapsArrows.PACKAGE)
    private val notifications get() = targetContext.getSystemService(NotificationManager::class.java)

    private fun post(title: String, arrow: String): String {
        val drawable = maps.drawable(arrow) ?: return "FAIL Maps has no $arrow"
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 96, 96)
        drawable.draw(Canvas(bitmap))
        notifications.createNotificationChannel(NotificationChannel("turns", "Turns", NotificationManager.IMPORTANCE_LOW))
        notifications.notify(
            99,
            Notification.Builder(targetContext, "turns")
                .setCategory(Notification.CATEGORY_NAVIGATION)
                .setSmallIcon(R.drawable.ic_navigation)
                .setLargeIcon(Icon.createWithBitmap(bitmap))
                .setContentTitle(title)
                .build(),
        )
        return "posted"
    }

    private fun check(): String {
        notifications.cancel(99)
        val arrows = MapsArrows(targetContext)
        val angles = listOf("sharp_right", "normal_right", "slight_right", "straight", "slight_left", "normal_left", "sharp_left", "u_turn")
        val others = listOf(
            "straight", "name_change", "depart", "merge", "merge_left", "merge_right", "destination", "destination_left",
            "destination_right", "u_turn_left", "u_turn_right", "on_ramp_u_turn_left", "on_ramp_u_turn_right",
            "roundabout_exit_cw", "roundabout_exit_ccw", "roundabout_enter_cw", "roundabout_enter_ccw",
        ) + angles.flatMap { listOf("roundabout_enter_and_exit_cw_$it", "roundabout_enter_and_exit_ccw_$it") }
        val expected = MapsArrows.NAMES.flatMap { listOf("${it}_left" to Turn.LEFT, "${it}_right" to Turn.RIGHT) } +
            others.map { it to Turn.OTHER }
        val found = expected.mapNotNull { (name, turn) -> maps.drawable(name)?.let { Triple(name, turn, arrows.turn(it)) } }
        val wrong = found.filter { it.second != it.third }
        val version = targetContext.packageManager.getPackageInfo(MapsArrows.PACKAGE, 0).versionName
        return "${if (wrong.isEmpty()) "checked" else "FAIL"} ${found.size} of ${expected.size} arrows, Maps $version, wrong: $wrong, " +
            "missing: ${expected.map { it.first } - found.map { it.first }.toSet()}"
    }
}
