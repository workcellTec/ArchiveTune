/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.share

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/** Everything one video needs. [lines] are the selected lines only, with absolute track times. */
data class VideoShareScene(
    val title: String,
    val artist: String,
    val watermark: String,
    val cover: Bitmap,
    val lines: List<ShareLine>,
    val style: VideoShareStyle,
    val showTranslation: Boolean,
)

/**
 * Draws one frame of the share video. All coordinates are in a [DESIGN_WIDTH] x [DESIGN_HEIGHT]
 * space that is scaled to the target canvas, so the on-screen preview and the exported file are
 * identical. Not thread safe: use one instance per drawing thread.
 */
class VideoShareRenderer(
    private val scene: VideoShareScene,
) {
    private val spec = Style.of(scene.style)
    private val blurredCover = blurredBackground(scene.cover)
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lyricPaint = textPaint(spec.textSize, Typeface.DEFAULT_BOLD)
    private val translationPaint = textPaint(TRANSLATION_SIZE, Typeface.DEFAULT)
    private val titlePaint = textPaint(TITLE_SIZE, Typeface.DEFAULT_BOLD)
    private val artistPaint = textPaint(ARTIST_SIZE, Typeface.DEFAULT)
    private val watermarkPaint = textPaint(WATERMARK_SIZE, Typeface.DEFAULT_BOLD)
    private val fadePaint =
        Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader =
                LinearGradient(
                    0f,
                    spec.lyricsBox.top,
                    0f,
                    spec.lyricsBox.bottom,
                    intArrayOf(Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                    floatArrayOf(0f, FADE_TOP, FADE_BOTTOM, 1f),
                    Shader.TileMode.CLAMP,
                )
        }
    private val bottomFade =
        Paint().apply {
            shader =
                // Fades to the solid colour before the cover ends, so its edge never shows as a line.
                LinearGradient(0f, FULL_FADE_START, 0f, FULL_FADE_END, DEEP and 0x00FFFFFF, DEEP, Shader.TileMode.CLAMP)
        }
    private val darkBackground =
        Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, DESIGN_HEIGHT, DARK_TOP, DARK_BOTTOM, Shader.TileMode.CLAMP)
        }
    private val clip = Path()
    private val lyricLayouts = scene.lines.map { layoutFor(it.text, lyricPaint) }
    private val translationLayouts =
        scene.lines.map { line ->
            line.translation?.takeIf { scene.showTranslation }?.let { layoutFor(it, translationPaint) }
        }

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        timeMs: Long,
    ) {
        canvas.save()
        canvas.scale(width / DESIGN_WIDTH, height / DESIGN_HEIGHT)
        drawBackdrop(canvas)
        drawLyrics(canvas, timeMs)
        watermarkPaint.color = Color.WHITE
        watermarkPaint.alpha = WATERMARK_ALPHA
        val watermarkWidth = watermarkPaint.measureText(scene.watermark)
        canvas.drawText(scene.watermark, DESIGN_WIDTH - WATERMARK_MARGIN - watermarkWidth, DESIGN_HEIGHT - WATERMARK_MARGIN, watermarkPaint)
        canvas.restore()
    }

    private fun drawBackdrop(canvas: Canvas) {
        val screen = RectF(0f, 0f, DESIGN_WIDTH, DESIGN_HEIGHT)
        when (scene.style) {
            VideoShareStyle.FULL_COVER -> {
                canvas.drawColor(DEEP)
                drawCover(canvas, RectF(0f, 0f, DESIGN_WIDTH, FULL_COVER_HEIGHT), 0f)
                canvas.drawRect(0f, FULL_FADE_START, DESIGN_WIDTH, FULL_COVER_HEIGHT + 2f, bottomFade)
                drawTitle(canvas, 11f, 153f, DESIGN_WIDTH - 22f, centered = false)
            }

            VideoShareStyle.CARD -> {
                drawBlurred(canvas, screen, DIM_CARD)
                val card = RectF(9f, 14f, 141f, 250f)
                fillPaint.color = CARD_COLOR
                canvas.drawRoundRect(card, 12f, 12f, fillPaint)
                canvas.save()
                clip.reset()
                clip.addRoundRect(card, 12f, 12f, Path.Direction.CW)
                canvas.clipPath(clip)
                drawCover(canvas, RectF(card.left, card.top, card.right, card.top + card.width()), 0f)
                canvas.restore()
                drawTitle(canvas, 18f, 160f, card.width() - 18f, centered = false)
            }

            VideoShareStyle.SPOTLIGHT -> {
                drawBlurred(canvas, screen, DIM_SPOTLIGHT)
                drawCover(canvas, RectF(21f, 20f, 129f, 128f), 9f)
                drawTitle(canvas, 11f, 146f, DESIGN_WIDTH - 22f, centered = true)
            }

            VideoShareStyle.LYRICS_ONLY -> {
                canvas.drawRect(screen, darkBackground)
                drawCover(canvas, RectF(11f, 222f, 43f, 254f), 5f)
                drawTitle(canvas, 49f, 235f, DESIGN_WIDTH - 60f, centered = false)
            }
        }
    }

    private fun drawBlurred(
        canvas: Canvas,
        target: RectF,
        dim: Int,
    ) {
        canvas.drawBitmap(blurredCover, null, target, imagePaint)
        fillPaint.color = Color.argb(dim, 0, 0, 0)
        canvas.drawRect(target, fillPaint)
    }

    /** Center-crops the cover into [target]. */
    private fun drawCover(
        canvas: Canvas,
        target: RectF,
        radius: Float,
    ) {
        val source = centerCrop(scene.cover, target.width() / target.height())
        if (radius <= 0f) {
            canvas.drawBitmap(scene.cover, source, target, imagePaint)
            return
        }
        canvas.save()
        clip.reset()
        clip.addRoundRect(target, radius, radius, Path.Direction.CW)
        canvas.clipPath(clip)
        canvas.drawBitmap(scene.cover, source, target, imagePaint)
        canvas.restore()
    }

    private fun drawTitle(
        canvas: Canvas,
        left: Float,
        baseline: Float,
        maxWidth: Float,
        centered: Boolean,
    ) {
        titlePaint.color = Color.WHITE
        artistPaint.color = Color.WHITE
        artistPaint.alpha = ARTIST_ALPHA
        val title = TextUtils.ellipsize(scene.title, titlePaint, maxWidth, TextUtils.TruncateAt.END).toString()
        val artist = TextUtils.ellipsize(scene.artist, artistPaint, maxWidth, TextUtils.TruncateAt.END).toString()
        val titleX = if (centered) left + (maxWidth - titlePaint.measureText(title)) / 2f else left
        val artistX = if (centered) left + (maxWidth - artistPaint.measureText(artist)) / 2f else left
        canvas.drawText(title, titleX, baseline, titlePaint)
        canvas.drawText(artist, artistX, baseline + ARTIST_SIZE + 3f, artistPaint)
    }

    private fun drawLyrics(
        canvas: Canvas,
        timeMs: Long,
    ) {
        if (scene.lines.isEmpty()) return
        val active = scene.lines.indexOfLast { it.startMs <= timeMs }.coerceAtLeast(0)
        val previous = (active - 1).coerceAtLeast(0)
        val progress =
            if (active == 0) 1f else ((timeMs - scene.lines[active].startMs).toFloat() / SCROLL_MS).coerceIn(0f, 1f)
        val eased = 1f - (1f - progress) * (1f - progress) * (1f - progress)

        // Only the active line shows its translation; the previous one collapses as the new one opens.
        fun translationHeight(index: Int): Float {
            val layout = translationLayouts[index] ?: return 0f
            val visibility =
                when (index) {
                    active -> eased
                    previous -> 1f - eased
                    else -> 0f
                }
            return layout.height * visibility
        }

        var y = 0f
        val tops =
            FloatArray(scene.lines.size) { index ->
                y.also { y += lyricLayouts[index].height + translationHeight(index) + spec.lineGap }
            }
        val scroll = tops[previous] + (tops[active] - tops[previous]) * eased
        val box = spec.lyricsBox
        val saved = canvas.saveLayer(box, null)
        canvas.clipRect(box)
        scene.lines.forEachIndexed { index, line ->
            val top = box.top + spec.anchor + tops[index] - scroll
            val layout = lyricLayouts[index]
            if (top > box.bottom || top + layout.height + translationHeight(index) < box.top) return@forEachIndexed
            canvas.save()
            canvas.translate(box.left, top)
            if (index == active) {
                drawLayout(canvas, layout, UNSUNG_ALPHA, blur = 0f)
                drawSung(canvas, layout, line.sungChars(timeMs))
            } else {
                val distance = abs(index - active)
                val alpha = if (index < active) PAST_ALPHA else UPCOMING_ALPHA
                drawLayout(canvas, layout, alpha, blur = min(MAX_BLUR, distance * BLUR_STEP))
            }
            val translation = translationLayouts[index]
            val visible = translationHeight(index)
            if (translation != null && visible > 0f) {
                canvas.translate(0f, layout.height.toFloat())
                canvas.clipRect(0f, 0f, box.width(), visible)
                drawLayout(canvas, translation, (TRANSLATION_ALPHA * visible / translation.height).toInt(), blur = 0f)
            }
            canvas.restore()
        }
        canvas.drawRect(box, fadePaint)
        canvas.restoreToCount(saved)
    }

    private fun drawLayout(
        canvas: Canvas,
        layout: StaticLayout,
        alpha: Int,
        blur: Float,
    ) {
        val paint = layout.paint
        paint.color = Color.WHITE
        paint.alpha = alpha
        paint.maskFilter = if (blur > 0f) BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) else null
        layout.draw(canvas)
        paint.maskFilter = null
    }

    /** Repaints the already sung part of the active line in solid white, visual line by visual line. */
    private fun drawSung(
        canvas: Canvas,
        layout: StaticLayout,
        sungChars: Float,
    ) {
        if (sungChars <= 0f) return
        for (row in 0 until layout.lineCount) {
            val start = layout.getLineStart(row)
            if (sungChars <= start) break
            val end = layout.getLineVisibleEnd(row)
            val complete = sungChars >= end || layout.getParagraphDirection(row) == Layout.DIR_RIGHT_TO_LEFT
            val right =
                if (complete) {
                    layout.getLineRight(row)
                } else {
                    val whole = floor(sungChars).toInt()
                    val from = layout.getPrimaryHorizontal(whole)
                    val to = if (whole + 1 < end) layout.getPrimaryHorizontal(whole + 1) else layout.getLineRight(row)
                    from + (to - from) * (sungChars - whole)
                }
            canvas.save()
            canvas.clipRect(layout.getLineLeft(row), layout.getLineTop(row).toFloat(), right, layout.getLineBottom(row).toFloat())
            drawLayout(canvas, layout, SUNG_ALPHA, blur = 0f)
            canvas.restore()
        }
    }

    private fun layoutFor(
        text: String,
        paint: TextPaint,
    ): StaticLayout =
        StaticLayout.Builder
            .obtain(text, 0, text.length, TextPaint(paint), spec.lyricsBox.width().toInt())
            .setAlignment(if (spec.centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()

    private fun textPaint(
        size: Float,
        face: Typeface,
    ): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            textSize = size
            typeface = face
            color = Color.WHITE
        }

    private class Style(
        val lyricsBox: RectF,
        val anchor: Float,
        val textSize: Float,
        val lineGap: Float,
        val centered: Boolean,
    ) {
        companion object {
            fun of(style: VideoShareStyle): Style =
                when (style) {
                    VideoShareStyle.FULL_COVER -> Style(RectF(11f, 179f, 139f, 255f), 14f, 10.5f, 7f, false)
                    VideoShareStyle.CARD -> Style(RectF(18f, 178f, 132f, 247f), 11f, 10.5f, 7f, false)
                    VideoShareStyle.SPOTLIGHT -> Style(RectF(11f, 167f, 139f, 250f), 14f, 10.5f, 7f, true)
                    VideoShareStyle.LYRICS_ONLY -> Style(RectF(11f, 10f, 139f, 214f), 70f, 14f, 10f, false)
                }
        }
    }

    companion object {
        const val DESIGN_WIDTH = 150f
        const val DESIGN_HEIGHT = 266.6667f

        private const val FULL_COVER_HEIGHT = 168f
        private const val FULL_FADE_START = 95f
        private const val FULL_FADE_END = 160f
        private const val TITLE_SIZE = 9.5f
        private const val ARTIST_SIZE = 7.5f
        private const val TRANSLATION_SIZE = 7.5f
        private const val WATERMARK_SIZE = 6.2f
        private const val WATERMARK_MARGIN = 6f
        private const val WATERMARK_ALPHA = 140
        private const val ARTIST_ALPHA = 180
        private const val SUNG_ALPHA = 255
        private const val UNSUNG_ALPHA = 108
        private const val PAST_ALPHA = 76
        private const val UPCOMING_ALPHA = 64
        private const val TRANSLATION_ALPHA = 195
        private const val DIM_CARD = 90
        private const val DIM_SPOTLIGHT = 105
        private const val SCROLL_MS = 650f
        private const val FADE_TOP = 0.14f
        private const val FADE_BOTTOM = 0.8f
        private const val BLUR_STEP = 0.6f
        private const val MAX_BLUR = 1.3f
        private val DEEP = Color.rgb(20, 13, 46)
        private val CARD_COLOR = Color.rgb(23, 16, 40)
        private val DARK_TOP = Color.rgb(27, 18, 64)
        private val DARK_BOTTOM = Color.rgb(11, 8, 24)

        private fun centerCrop(
            bitmap: Bitmap,
            aspect: Float,
        ): Rect {
            val bitmapAspect = bitmap.width.toFloat() / bitmap.height
            return if (bitmapAspect > aspect) {
                val width = (bitmap.height * aspect).toInt().coerceAtLeast(1)
                val left = (bitmap.width - width) / 2
                Rect(left, 0, left + width, bitmap.height)
            } else {
                val height = (bitmap.width / aspect).toInt().coerceAtLeast(1)
                val top = (bitmap.height - height) / 2
                Rect(0, top, bitmap.width, top + height)
            }
        }

        /** Small box-blurred copy of the cover; scaled up it reads as a smooth wide blur. */
        private fun blurredBackground(cover: Bitmap): Bitmap {
            val width = 54
            val height = 96
            val source = centerCrop(cover, width.toFloat() / height)
            val small = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Canvas(small).drawBitmap(cover, source, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
            var pixels = IntArray(width * height).also { small.getPixels(it, 0, width, 0, 0, width, height) }
            repeat(3) {
                pixels = boxBlur(pixels, width, height, 5, horizontal = true)
                pixels = boxBlur(pixels, width, height, 5, horizontal = false)
            }
            small.setPixels(pixels, 0, width, 0, 0, width, height)
            return small
        }

        private fun boxBlur(
            pixels: IntArray,
            width: Int,
            height: Int,
            radius: Int,
            horizontal: Boolean,
        ): IntArray {
            val result = IntArray(pixels.size)
            val count = radius * 2 + 1
            for (y in 0 until height) {
                for (x in 0 until width) {
                    var red = 0
                    var green = 0
                    var blue = 0
                    for (offset in -radius..radius) {
                        val sampleX = if (horizontal) (x + offset).coerceIn(0, width - 1) else x
                        val sampleY = if (horizontal) y else (y + offset).coerceIn(0, height - 1)
                        val color = pixels[sampleY * width + sampleX]
                        red += Color.red(color)
                        green += Color.green(color)
                        blue += Color.blue(color)
                    }
                    result[y * width + x] = Color.rgb(red / count, green / count, blue / count)
                }
            }
            return result
        }
    }
}
