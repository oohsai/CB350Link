package io.github.oohsai.cb350link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TurnTest {
    private val left = listOf(
        "..#.....",
        ".##.....",
        "########",
        "########",
        ".##...##",
        "..#...##",
        "......##",
        "......##",
    )
    private val right = left.map { it.reversed() }
    private val straight = listOf("...##...", "..####..", ".######.", "...##...", "...##...", "...##...", "...##...", "...##...")

    /** Draws the arrow on a 128-pixel picture. */
    private fun shape(arrow: List<String>, scale: Int = 16, x: Int = 0, y: Int = 0) = Shape.of(
        IntArray(128 * 128) { pixel ->
            val cell = arrow.getOrNull((pixel / 128 - y).floorDiv(scale))?.getOrNull((pixel % 128 - x).floorDiv(scale))
            if (cell == '#') 0xFF202020.toInt() else 0x20FFFFFF
        },
        128,
    )!!

    private val known = listOf(Turn.LEFT to shape(left), Turn.RIGHT to shape(right))

    @Test
    fun `arrows match at any size and position`() {
        assertEquals(Turn.LEFT, matchTurn(shape(left), known))
        assertEquals(Turn.RIGHT, matchTurn(shape(right), known))
        assertEquals(Turn.LEFT, matchTurn(shape(left, scale = 9, x = 30, y = 11), known))
        assertEquals(Turn.RIGHT, matchTurn(shape(right, scale = 11, x = 5, y = 38), known))
    }

    @Test
    fun `a doubtful arrow is never left or right`() {
        assertEquals(Turn.OTHER, matchTurn(shape(straight), known))
        assertEquals(Turn.OTHER, matchTurn(shape(left), emptyList()))
        assertEquals(Turn.OTHER, matchTurn(shape(left), listOf(Turn.LEFT to shape(left), Turn.RIGHT to shape(left))))
        assertNull(Shape.of(IntArray(128 * 128), 128))
    }

    @Test
    fun `turns in navigation text`() {
        assertEquals(Turn.LEFT, parseTurn("Turn left onto MG Road"))
        assertEquals(Turn.RIGHT, parseTurn("Use the left lane to turn right"))
        assertEquals(Turn.RIGHT, parseTurn("Slight right"))
        assertNull(parseTurn("350 m · Left Bank Road"))
        assertNull(parseTurn("Make a U-turn"))
    }
}
