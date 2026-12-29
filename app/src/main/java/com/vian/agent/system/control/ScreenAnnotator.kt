package com.vian.agent.system.control

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.vian.agent.core.control.CapturedScreen
import com.vian.agent.core.control.UiTreeNode
import java.io.ByteArrayOutputStream

/**
 * Decodes captured screenshots, detects `FLAG_SECURE` all-black frames, downscales to
 * VLM-friendly resolution (default <= 1024px wide JPEG q=75), and optionally renders crisp
 * Set-of-Mark (SoM) numbered bounding boxes over interactive [UiTreeNode]s.
 */
class ScreenAnnotator {

    fun decodeAndAnnotate(
        pngBytes: ByteArray,
        nodes: List<UiTreeNode> = emptyList(),
        drawSom: Boolean = false,
        maxWidth: Int = DEFAULT_MAX_WIDTH,
        jpegQuality: Int = DEFAULT_JPEG_QUALITY,
    ): CapturedScreen? {
        if (pngBytes.isEmpty()) return null
        val decoded = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size) ?: return null
        return try {
            processBitmap(
                source = decoded,
                nodes = nodes,
                drawSom = drawSom,
                maxWidth = maxWidth,
                jpegQuality = jpegQuality,
            )
        } finally {
            decoded.recycle()
        }
    }

    fun processBitmap(
        source: Bitmap,
        nodes: List<UiTreeNode> = emptyList(),
        drawSom: Boolean = false,
        maxWidth: Int = DEFAULT_MAX_WIDTH,
        jpegQuality: Int = DEFAULT_JPEG_QUALITY,
    ): CapturedScreen {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)
        val isBlack = detectMostlyBlack(source)

        val scale = if (srcW > maxWidth) maxWidth.toFloat() / srcW.toFloat() else 1f
        val targetW = (srcW * scale).toInt().coerceAtLeast(1)
        val targetH = (srcH * scale).toInt().coerceAtLeast(1)

        var working: Bitmap = if (targetW != srcW || targetH != srcH) {
            Bitmap.createScaledBitmap(source, targetW, targetH, true)
        } else {
            source
        }
        var ownsWorking = working !== source

        val wantsSom = drawSom && nodes.isNotEmpty() && !isBlack
        var annotated = false
        if (wantsSom) {
            if (!working.isMutable || working.config != Bitmap.Config.ARGB_8888) {
                val mutableCopy = working.copy(Bitmap.Config.ARGB_8888, true)
                if (mutableCopy != null) {
                    if (ownsWorking) working.recycle()
                    working = mutableCopy
                    ownsWorking = true
                }
            }
            if (working.isMutable) {
                drawSomOverlay(
                    bitmap = working,
                    nodes = nodes,
                    scaleX = targetW.toFloat() / srcW.toFloat(),
                    scaleY = targetH.toFloat() / srcH.toFloat(),
                )
                annotated = true
            }
        }

        val out = ByteArrayOutputStream()
        working.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(40, 95), out)
        if (ownsWorking) {
            working.recycle()
        }

        return CapturedScreen(
            jpegBytes = out.toByteArray(),
            width = targetW,
            height = targetH,
            isLikelyBlack = isBlack,
            somAnnotated = annotated,
        )
    }

    private fun detectMostlyBlack(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return true
        val cols = 16
        val rows = 9
        var total = 0
        var dark = 0
        for (r in 0 until rows) {
            val y = ((r + 0.5f) * h / rows).toInt().coerceIn(0, h - 1)
            for (c in 0 until cols) {
                val x = ((c + 0.5f) * w / cols).toInt().coerceIn(0, w - 1)
                val pixel = bitmap.getPixel(x, y)
                val sum = Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)
                total++
                if (sum < 12) dark++
            }
        }
        return total > 0 && (dark.toFloat() / total.toFloat()) >= 0.98f
    }

    private fun drawSomOverlay(
        bitmap: Bitmap,
        nodes: List<UiTreeNode>,
        scaleX: Float,
        scaleY: Float,
    ) {
        val canvas = Canvas(bitmap)
        val palette = intArrayOf(
            Color.rgb(0, 212, 255),   // Cyan
            Color.rgb(255, 196, 0),   // Amber
            Color.rgb(52, 211, 153),  // Emerald
            Color.rgb(251, 113, 133), // Coral
        )

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
        }
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(215, 15, 23, 42)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        val candidates = nodes
            .asSequence()
            .filter { it.isInteractive || it.displayLabel.isNotBlank() }
            .take(MAX_SOM_BOXES)
            .toList()

        val rect = RectF()
        val pill = RectF()

        for (node in candidates) {
            val l = (node.bounds.left * scaleX).coerceIn(0f, bitmap.width - 1f)
            val t = (node.bounds.top * scaleY).coerceIn(0f, bitmap.height - 1f)
            val r = (node.bounds.right * scaleX).coerceIn(l + 2f, bitmap.width.toFloat())
            val b = (node.bounds.bottom * scaleY).coerceIn(t + 2f, bitmap.height.toFloat())
            rect.set(l, t, r, b)

            val strokeColor = palette[(node.id - 1).coerceAtLeast(0) % palette.size]
            boxPaint.color = strokeColor
            canvas.drawRoundRect(rect, 6f, 6f, boxPaint)

            val label = "#${node.id}"
            val textW = textPaint.measureText(label)
            val padH = 5f
            val pillW = textW + padH * 2
            val pillH = 20f
            val pillLeft = l.coerceIn(0f, (bitmap.width - pillW).coerceAtLeast(0f))
            val pillTop = (t - pillH + 4f).coerceIn(0f, (bitmap.height - pillH).coerceAtLeast(0f))
            pill.set(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)

            canvas.drawRoundRect(pill, 4f, 4f, pillPaint)
            boxPaint.strokeWidth = 1.2f
            canvas.drawRoundRect(pill, 4f, 4f, boxPaint)
            boxPaint.strokeWidth = 2.2f
            canvas.drawText(label, pillLeft + padH, pillTop + pillH - 5f, textPaint)
        }
    }

    companion object {
        const val DEFAULT_MAX_WIDTH = 1024
        const val DEFAULT_JPEG_QUALITY = 75
        private const val MAX_SOM_BOXES = 60
    }
}
