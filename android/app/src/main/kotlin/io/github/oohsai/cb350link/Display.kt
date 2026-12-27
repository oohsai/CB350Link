package io.github.oohsai.cb350link

import java.time.LocalDateTime
import kotlin.math.roundToInt

/** What the clock digits show. */
enum class Face {
    TIME, DATE, RIDE, BATTERY, CUSTOM;

    fun next() = entries[(ordinal + 1) % entries.size]
}

enum class IconMode { AUTO, ON, BLINK, OFF }

/** The CB350's clock is 12-hour: it can show 1:00 to 12:59 and nothing else. */
data class Digits(val hour: Int, val minute: Int) {
    init {
        require(hour in 1..12 && minute in 0..59)
    }

    override fun toString() = "%d:%02d".format(hour, minute)

    companion object {
        /** The clock has no zero hour, so 12 on the left stands for 0. */
        private fun left(value: Int) = if (value == 0) 12 else value

        fun of(time: LocalDateTime) = Digits(left(time.hour % 12), time.minute)

        /** Hours and minutes. */
        fun ofMinutes(total: Int) = Digits(left(total / 60 % 12), total % 60)

        /** Tens on the left, ones on the right: 87 is 8:07 and 100 is 10:00. */
        fun ofNumber(number: Int) = number.coerceIn(0, 119).let { Digits(left(it / 10), it % 10) }

        /** Hundreds of metres on the left, in steps of 50 m. The last digit is the turn: 3:51 is left in 350 m. Null from 1 km. */
        fun ofMetres(metres: Int, turn: Turn): Digits? {
            val rounded = (metres / 50.0).roundToInt() * 50
            return if (rounded >= 1000) null else Digits(left(rounded / 100), rounded % 100 + turn.mark)
        }
    }
}

data class Settings(
    val face: Face = Face.TIME,
    val custom: Digits = Digits(3, 50),
    val showTurns: Boolean = true,
    val icons: Map<MeterIcon, IconMode> = emptyMap(),
)

/** What the phone knows right now. */
data class Phone(
    val now: LocalDateTime,
    val rideMinutes: Int = 0,
    val battery: Int = 0,
    val ringing: Boolean = false,
    val inCall: Boolean = false,
    val music: Boolean = false,
    val message: Boolean = false,
    val navigating: Boolean = false,
    val turnMetres: Int? = null,
    val turn: Turn = Turn.OTHER,
)

data class Shown(val time: LocalDateTime, val realTime: Boolean, val icons: Set<MeterIcon>) {
    val digits get() = Digits.of(time)
}

fun show(settings: Settings, phone: Phone): Shown {
    val turn = phone.turnMetres?.takeIf { settings.showTurns && phone.navigating }?.let { Digits.ofMetres(it, phone.turn) }
    val digits = turn ?: when (settings.face) {
        Face.TIME -> null
        Face.DATE -> Digits(phone.now.monthValue, phone.now.dayOfMonth)
        Face.RIDE -> Digits.ofMinutes(phone.rideMinutes)
        Face.BATTERY -> Digits.ofNumber(phone.battery)
        Face.CUSTOM -> settings.custom
    }
    val blinkOn = phone.now.second % 2 == 0
    val icons = MeterIcon.entries.filter { icon ->
        when (settings.icons[icon] ?: IconMode.AUTO) {
            IconMode.ON -> true
            IconMode.OFF -> false
            IconMode.BLINK -> blinkOn
            IconMode.AUTO -> when (icon) {
                MeterIcon.PHONE -> phone.inCall || (phone.ringing && blinkOn)
                MeterIcon.NAVIGATION -> phone.navigating
                MeterIcon.MUSIC -> phone.music
                MeterIcon.MESSAGE -> phone.message
            }
        }
    }.toSet()
    // Seconds stay at zero, so the meter's own clock does not move the digits before the next update.
    val time = digits?.let { phone.now.toLocalDate().atTime(it.hour, it.minute) }
    return Shown(time ?: phone.now, realTime = time == null, icons)
}

private val DISTANCE = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)\b""", RegexOption.IGNORE_CASE)

/** The first distance in a navigation notification, such as "350 m" or "1.2 km". */
fun parseMetres(text: String): Int? = DISTANCE.find(text)?.let { match ->
    val (number, unit) = match.destructured
    (number.replace(',', '.').toDouble() * if (unit.equals("km", ignoreCase = true)) 1000 else 1).roundToInt()
}
