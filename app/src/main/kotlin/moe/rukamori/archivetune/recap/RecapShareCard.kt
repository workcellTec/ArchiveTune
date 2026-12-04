/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import androidx.palette.graphics.Palette
import moe.rukamori.archivetune.R

/**
 * Share image of the year recap: dark frosted-glass scene tinted with the colours of the top song's cover,
 * stacked cards, the two AI texts and the mood bars. Drawn on a 1080x1920 canvas.
 */
internal class RecapShareCard(
    private val context: Context,
    private val canvas: Canvas,
    private val font: Typeface,
    private val cover: Bitmap?,
    private val avatar: Bitmap?,
    /** Covers of the 2nd and 3rd most played songs, in that order (null entries when missing). */
    private val backCovers: List<Bitmap?> = emptyList(),
) {
    private val text = RecapText(context)
    private val bold = Typeface.create(font, Typeface.BOLD)
    private val medium = font
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val secondary = 0xCCFFFFFF.toInt()

    fun draw(data: RecapData, insights: RecapInsights.Ready) {
        val (primary, accent) = palette()
        background(primary, accent)
        header(data)
        stage(data, primary, accent)

        val moods = insights.moods.take(4)
        val moodRows = (moods.size + 1) / 2
        val artistName = data.artists.firstOrNull()?.title
        val minutes = text.number(data.milliseconds / 60_000) + " " + context.getString(R.string.year_in_music_minutes_unit)

        val chipsTop = STAGE_BOTTOM + 48f
        val chipsBottom = chipsTop + CHIP_HEIGHT
        chipRow(listOfNotNull(artistName, "${data.year} · $minutes"), chipsTop)

        val panelTop = chipsBottom + 48f
        var scale = 1f
        var profile: StaticLayout
        var analysis: StaticLayout
        var panelHeight: Float
        while (true) {
            val lastTry = scale <= 0.7f
            profile = layout(insights.profile, 36f * scale, PANEL_TEXT_WIDTH, bold, Color.WHITE, if (lastTry) 7 else Int.MAX_VALUE)
            analysis = layout(insights.analysis, 28.5f * scale, PANEL_TEXT_WIDTH, medium, 0xFFF2DCD6.toInt(), if (lastTry) 6 else Int.MAX_VALUE)
            panelHeight = PANEL_PADDING_TOP + profile.height + PANEL_GAP + analysis.height + PANEL_PADDING_BOTTOM
            val moodsHeight = if (moodRows == 0) 0f else moodRows * MOOD_HEIGHT + (moodRows - 1) * MOOD_GAP + 33f
            if (panelTop + panelHeight + moodsHeight <= CONTENT_BOTTOM || lastTry) break
            scale -= 0.05f
        }
        val panel = RectF(MARGIN, panelTop, 1080f - MARGIN, panelTop + panelHeight)
        glass(panel, 78f, 0.10f)
        canvas.withSave {
            translate(MARGIN + PANEL_PADDING_SIDE, panelTop + PANEL_PADDING_TOP)
            profile.draw(this)
            translate(0f, profile.height + PANEL_GAP)
            analysis.draw(this)
        }
        moodBars(moods, panel.bottom + 33f)
    }

    private fun palette(): Pair<Int, Int> {
        val fallbackPrimary = 0xFFB46A76.toInt()
        val fallbackAccent = 0xFF44708F.toInt()
        val bitmap = cover ?: return fallbackPrimary to fallbackAccent
        val swatches = Palette.from(bitmap).maximumColorCount(16).generate()
        val primary = swatches.vibrantSwatch?.rgb ?: swatches.dominantSwatch?.rgb ?: swatches.mutedSwatch?.rgb ?: fallbackPrimary
        var accent = listOf(swatches.lightVibrantSwatch, swatches.darkVibrantSwatch, swatches.mutedSwatch, swatches.lightMutedSwatch)
            .mapNotNull { it?.rgb }.firstOrNull { hueDistance(it, primary) >= 30f }
        if (accent == null) {
            val hsv = FloatArray(3)
            Color.colorToHSV(primary, hsv)
            hsv[0] = (hsv[0] + 55f) % 360f
            accent = Color.HSVToColor(hsv)
        }
        return primary to accent
    }

    private fun hueDistance(first: Int, second: Int): Float {
        val a = FloatArray(3).also { Color.colorToHSV(first, it) }
        val b = FloatArray(3).also { Color.colorToHSV(second, it) }
        val difference = Math.abs(a[0] - b[0])
        return minOf(difference, 360f - difference)
    }

    private fun tone(color: Int, saturation: Float, value: Float, alpha: Int = 255): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = minOf(hsv[1], saturation)
        hsv[2] = value
        return Color.HSVToColor(alpha, hsv)
    }

    private fun background(primary: Int, accent: Int) {
        paint.shader = LinearGradient(0f, 0f, 0f, 1920f, tone(primary, 0.5f, 0.20f), tone(primary, 0.45f, 0.08f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1080f, 1920f, paint)
        fun glow(x: Float, y: Float, radius: Float, color: Int, alpha: Int) {
            val rgb = color and 0x00FFFFFF
            paint.shader = RadialGradient(x, y, radius, rgb or (alpha shl 24), rgb, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, 1080f, 1920f, paint)
        }
        glow(130f, 190f, 860f, tone(primary, 0.55f, 0.72f), 0xC0)
        glow(1020f, 730f, 800f, tone(accent, 0.55f, 0.62f), 0xB0)
        glow(330f, 1920f, 940f, tone(primary, 0.5f, 0.52f), 0x80)
        paint.shader = null
    }

    private fun header(data: RecapData) {
        val logo = checkNotNull(context.getDrawable(R.drawable.small_icon)).mutate()
        logo.setTint(Color.WHITE)
        logo.setBounds(MARGIN.toInt(), 52, MARGIN.toInt() + 48, 100)
        logo.draw(canvas)
        val name = layout(context.getString(R.string.app_name), 33f, 520, bold, Color.WHITE, 1)
        canvas.withSave { translate(MARGIN + 66f, 76f - name.height / 2f); name.draw(this) }
        val label = context.getString(R.string.recap_reel_label, (data.year % 100).toString().padStart(2, '0'))
        val measured = layout(label, 30f, 560, bold, Color.WHITE, 1)
        val width = measured.getLineWidth(0) + 66f
        val chip = RectF(1080f - MARGIN - width, 44f, 1080f - MARGIN, 108f)
        glass(chip, 32f, 0.12f)
        canvas.withSave { translate(chip.left + 33f, chip.centerY() - measured.height / 2f); measured.draw(this) }
    }

    private fun stage(data: RecapData, primary: Int, accent: Int) {
        val main = RectF(312f, 168f, 312f + 456f, 168f + 590f)
        // Back cards: tinted glass fanned out behind the main card.
        // [song] is the 2nd/3rd most played song; its cover peeks out of the card and its title sits on the visible part.
        fun back(rect: RectF, degrees: Float, color: Int, rank: Int, leftSide: Boolean) {
            val song = data.songs.getOrNull(rank - 1)
            canvas.withRotation(degrees, rect.centerX(), rect.centerY()) {
                paint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                    tone(color, 0.6f, 0.85f, 0x80), tone(color, 0.6f, 0.4f, 0x40), Shader.TileMode.CLAMP)
                paint.style = Paint.Style.FILL
                drawRoundRect(rect, 78f, 78f, paint)
                paint.shader = null
                if (song != null) {
                    val image = RectF(rect.left + 42f, rect.top + 42f, rect.right - 42f, rect.top + 42f + 372f)
                    drawBitmapRounded(backCovers.getOrNull(rank - 2), image, 48f)
                    // Darkens the lower part of the cover so the title stays readable.
                    val shape = Path().apply { addRoundRect(image, 48f, 48f, Path.Direction.CW) }
                    withClip(shape) {
                        paint.shader = LinearGradient(0f, image.top + 120f, 0f, image.bottom, 0x00000000, 0xB3000000.toInt(), Shader.TileMode.CLAMP)
                        drawRect(image, paint)
                        paint.shader = null
                    }
                    val textWidth = 128
                    val left = if (leftSide) image.left + 14f else image.right - 14f - textWidth
                    val title = layout(song.title, 26f, textWidth, bold, Color.WHITE, 2)
                    withSave {
                        translate(left, image.bottom - 58f - title.height)
                        title.draw(this)
                    }
                    // Rank badge on the visible corner of the cover.
                    val centerX = if (leftSide) image.left + 44f else image.right - 44f
                    paint.color = 0xCCFFFFFF.toInt()
                    drawCircle(centerX, image.top + 44f, 28f, paint)
                    val number = layout(rank.toString(), 34f, 56, bold, 0xFF202020.toInt(), 1)
                    withSave {
                        translate(centerX - 28f + (56f - number.getLineWidth(0)) / 2f, image.top + 44f - number.height / 2f)
                        number.draw(this)
                    }
                }
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
                paint.color = 0x40FFFFFF
                drawRoundRect(rect, 78f, 78f, paint)
                paint.style = Paint.Style.FILL
            }
        }
        back(RectF(main.left - 190f, main.top + 12f, main.right - 190f, main.bottom - 18f), -12f, accent, 2, leftSide = true)
        back(RectF(main.left + 190f, main.top + 12f, main.right + 190f, main.bottom - 18f), 11f, primary, 3, leftSide = false)

        paint.color = 0x55000000
        canvas.drawRoundRect(RectF(main.left + 6f, main.top + 30f, main.right - 6f, main.bottom + 30f), 78f, 78f, paint)
        paint.shader = LinearGradient(main.left, main.top, main.right, main.bottom,
            tone(primary, 0.6f, 0.85f, 0x6B), tone(accent, 0.6f, 0.75f, 0x4D), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(main, 78f, 78f, paint)
        paint.shader = null
        strokeCard(main, 78f, 0x59FFFFFF)

        val coverRect = RectF(main.left + 42f, main.top + 42f, main.right - 42f, main.top + 42f + 372f)
        drawBitmapRounded(cover, coverRect, 48f)
        val song = data.songs.firstOrNull()
        val labelWidth = 330
        val caption = layout(context.getString(R.string.recap_top_song), 24f, labelWidth, medium, 0xCCFFFFFF.toInt(), 1)
        val title = layout(song?.title.orEmpty(), 42f, labelWidth, bold, Color.WHITE, 1)
        val subtitle = layout(song?.subtitle.orEmpty(), 25f, labelWidth, medium, 0xD9FFFFFF.toInt(), 1)
        val total = caption.height + 6f + title.height + 4f + subtitle.height
        canvas.withSave {
            translate(main.left + 42f, main.bottom - 36f - total)
            caption.draw(this); translate(0f, caption.height + 6f)
            title.draw(this); translate(0f, title.height + 4f)
            subtitle.draw(this)
        }

        // Artist photo overlaps the lower right corner of the main card.
        val artistRect = RectF(main.right - 84f, main.bottom - 214f, main.right + 84f, main.bottom - 46f)
        paint.color = 0x66000000
        canvas.drawOval(RectF(artistRect.left + 4f, artistRect.top + 12f, artistRect.right + 4f, artistRect.bottom + 12f), paint)
        val ovalPath = Path().apply { addOval(artistRect, Path.Direction.CW) }
        canvas.withClip(ovalPath) {
            paint.color = RecapAppearance.Surface
            drawRect(artistRect, paint)
            if (avatar != null) drawBitmapCover(avatar, artistRect) else drawLogo(artistRect)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 9f
        paint.color = Color.WHITE
        canvas.drawOval(artistRect, paint)
        paint.style = Paint.Style.FILL
    }

    private fun chipRow(labels: List<String>, top: Float) {
        if (labels.isEmpty()) return
        val gap = 24f
        val padding = 39f
        val maxWidth = (1080f - 2 * MARGIN - gap * (labels.size - 1)) / labels.size
        val layouts = labels.map { layout(it, 30f, (maxWidth - 2 * padding).toInt(), bold, Color.WHITE, 1) }
        val widths = layouts.map { minOf(it.getLineWidth(0) + 2 * padding, maxWidth) }
        var left = (1080f - widths.sum() - gap * (labels.size - 1)) / 2f
        layouts.forEachIndexed { index, item ->
            val rect = RectF(left, top, left + widths[index], top + CHIP_HEIGHT)
            glass(rect, CHIP_HEIGHT / 2f, 0.12f)
            canvas.withSave { translate(rect.left + padding, rect.centerY() - item.height / 2f); item.draw(this) }
            left += widths[index] + gap
        }
    }

    private fun moodBars(moods: List<RecapMood>, top: Float) {
        val width = (1080f - 2 * MARGIN - MOOD_GAP) / 2f
        moods.forEachIndexed { index, mood ->
            val left = MARGIN + (index % 2) * (width + MOOD_GAP)
            val y = top + (index / 2) * (MOOD_HEIGHT + MOOD_GAP)
            val rect = RectF(left, y, left + width, y + MOOD_HEIGHT)
            val radius = MOOD_HEIGHT / 2f
            glass(rect, radius, 0.10f)
            val clip = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
            canvas.withClip(clip) {
                paint.color = (MoodColors[index % MoodColors.size] and 0x00FFFFFF) or 0x59000000
                drawRect(left, y, left + width * mood.percent.coerceIn(0, 100) / 100f, y + MOOD_HEIGHT, paint)
            }
            val percent = layout("${mood.percent}%", 33f, 200, bold, MoodColors[index % MoodColors.size], 1)
            val labelWidth = (width - 2 * 39f - percent.getLineWidth(0) - 18f).toInt().coerceAtLeast(60)
            val label = layout(mood.label, 31f, labelWidth, medium, Color.WHITE, 1)
            canvas.withSave { translate(left + 39f, y + (MOOD_HEIGHT - label.height) / 2f); label.draw(this) }
            canvas.withSave {
                translate(rect.right - 39f - percent.getLineWidth(0), y + (MOOD_HEIGHT - percent.height) / 2f)
                percent.draw(this)
            }
        }
    }

    private fun glass(rect: RectF, radius: Float, strength: Float) {
        paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            Color.argb((255 * (strength + 0.07f)).toInt(), 255, 255, 255), Color.argb((255 * strength).toInt(), 255, 255, 255), Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.shader = null
        strokeCard(rect, radius, 0x3DFFFFFF)
    }

    private fun strokeCard(rect: RectF, radius: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = color
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawBitmapRounded(image: Bitmap?, bounds: RectF, radius: Float) {
        val shape = Path().apply { addRoundRect(bounds, radius, radius, Path.Direction.CW) }
        canvas.withClip(shape) {
            paint.color = RecapAppearance.Surface
            drawRect(bounds, paint)
            if (image != null) drawBitmapCover(image, bounds) else drawLogo(bounds)
        }
    }

    private fun Canvas.drawBitmapCover(image: Bitmap, bounds: RectF) {
        val scale = maxOf(bounds.width() / image.width, bounds.height() / image.height)
        val width = image.width * scale
        val height = image.height * scale
        paint.alpha = 255
        drawBitmap(image, null, RectF(bounds.centerX() - width / 2, bounds.centerY() - height / 2,
            bounds.centerX() + width / 2, bounds.centerY() + height / 2), paint)
    }

    private fun Canvas.drawLogo(bounds: RectF) {
        val icon = checkNotNull(context.getDrawable(R.drawable.small_icon)).mutate()
        icon.setTint(secondary)
        val inset = bounds.width() * 0.3f
        icon.setBounds((bounds.left + inset).toInt(), (bounds.top + inset).toInt(), (bounds.right - inset).toInt(), (bounds.bottom - inset).toInt())
        icon.draw(this)
    }

    private fun layout(value: String, size: Float, width: Int, face: Typeface, color: Int, lines: Int): StaticLayout {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; this.color = color }
        return StaticLayout.Builder.obtain(value, 0, value.length, textPaint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(0f, 0.95f)
            .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build()
    }

    private companion object {
        const val MARGIN = 48f
        const val STAGE_BOTTOM = 168f + 590f + 30f
        const val CHIP_HEIGHT = 66f
        const val PANEL_PADDING_SIDE = 48f
        const val PANEL_PADDING_TOP = 42f
        const val PANEL_PADDING_BOTTOM = 45f
        const val PANEL_GAP = 27f
        const val PANEL_TEXT_WIDTH = 888
        const val MOOD_HEIGHT = 108f
        const val MOOD_GAP = 21f
        const val CONTENT_BOTTOM = 1860f
        val MoodColors = intArrayOf(0xFFF6E391.toInt(), 0xFF8FBFE0.toInt(), 0xFFE9A9A0.toInt(), 0xFF9BB78A.toInt())
    }
}
