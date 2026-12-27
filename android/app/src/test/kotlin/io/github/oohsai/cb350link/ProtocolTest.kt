package io.github.oohsai.cb350link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class ProtocolTest {
    @Test
    fun `ten button frames in RoadSync's order, without colours`() {
        assertEquals(
            listOf(
                "01 01 00 05 01 07 80 00", "01 02 00 06 01 07 81 00", "01 03 00 01 02", "01 04 00 02 02",
                "01 05 00 03 02", "01 06 00 04 02", "01 07 00 07 02", "01 08 00 08 02", "01 09 00 09 02", "01 0A 00 0A 02",
            ),
            Registration.FRAMES.map { it.hex() },
        )
    }

    @Test
    fun `registration runs to the end when a frame is already registered`() {
        val registration = Registration()
        repeat(9) { index ->
            val status: Byte = if (index == 3) 13 else 1
            assertEquals(Registration.Step.Next, registration.receive(registration.current!!.copyOf(3) + status))
        }
        assertEquals(Registration.Step.Finished, registration.receive(byteArrayOf(1, 10, 0, 1)))
        assertNull(registration.current)
        assertEquals(Registration.Step.Ignored, registration.receive(byteArrayOf(1, 10, 0, 1)))
    }

    @Test
    fun `echoes, other results and short results are ignored, refusals are reported`() {
        val registration = Registration()
        assertEquals(Registration.Step.Ignored, registration.receive(registration.current!!))
        assertEquals(Registration.Step.Ignored, registration.receive(byteArrayOf(1, 9, 0, 1)))
        assertEquals(Registration.Step.Ignored, registration.receive(byteArrayOf(1, 1)))
        assertEquals(Registration.Step.Rejected(12), registration.receive(byteArrayOf(1, 1, 0, 12, 3)))
        assertArrayEquals(Registration.FRAMES[0], registration.current)
    }

    @Test
    fun `icon and phone mode commands`() {
        assertEquals("03 05 00 06", Meter.showIcons(setOf(MeterIcon.MUSIC, MeterIcon.NAVIGATION), 5).hex())
        assertEquals("03 FF 00 0F", Meter.showIcons(MeterIcon.entries.toSet(), 255).hex())
        assertEquals("03 01 00 00", Meter.showIcons(emptySet(), 1).hex())
        assertEquals("0A 07", Meter.phoneModeRequest(7).hex())
    }

    @Test
    fun `time frames`() {
        // Friday 25 December 2026, 15:50:09
        assertEquals("EA 07 0C 19 0F 32 09 05 00 01", Meter.currentTime(LocalDateTime.of(2026, 12, 25, 15, 50, 9)).hex())
        assertEquals("16 00", Meter.localTimeInfo(ZoneOffset.ofHoursMinutes(5, 30)).hex())
        assertEquals("EC 00", Meter.localTimeInfo(ZoneOffset.ofHours(-5)).hex())
    }

    @Test
    fun `button codes recorded on a CB350RS`() {
        val codes = mapOf(
            1 to MeterButton.UP, 2 to MeterButton.DOWN, 3 to MeterButton.LEFT, 4 to MeterButton.RIGHT,
            7 to MeterButton.HOLD_DOWN, 8 to MeterButton.HOLD_LEFT, 9 to MeterButton.PHONE_MODE_ON, 10 to MeterButton.PHONE_MODE_OFF,
        )
        for (code in 0..11) assertEquals(codes[code], MeterButton.of(code))
    }

    @Test
    fun `meter name`() {
        assertEquals("HONDA BTU 2040", Meter.cleanName("HONDA BTU 2040\u0000\u0000"))
        assertNull(Meter.cleanName("\u0000"))
        assertTrue(Meter.isMeter("HONDA BTU 2040\u0000\u0000"))
        assertFalse(Meter.isMeter("Honda Civic"))
        assertFalse(Meter.isMeter(null))
    }
}
