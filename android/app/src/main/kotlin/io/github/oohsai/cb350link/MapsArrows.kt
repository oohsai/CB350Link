package io.github.oohsai.cb350link

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable

/**
 * Google Maps gives the direction only as a picture, which is one of its own drawings.
 * This class compares the picture with the left and right arrows in the installed Maps app.
 */
class MapsArrows(private val context: Context) {
    private val known by lazy {
        val maps = try {
            context.packageManager.getResourcesForApplication(PACKAGE)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        val arrows = if (maps == null) emptyList() else NAMES.flatMap { name ->
            listOf(Turn.LEFT to "${name}_left", Turn.RIGHT to "${name}_right").mapNotNull { (turn, drawable) ->
                maps.drawable(drawable)?.let(::shape)?.let { turn to it }
            }
        }
        arrows.also { Dash.note("Google Maps arrows found: ${it.size} of ${NAMES.size * 2}") }
    }

    fun turn(picture: Drawable): Turn = shape(picture)?.let { matchTurn(it, known) } ?: Turn.OTHER

    private fun shape(drawable: Drawable): Shape? {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, SIZE, SIZE)
        drawable.draw(Canvas(bitmap))
        val pixels = IntArray(SIZE * SIZE)
        bitmap.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        return Shape.of(pixels, SIZE)
    }

    companion object {
        const val PACKAGE = "com.google.android.apps.maps"
        private const val SIZE = 128

        val NAMES = listOf("turn_slight", "turn_normal", "turn_sharp", "keep", "fork") +
            listOf("on_ramp", "off_ramp").flatMap { ramp -> listOf("slight", "normal", "sharp", "keep").map { "${ramp}_$it" } }

        /** Null if this version of Maps does not have the drawing. */
        @Suppress("DiscouragedApi")
        fun Resources.drawable(name: String): Drawable? =
            getIdentifier("maneuver_$name", "drawable", PACKAGE).takeIf { it != 0 }?.let { getDrawable(it, null) }
    }
}
