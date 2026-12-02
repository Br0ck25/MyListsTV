package tv.myliststv.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import tv.myliststv.launcher.R

/** The poster of a folder, drive or share that has none: a folder icon over a colour the name picks (the same name always gets the same colour), with the name on it. */
class FolderArt(private val ctx: Context, private val name: String) : Drawable() {
    private val hue = (Math.floorMod(name.lowercase().hashCode(), 360)).toFloat()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.TEXT; typeface = Typeface.DEFAULT_BOLD }
    private val icon = ctx.getDrawable(R.drawable.ic_folder)?.mutate()?.apply { setTint(Ui.TEXT) }

    override fun draw(canvas: Canvas) {
        val b = bounds; val w = b.width(); val h = b.height()
        if (w <= 0 || h <= 0) return
        fill.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.55f)), Color.HSVToColor(floatArrayOf((hue + 30f) % 360f, 0.65f, 0.28f)), Shader.TileMode.CLAMP)
        canvas.save(); canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill)
        val s = minOf(w, h).toFloat()
        val pad = w * 0.1f
        val side = (s * 0.34f).toInt()
        Ui.paintSize(text, s * 0.13f)
        val lay = StaticLayout.Builder.obtain(name, 0, name.length, text, (w - 2 * pad).toInt().coerceAtLeast(1)).setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).build()
        val gap = s * 0.06f
        val total = side + gap + lay.height
        val top = ((h - total) / 2f).coerceAtLeast(pad / 2)
        icon?.setBounds(((w - side) / 2f).toInt(), top.toInt(), ((w + side) / 2f).toInt(), (top + side).toInt()); icon?.draw(canvas)
        canvas.translate(pad, top + side + gap); lay.draw(canvas)
        canvas.restore()
    }

    override fun setAlpha(a: Int) { }
    override fun setColorFilter(f: ColorFilter?) { }
    @Deprecated("Required by Drawable") override fun getOpacity() = PixelFormat.OPAQUE
}
