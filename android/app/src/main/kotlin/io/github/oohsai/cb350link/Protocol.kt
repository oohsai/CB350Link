package io.github.oohsai.cb350link

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID

/** The parts of Honda's meter protocol that the CB350 needs. See docs/PROTOCOL.md. */
object Meter {
    val ASSIGNMENT_SERVICE: UUID = UUID.fromString("f0746e98-61d6-4570-be7e-7635c65c21cb")
    val ASSIGNMENT_CONTROL: UUID = UUID.fromString("4f5fbe6b-474b-4820-833f-95bfbf525d9f")
    val DATA_SERVICE: UUID = UUID.fromString("8536e103-6771-4d4b-9702-287cb5e1340f")
    val DATA_CONTROL: UUID = UUID.fromString("d2e23443-f1ad-4293-a70b-a9fd163f7b00")
    val BUTTONS: UUID = UUID.fromString("6c060578-d1d9-460a-b86f-eb97f01b2227")
    val NOTIFY_CONFIG: UUID = sig(0x2902)

    /** The phone offers these. The meter sets its clock from them. */
    val TIME_SERVICE: UUID = sig(0x1805)
    val CURRENT_TIME: UUID = sig(0x2A2B)
    val LOCAL_TIME_INFO: UUID = sig(0x2A0F)

    private fun sig(id: Int) = UUID.fromString("%08x-0000-1000-8000-00805f9b34fb".format(id))

    /** The CB350 pads its name with NUL characters. */
    fun cleanName(name: String?): String? = name?.takeWhile { it in ' '..'~' }?.trim()?.ifEmpty { null }

    fun isMeter(name: String?) = name?.startsWith("HONDA BTU", ignoreCase = true) == true

    fun phoneModeRequest(id: Int) = byteArrayOf(0x0A, id.toByte())

    /** Shows exactly these icons and turns the others off. */
    fun showIcons(icons: Set<MeterIcon>, id: Int) =
        byteArrayOf(0x03, id.toByte(), 0, icons.fold(0) { bits, icon -> bits or icon.bit }.toByte())

    fun currentTime(time: LocalDateTime): ByteArray =
        ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(time.year.toShort())
            .put(time.monthValue.toByte())
            .put(time.dayOfMonth.toByte())
            .put(time.hour.toByte())
            .put(time.minute.toByte())
            .put(time.second.toByte())
            .put(time.dayOfWeek.value.toByte())
            .put(0) // fractions of a second
            .put(1) // adjust reason: set by hand
            .array()

    fun localTimeInfo(offset: ZoneOffset) = byteArrayOf((offset.totalSeconds / 900).toByte(), 0)
}

/** The four phone icons on the CB350's LCD. The protocol has two more, but the LCD has no segments for them. */
enum class MeterIcon(val bit: Int) {
    PHONE(0x01), NAVIGATION(0x02), MUSIC(0x04), MESSAGE(0x08)
}

/** One byte per press. The meter itself tells a press from a hold. */
enum class MeterButton(val code: Int) {
    UP(1), DOWN(2), LEFT(3), RIGHT(4), HOLD_DOWN(7), HOLD_LEFT(8), PHONE_MODE_ON(9), PHONE_MODE_OFF(10);

    companion object {
        fun of(code: Int) = entries.firstOrNull { it.code == code }
    }
}

/** Registers the button functions, one frame at a time. The meter forgets them at ignition-off. */
class Registration {
    sealed interface Step {
        data object Next : Step
        data object Finished : Step
        data object Ignored : Step
        data class Rejected(val status: Int) : Step
    }

    private val remaining = ArrayDeque(FRAMES)
    val current: ByteArray? get() = remaining.firstOrNull()

    /** Result: command, request ID low, request ID high, status. 1 = OK, 13 = already registered. */
    fun receive(result: ByteArray): Step {
        val sent = current ?: return Step.Ignored
        if (result.size < 4 || result.contentEquals(sent) || (0..2).any { result[it] != sent[it] }) return Step.Ignored
        val status = result[3].toInt()
        if (status != 1 && status != 13) return Step.Rejected(status)
        remaining.removeFirst()
        return if (remaining.isEmpty()) Step.Finished else Step.Next
    }

    companion object {
        val END = byteArrayOf(0x03)

        /** Volume up and down go out as keyboard usages 0x80/0x81, everything else as a notification (0x02). */
        val FRAMES: List<ByteArray> =
            (listOf(listOf(5, 1, 7, 0x80, 0), listOf(6, 1, 7, 0x81, 0)) + listOf(1, 2, 3, 4, 7, 8, 9, 10).map { listOf(it, 2) })
                .mapIndexed { index, function -> (listOf(1, index + 1, 0) + function).map(Int::toByte).toByteArray() }
    }
}

fun ByteArray.hex() = joinToString(" ") { "%02X".format(it) }
