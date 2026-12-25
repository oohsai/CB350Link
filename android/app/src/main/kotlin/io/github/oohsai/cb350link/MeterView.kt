package io.github.oohsai.cb350link

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** The part of the CB350's LCD that a phone can change, laid out as on the bike. */
class MeterView(context: Context) : View(context) {
    var shown: Shown? = null
        set(value) {
            if (field?.digits == value?.digits && field?.icons == value?.icons) return
            field = value
            contentDescription = value?.let {
                "Meter shows ${it.digits}. Icons on: ${it.icons.joinToString { icon -> icon.label }.ifEmpty { "none" }}"
            }
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val pictures = MeterIcon.entries.associateWith { context.getDrawable(it.picture)!!.mutate() }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(width, (width * HEIGHT / WIDTH).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val shown = shown ?: return
        canvas.scale(width / WIDTH, width / WIDTH)
        paint.color = Palette.LCD
        path.reset()
        path.moveTo(14f, 0f)
        path.lineTo(WIDTH, 0f)
        path.lineTo(WIDTH, 72f)
        path.lineTo(WIDTH - 62f, HEIGHT)
        path.lineTo(14f, HEIGHT)
        path.quadTo(0f, HEIGHT, 0f, HEIGHT - 14f)
        path.lineTo(0f, 14f)
        path.quadTo(0f, 0f, 14f, 0f)
        canvas.drawPath(path, paint)

        val (hour, minute) = shown.digits
        // The first digit of the LCD can only be a 1.
        segment(canvas, -6f, 1, hour >= 10)
        segment(canvas, -6f, 2, hour >= 10)
        digit(canvas, 52f, hour % 10)
        paint.color = Palette.LIT
        canvas.drawCircle(107f, 55f, 4f, paint)
        canvas.drawCircle(107f, 85f, 4f, paint)
        digit(canvas, 120f, minute / 10)
        digit(canvas, 174f, minute % 10)

        icon(canvas, MeterIcon.PHONE, 242f, 28f)
        icon(canvas, MeterIcon.NAVIGATION, 288f, 28f)
        icon(canvas, MeterIcon.MESSAGE, 242f, 76f)
        icon(canvas, MeterIcon.MUSIC, 286f, 74f)
    }

    private fun icon(canvas: Canvas, icon: MeterIcon, x: Float, y: Float) {
        val picture = pictures.getValue(icon)
        picture.setTint(if (icon in shown!!.icons) Palette.LIT else Palette.UNLIT)
        picture.setBounds(x.toInt(), y.toInt(), x.toInt() + 36, y.toInt() + 36)
        picture.draw(canvas)
    }

    private fun digit(canvas: Canvas, x: Float, value: Int) {
        for (segment in 0..6) segment(canvas, x, segment, SEGMENTS[value] shr segment and 1 == 1)
    }

    /** Segments a to g, as 0 to 6: top, top right, bottom right, bottom, bottom left, top left, middle. */
    private fun segment(canvas: Canvas, x: Float, index: Int, lit: Boolean) {
        paint.color = if (lit) Palette.LIT else Palette.UNLIT
        val top = 30f
        when (index) {
            0 -> bar(canvas, x, top, horizontal = true)
            1 -> bar(canvas, x + LENGTH, top, horizontal = false)
            2 -> bar(canvas, x + LENGTH, top + LENGTH, horizontal = false)
            3 -> bar(canvas, x, top + 2 * LENGTH, horizontal = true)
            4 -> bar(canvas, x, top + LENGTH, horizontal = false)
            5 -> bar(canvas, x, top, horizontal = false)
            6 -> bar(canvas, x, top + LENGTH, horizontal = true)
        }
    }

    private fun bar(canvas: Canvas, x: Float, y: Float, horizontal: Boolean) {
        val gap = 1.5f
        val half = 4.5f
        val along = floatArrayOf(gap, gap + half, LENGTH - gap - half, LENGTH - gap, LENGTH - gap - half, gap + half)
        val across = floatArrayOf(0f, -half, -half, 0f, half, half)
        path.reset()
        for (i in along.indices) {
            val px = x + if (horizontal) along[i] else across[i]
            val py = y + if (horizontal) across[i] else along[i]
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private companion object {
        const val WIDTH = 340f
        const val HEIGHT = 140f
        const val LENGTH = 40f
        val SEGMENTS = intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F)
    }
}

object Palette {
    const val PAGE = 0xFF15181B.toInt()
    const val LCD = 0xFF050607.toInt()
    const val CONTROL = 0xFF262B30.toInt()
    const val LIT = 0xFFF3F6F4.toInt()
    const val UNLIT = 0xFF181B1D.toInt()
    const val QUIET = 0xFFA6AEB5.toInt()
    const val LAMP = 0xFFFFDE9E.toInt()
}

val MeterIcon.label
    get() = when (this) {
        MeterIcon.PHONE -> "Calls"
        MeterIcon.NAVIGATION -> "Navigation"
        MeterIcon.MUSIC -> "Music"
        MeterIcon.MESSAGE -> "Messages"
    }

val MeterIcon.picture
    get() = when (this) {
        MeterIcon.PHONE -> R.drawable.ic_phone
        MeterIcon.NAVIGATION -> R.drawable.ic_navigation
        MeterIcon.MUSIC -> R.drawable.ic_music
        MeterIcon.MESSAGE -> R.drawable.ic_message
    }
