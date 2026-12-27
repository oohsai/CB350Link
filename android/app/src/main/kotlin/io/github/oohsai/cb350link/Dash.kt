package io.github.oohsai.cb350link

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.BatteryManager
import android.os.SystemClock
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** State that the service, the notification watcher and the screen share. Main thread only. */
object Dash {
    var state: MeterLink.State? = null
    var problem: String? = null
    var phoneMode = false
    var connectedAt: Long? = null

    var unreadMessage = false
    var navigating = false
    var turnMetres: Int? = null
    var turn = Turn.OTHER

    val log = ArrayDeque<String>()

    fun note(text: String) {
        log.addLast("${LocalTime.now().truncatedTo(ChronoUnit.SECONDS)}  $text")
        if (log.size > 1000) log.removeFirst()
    }

    fun phone(context: Context): Phone {
        val audio = context.getSystemService(AudioManager::class.java)
        val battery = context.getSystemService(BatteryManager::class.java)
        return Phone(
            now = LocalDateTime.now(),
            rideMinutes = connectedAt?.let { ((SystemClock.elapsedRealtime() - it) / 60_000).toInt() } ?: 0,
            battery = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            ringing = audio.mode == AudioManager.MODE_RINGTONE,
            inCall = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION,
            music = audio.isMusicActive,
            message = unreadMessage,
            navigating = navigating,
            turnMetres = turnMetres,
            turn = turn,
        )
    }
}

/** Saved choices. */
class Store(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var bike: String?
        get() = prefs.getString("bike", null)
        set(value) = prefs.edit().putString("bike", value).putBoolean("clockFollowed", false).apply()

    var clockFollowed: Boolean
        get() = prefs.getBoolean("clockFollowed", false)
        set(value) = prefs.edit().putBoolean("clockFollowed", value).apply()

    var settings: Settings
        get() = Settings(
            face = Face.valueOf(prefs.getString("face", Face.TIME.name)!!),
            custom = Digits(prefs.getInt("hour", 3), prefs.getInt("minute", 50)),
            showTurns = prefs.getBoolean("turns", true),
            icons = MeterIcon.entries.associateWith { IconMode.valueOf(prefs.getString(it.name, IconMode.AUTO.name)!!) },
        )
        set(value) {
            val edit = prefs.edit()
                .putString("face", value.face.name)
                .putInt("hour", value.custom.hour)
                .putInt("minute", value.custom.minute)
                .putBoolean("turns", value.showTurns)
            value.icons.forEach { (icon, mode) -> edit.putString(icon.name, mode.name) }
            edit.apply()
        }
}
