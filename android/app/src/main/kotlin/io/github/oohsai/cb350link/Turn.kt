package io.github.oohsai.cb350link

/** Where the next turn goes, and the last clock digit that says so. OTHER also means "not sure". */
enum class Turn(val mark: Int) { RIGHT(0), LEFT(1), OTHER(5) }

private val TURN = Regex("""\b(?:turn|keep|bear|slight|sharp) (left|right)\b""", RegexOption.IGNORE_CASE)

/** The turn in an instruction such as "Turn left onto MG Road". A street name alone never counts. */
fun parseTurn(text: String): Turn? =
    TURN.find(text)?.let { if (it.groupValues[1].equals("left", ignoreCase = true)) Turn.LEFT else Turn.RIGHT }

/** The outline of an arrow on a small grid. The size and position of the arrow in its picture do not matter. */
class Shape private constructor(private val cells: BooleanArray) {
    fun difference(other: Shape) = cells.indices.count { cells[it] != other.cells[it] }

    companion object {
        private const val GRID = 32

        /** Null if the picture is empty. The pixels are ARGB. */
        fun of(pixels: IntArray, width: Int): Shape? {
            val solid = pixels.indices.filter { pixels[it] ushr 24 >= 128 }
            if (solid.isEmpty()) return null
            val left = solid.minOf { it % width }
            val right = solid.maxOf { it % width }
            val top = solid.first() / width
            val bottom = solid.last() / width
            val side = maxOf(right - left, bottom - top) + 1
            val startX = (left + right + 1 - side) / 2.0
            val startY = (top + bottom + 1 - side) / 2.0
            return Shape(BooleanArray(GRID * GRID) { cell ->
                val x = (startX + (cell % GRID + 0.5) * side / GRID).toInt()
                val y = (startY + (cell / GRID + 0.5) * side / GRID).toInt()
                x in left..right && y in top..bottom && pixels[y * width + x] ushr 24 >= 128
            })
        }
    }
}

/** Different arrows differ in many more cells, so an arrow that is not in the list matches nothing. */
private const val MAX_DIFFERENCE = 10

fun matchTurn(arrow: Shape, known: List<Pair<Turn, Shape>>): Turn {
    val near = known.map { (turn, shape) -> turn to arrow.difference(shape) }.filter { it.second <= MAX_DIFFERENCE }
    return near.map { it.first }.distinct().singleOrNull() ?: Turn.OTHER
}
