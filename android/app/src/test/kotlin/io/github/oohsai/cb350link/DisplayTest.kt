package io.github.oohsai.cb350link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class DisplayTest {
    private val evenSecond = LocalDateTime.of(2026, 12, 25, 15, 50, 8)
    private val phone = Phone(evenSecond, rideMinutes = 83, battery = 87)

    private fun digits(settings: Settings, phone: Phone = this.phone) = show(settings, phone).digits.toString()

    @Test
    fun `each face`() {
        assertEquals("3:50", digits(Settings(Face.TIME)))
        assertEquals("12:25", digits(Settings(Face.DATE)))
        assertEquals("1:23", digits(Settings(Face.RIDE)))
        assertEquals("8:07", digits(Settings(Face.BATTERY)))
        assertEquals("11:11", digits(Settings(Face.CUSTOM, custom = Digits(11, 11))))
    }

    @Test
    fun `twelve stands for zero`() {
        assertEquals("12:05", Digits.ofMinutes(5).toString())
        assertEquals("12:00", Digits.ofMinutes(12 * 60).toString())
        assertEquals("12:09", Digits.ofNumber(9).toString())
        assertEquals("12:50", Digits.ofMetres(40, Turn.RIGHT).toString())
        assertEquals("12:15", Digits.of(LocalDateTime.of(2026, 1, 1, 0, 15)).toString())
    }

    @Test
    fun `every value stays on the 12-hour clock`() {
        for (percent in 0..100) Digits.ofNumber(percent)
        for (minutes in 0..3000) Digits.ofMinutes(minutes)
        for (metres in 0..5000) for (turn in Turn.entries) Digits.ofMetres(metres, turn)
        assertEquals("10:00", Digits.ofNumber(100).toString())
    }

    @Test
    fun `only real time runs, other digits stand still`() {
        assertTrue(show(Settings(Face.TIME), phone).realTime)
        assertEquals(evenSecond, show(Settings(Face.TIME), phone).time)
        val battery = show(Settings(Face.BATTERY), phone)
        assertFalse(battery.realTime)
        assertEquals(LocalDateTime.of(2026, 12, 25, 8, 7, 0), battery.time)
    }

    @Test
    fun `the next turn replaces the face within 1 km while navigating`() {
        val near = phone.copy(navigating = true, turnMetres = 350, turn = Turn.RIGHT)
        assertEquals("3:50", digits(Settings(Face.BATTERY), near))
        assertEquals("8:07", digits(Settings(Face.BATTERY), near.copy(turnMetres = 1200)))
        assertEquals("8:07", digits(Settings(Face.BATTERY), near.copy(navigating = false)))
        assertEquals("8:07", digits(Settings(Face.BATTERY, showTurns = false), near))
        assertEquals("9:50", Digits.ofMetres(974, Turn.RIGHT).toString())
        assertNull(Digits.ofMetres(975, Turn.RIGHT))
    }

    @Test
    fun `the last digit is the direction`() {
        val near = phone.copy(navigating = true, turnMetres = 350)
        assertEquals("3:51", digits(Settings(), near.copy(turn = Turn.LEFT)))
        assertEquals("3:50", digits(Settings(), near.copy(turn = Turn.RIGHT)))
        assertEquals("3:55", digits(Settings(), near))
        assertEquals("3:01", Digits.ofMetres(300, Turn.LEFT).toString())
        assertEquals("12:01", Digits.ofMetres(0, Turn.LEFT).toString())
    }

    @Test
    fun `distances in navigation text`() {
        assertEquals(350, parseMetres("350 m"))
        assertEquals(1200, parseMetres("1.2 km · Turn left onto MG Road"))
        assertEquals(1500, parseMetres("In 1,5 km"))
        assertNull(parseMetres("5 min"))
        assertNull(parseMetres("Turn left onto 80 Feet Road"))
    }

    @Test
    fun `automatic icons follow the phone`() {
        assertEquals(emptySet<MeterIcon>(), show(Settings(), phone).icons)
        val busy = phone.copy(ringing = true, music = true, message = true, navigating = true)
        assertEquals(MeterIcon.entries.toSet(), show(Settings(), busy).icons)
        assertFalse(MeterIcon.PHONE in show(Settings(), busy.copy(now = evenSecond.plusSeconds(1))).icons)
        assertTrue(MeterIcon.PHONE in show(Settings(), phone.copy(inCall = true, now = evenSecond.plusSeconds(1))).icons)
    }

    @Test
    fun `manual icons ignore the phone`() {
        val settings = Settings(
            icons = mapOf(
                MeterIcon.PHONE to IconMode.ON, MeterIcon.MUSIC to IconMode.OFF, MeterIcon.MESSAGE to IconMode.BLINK,
            ),
        )
        val playing = phone.copy(music = true)
        assertEquals(setOf(MeterIcon.PHONE, MeterIcon.MESSAGE), show(settings, playing).icons)
        assertEquals(setOf(MeterIcon.PHONE), show(settings, playing.copy(now = evenSecond.plusSeconds(1))).icons)
    }

    @Test
    fun `left button goes through every face`() {
        assertEquals(Face.entries, generateSequence(Face.TIME, Face::next).take(Face.entries.size).toList())
        assertEquals(Face.TIME, Face.CUSTOM.next())
    }
}
