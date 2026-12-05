package id.receiptly.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import id.receiptly.app.R

class ReceiptFrameOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x88121315.toInt()
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x4DF8F3E9
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }

    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.gold)
        style = Paint.Style.STROKE
        strokeWidth = dp(3.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val frameRect = RectF()
    private val scrimPath = Path()
    private val cornerPath = Path()

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val boxW = (w * 0.80f).coerceAtMost(dp(360f))
        val boxH = (h * 0.60f).coerceAtMost(boxW * 1.48f)
        val left = (w - boxW) / 2f
        val top = ((h - boxH) / 2f) - dp(12f)
        frameRect.set(left, top.coerceAtLeast(dp(72f)), left + boxW, (top + boxH).coerceAtMost(h - dp(116f)))

        val radius = dp(18f)
        scrimPath.reset()
        scrimPath.addRect(0f, 0f, w, h, Path.Direction.CW)
        scrimPath.addRoundRect(frameRect, radius, radius, Path.Direction.CCW)
        canvas.drawPath(scrimPath, scrimPaint)

        canvas.drawRoundRect(frameRect, radius, radius, borderPaint)

        val len = dp(24f)
        val l = frameRect.left
        val t = frameRect.top
        val r = frameRect.right
        val b = frameRect.bottom

        cornerPath.reset()
        // Top-left
        cornerPath.moveTo(l, t + len)
        cornerPath.lineTo(l, t + radius * 0.35f)
        cornerPath.quadTo(l, t, l + radius * 0.35f, t)
        cornerPath.lineTo(l + len, t)
        // Top-right
        cornerPath.moveTo(r - len, t)
        cornerPath.lineTo(r - radius * 0.35f, t)
        cornerPath.quadTo(r, t, r, t + radius * 0.35f)
        cornerPath.lineTo(r, t + len)
        // Bottom-right
        cornerPath.moveTo(r, b - len)
        cornerPath.lineTo(r, b - radius * 0.35f)
        cornerPath.quadTo(r, b, r - radius * 0.35f, b)
        cornerPath.lineTo(r - len, b)
        // Bottom-left
        cornerPath.moveTo(l + len, b)
        cornerPath.lineTo(l + radius * 0.35f, b)
        cornerPath.quadTo(l, b, l, b - radius * 0.35f)
        cornerPath.lineTo(l, b - len)

        canvas.drawPath(cornerPath, cornerPaint)
    }
}
