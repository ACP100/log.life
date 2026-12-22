package com.example.loglife.ui.share

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.loglife.R
import com.example.loglife.data.dao.EventInstanceWithType
import com.example.loglife.data.model.EventMode
import com.example.loglife.notifications.MoneyLogHelper
import com.example.loglife.ui.widgets.WidgetData
import com.example.loglife.util.customEmojiOrNull
import com.example.loglife.util.formatClock
import com.example.loglife.util.formatDurationShort
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

enum class StoryTheme { DARK, PAPER }

data class StoryLogEntry(
    val instanceId: Long,
    val startTime: Long,
    val endTime: Long?,
    val name: String,
    val color: Int,
    val emoji: String?,
    val isSession: Boolean,
    val isMoney: Boolean,
    val photoUri: Uri? = null,
) {
    val durationMillis: Long
        get() = if (isSession && endTime != null) (endTime - startTime).coerceAtLeast(0L) else 0L
}

data class DayStoryModel(
    val date: LocalDate,
    val entries: List<StoryLogEntry>,
    val totalTrackedMillis: Long,
    val theme: StoryTheme = StoryTheme.DARK,
) {
    val photoEntries: List<StoryLogEntry>
        get() = entries.filter { it.photoUri != null }.take(MAX_STORY_PHOTOS)

    companion object {
        const val MAX_STORY_PHOTOS = 5
    }
}

/**
 * Builds the chronological day model for the 9:16 Story poster.
 * Filters out money logs when [hideMoney] is true and attaches user-picked photos.
 */
fun buildDayStoryModel(
    date: LocalDate,
    logs: List<EventInstanceWithType>,
    photosByLogId: Map<Long, Uri>,
    hideMoney: Boolean = true,
    theme: StoryTheme = StoryTheme.DARK,
): DayStoryModel {
    val entries = logs
        .distinctBy { it.eventInstance.id }
        .sortedBy { it.eventInstance.startTime }
        .map { row ->
            val isMoney = MoneyLogHelper.isMoneyEventName(row.eventType.name)
            StoryLogEntry(
                instanceId = row.eventInstance.id,
                startTime = row.eventInstance.startTime,
                endTime = row.eventInstance.endTime,
                name = row.eventType.name,
                color = WidgetData.colorOf(row.eventType),
                emoji = row.eventType.icon.customEmojiOrNull(),
                isSession = row.eventType.eventMode == EventMode.DURATION,
                isMoney = isMoney,
                photoUri = photosByLogId[row.eventInstance.id],
            )
        }
        .filterNot { hideMoney && it.isMoney }

    val totalTracked = entries.sumOf { it.durationMillis }
    return DayStoryModel(
        date = date,
        entries = entries,
        totalTrackedMillis = totalTracked,
        theme = theme,
    )
}

/**
 * Renders the Split Timeline + Vertical Photo Strip Instagram Story poster
 * at crisp 1080×1920 resolution (9:16).
 */
object DayStoryRenderer {

    const val WIDTH = 1080
    const val HEIGHT = 1920
    private const val MAX_VISIBLE_ROWS = 20

    private val headerDateFmt = DateTimeFormatter.ofPattern("d MMM · EEE", Locale.US)
    private val footerDateFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.US)

    private data class Palette(
        val bg: Int,
        val ink: Int,
        val secondary: Int,
        val muted: Int,
        val trackBg: Int,
        val rail: Int,
        val pillBg: Int,
        val pillBorder: Int,
        val divider: Int,
    )

    private fun palette(theme: StoryTheme) = when (theme) {
        StoryTheme.DARK -> Palette(
            bg = Color.parseColor("#0F1115"),
            ink = Color.parseColor("#F4F4F1"),
            secondary = Color.parseColor("#9A9FA8"),
            muted = Color.parseColor("#676D78"),
            trackBg = Color.parseColor("#1D212A"),
            rail = Color.parseColor("#252A35"),
            pillBg = Color.parseColor("#181B22"),
            pillBorder = Color.parseColor("#2E3440"),
            divider = Color.parseColor("#222630"),
        )
        StoryTheme.PAPER -> Palette(
            bg = Color.parseColor("#F5F3ED"),
            ink = Color.parseColor("#16181D"),
            secondary = Color.parseColor("#5F636B"),
            muted = Color.parseColor("#8A8E96"),
            trackBg = Color.parseColor("#E6E3DA"),
            rail = Color.parseColor("#D8D4C9"),
            pillBg = Color.parseColor("#ECE9E0"),
            pillBorder = Color.parseColor("#D5D1C6"),
            divider = Color.parseColor("#E0DDD3"),
        )
    }

    fun render(context: Context, model: DayStoryModel): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pal = palette(model.theme)

        val sansRegular = runCatching { ResourcesCompat.getFont(context, R.font.figtree) }.getOrNull() ?: Typeface.SANS_SERIF
        val sansBold = Typeface.create(sansRegular, Typeface.BOLD)
        val sansSemi = Typeface.create(sansRegular, Typeface.BOLD)
        val monoRegular = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull() ?: Typeface.MONOSPACE
        val monoSemi = Typeface.create(monoRegular, Typeface.BOLD)

        // Background
        canvas.drawColor(pal.bg)

        val padX = 72f
        val contentRight = WIDTH - padX

        // --- Header ---
        val dateText = model.date.format(headerDateFmt).uppercase(Locale.US)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.ink
            textSize = 62f
            typeface = sansBold
            letterSpacing = -0.02f
        }
        val titleY = 166f
        canvas.drawText(dateText, padX, titleY, titlePaint)

        // log.life pill top-right
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.ink
            textSize = 27f
            typeface = monoSemi
        }
        val brandText = "log.life"
        val brandWidth = brandPaint.measureText(brandText)
        val pillW = brandWidth + 56f
        val pillH = 62f
        val pillRect = RectF(contentRight - pillW, titleY - 52f, contentRight, titleY - 52f + pillH)
        val pillFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.pillBg }
        val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.pillBorder
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillFill)
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillStroke)
        val brandMetrics = brandPaint.fontMetrics
        val brandBaseline = pillRect.centerY() - (brandMetrics.ascent + brandMetrics.descent) / 2f
        canvas.drawText(brandText, pillRect.centerX() - brandWidth / 2f, brandBaseline, brandPaint)

        // Subtitle: "9h 15m · 15 logs"
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.secondary
            textSize = 28f
            typeface = monoRegular
        }
        val countLabel = if (model.entries.size == 1) "1 log" else "${model.entries.size} logs"
        val subtitle = if (model.totalTrackedMillis > 0L) {
            "${formatDurationShort(model.totalTrackedMillis)} · $countLabel"
        } else {
            countLabel
        }
        canvas.drawText(subtitle, padX, titleY + 54f, subPaint)

        // --- 00:00 -> 24:00 Day Bar ---
        val barTop = 296f
        val barHeight = 20f
        val barRect = RectF(padX, barTop, contentRight, barTop + barHeight)
        drawDayBar(canvas, barRect, model, pal, monoRegular)

        // --- Main Body (Split Timeline + Photo Strip) ---
        val bodyTop = 416f
        val footerY = HEIGHT - 102f
        val bodyBottom = footerY - 56f

        val photos = model.photoEntries
        val hasPhotos = photos.isNotEmpty()
        val gap = 42f
        val timelineRight = if (hasPhotos) padX + (WIDTH - 2 * padX - gap) * 0.57f else contentRight
        val photoLeft = timelineRight + gap

        drawTimeline(
            canvas = canvas,
            left = padX,
            right = timelineRight,
            top = bodyTop,
            bottom = bodyBottom,
            entries = model.entries,
            pal = pal,
            sansSemi = sansSemi,
            monoRegular = monoRegular,
            compact = hasPhotos,
        )

        if (hasPhotos) {
            drawPhotoStrip(
                context = context,
                canvas = canvas,
                left = photoLeft,
                right = contentRight,
                top = bodyTop,
                bottom = bodyBottom,
                photos = photos,
                monoSemi = monoSemi,
            )
        }

        // --- Quiet Footer ---
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.divider
            strokeWidth = 2f
        }
        canvas.drawLine(padX, footerY - 28f, contentRight, footerY - 28f, linePaint)
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.muted
            textSize = 22f
            typeface = monoRegular
        }
        canvas.drawText("log.life", padX, footerY + 12f, footerPaint)
        val dateStamp = model.date.format(footerDateFmt)
        canvas.drawText(dateStamp, contentRight - footerPaint.measureText(dateStamp), footerY + 12f, footerPaint)

        return bitmap
    }

    private fun drawDayBar(
        canvas: Canvas,
        barRect: RectF,
        model: DayStoryModel,
        pal: Palette,
        mono: Typeface,
    ) {
        val radius = barRect.height() / 2f
        val clipPath = Path().apply { addRoundRect(barRect, radius, radius, Path.Direction.CW) }
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.trackBg }
        canvas.drawRoundRect(barRect, radius, radius, trackPaint)

        val zone = ZoneId.systemDefault()
        val dayStart = model.date.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayMillis = 24L * 60L * 60L * 1000L

        canvas.save()
        canvas.clipPath(clipPath)
        val segPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        model.entries.forEach { entry ->
            val startFrac = ((entry.startTime - dayStart).toFloat() / dayMillis).coerceIn(0f, 1f)
            val endFrac = if (entry.isSession && entry.endTime != null) {
                ((entry.endTime - dayStart).toFloat() / dayMillis).coerceIn(startFrac, 1f)
            } else {
                (startFrac + 0.008f).coerceAtMost(1f)
            }
            val x1 = barRect.left + barRect.width() * startFrac
            val x2 = max(x1 + 8f, barRect.left + barRect.width() * endFrac)
            segPaint.color = entry.color
            canvas.drawRect(x1, barRect.top, min(x2, barRect.right), barRect.bottom, segPaint)
        }
        canvas.restore()

        // Tick labels: 00:00, 06:00, 12:00, 18:00, 24:00
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.muted
            textSize = 21f
            typeface = mono
        }
        val ticks = listOf("00:00" to 0f, "06:00" to 0.25f, "12:00" to 0.5f, "18:00" to 0.75f, "24:00" to 1f)
        val tickY = barRect.bottom + 34f
        ticks.forEach { (label, frac) ->
            val w = tickPaint.measureText(label)
            val x = when (frac) {
                0f -> barRect.left
                1f -> barRect.right - w
                else -> barRect.left + barRect.width() * frac - w / 2f
            }
            canvas.drawText(label, x, tickY, tickPaint)
        }
    }

    private fun drawTimeline(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        entries: List<StoryLogEntry>,
        pal: Palette,
        sansSemi: Typeface,
        monoRegular: Typeface,
        compact: Boolean,
    ) {
        if (entries.isEmpty()) {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.muted
                textSize = 30f
                typeface = sansSemi
            }
            canvas.drawText("No logs yet today", left, top + 60f, emptyPaint)
            return
        }

        val visible = entries.take(MAX_VISIBLE_ROWS)
        val hiddenCount = (entries.size - visible.size).coerceAtLeast(0)
        val totalSlots = visible.size + if (hiddenCount > 0) 1 else 0
        val availH = bottom - top
        val rowStep = (availH / max(totalSlots, 1)).coerceIn(58f, 92f)
        val scale = (rowStep / 82f).coerceIn(0.76f, 1.0f)

        val dotX = left + 10f
        val timeX = dotX + 30f
        val nameX = timeX + (if (compact) 96f else 112f)

        // Vertical rail
        if (visible.size > 1) {
            val railPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.rail
                strokeWidth = 2.5f
            }
            val firstY = top + rowStep * 0.5f
            val lastY = top + (visible.size - 0.5f) * rowStep
            canvas.drawLine(dotX, firstY, dotX, lastY, railPaint)
        }

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.secondary
            textSize = 23f * scale
            typeface = monoRegular
        }
        val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.ink
            textSize = 27f * scale
            typeface = sansSemi
        }
        val durPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.muted
            textSize = 22f * scale
            typeface = monoRegular
        }

        visible.forEachIndexed { i, entry ->
            val cy = top + (i + 0.5f) * rowStep

            // Dot (filled for session, ring-like for moment)
            dotPaint.color = entry.color
            dotPaint.style = Paint.Style.FILL
            canvas.drawCircle(dotX, cy, 7.5f, dotPaint)

            val baseline = cy - (namePaint.ascent() + namePaint.descent()) / 2f
            canvas.drawText(formatClock(entry.startTime), timeX, baseline, timePaint)

            val durText = if (entry.durationMillis > 0L) formatDurationShort(entry.durationMillis) else ""
            val durWidth = if (durText.isNotEmpty()) durPaint.measureText(durText) else 0f
            if (durText.isNotEmpty()) {
                canvas.drawText(durText, right - durWidth, baseline, durPaint)
            }

            val labelRaw = if (entry.emoji != null) "${entry.emoji} ${entry.name}" else entry.name
            val maxNameW = (right - nameX - durWidth - (if (durText.isNotEmpty()) 14f else 0f)).coerceAtLeast(60f)
            val ellipsized = TextUtils.ellipsize(labelRaw, namePaint, maxNameW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(ellipsized, nameX, baseline, namePaint)
        }

        if (hiddenCount > 0) {
            val cy = top + (visible.size + 0.5f) * rowStep
            val baseline = cy - (timePaint.ascent() + timePaint.descent()) / 2f
            canvas.drawText("+$hiddenCount more logged", timeX, baseline, timePaint)
        }
    }

    private fun drawPhotoStrip(
        context: Context,
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        photos: List<StoryLogEntry>,
        monoSemi: Typeface,
    ) {
        val gap = 22f
        val count = photos.size
        val availH = bottom - top
        val cardW = right - left
        // Cap single-photo height so 1 photo still looks well-proportioned.
        val rawCardH = (availH - gap * (count - 1)) / count
        val cardH = rawCardH.coerceAtMost(cardW * 1.35f)
        val totalUsedH = cardH * count + gap * (count - 1)
        val startY = top + (availH - totalUsedH) / 2f
        val radius = 26f

        val tagBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 15, 17, 21) }
        val tagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 21f
            typeface = monoSemi
        }

        photos.forEachIndexed { idx, entry ->
            val y = startY + idx * (cardH + gap)
            val rect = RectF(left, y, right, y + cardH)
            val clipPath = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }

            canvas.save()
            canvas.clipPath(clipPath)

            val uri = entry.photoUri
            val bmp = uri?.let { decodeSampledBitmap(context, it, cardW.toInt(), cardH.toInt()) }
            if (bmp != null) {
                drawCenterCropped(canvas, bmp, rect)
                bmp.recycle()
            } else {
                val fallback = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = entry.color }
                canvas.drawRect(rect, fallback)
            }

            // Subtle bottom scrim for badge contrast
            val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    rect.left, rect.bottom - cardH * 0.36f, rect.left, rect.bottom,
                    Color.TRANSPARENT, Color.argb(140, 0, 0, 0),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(rect.left, rect.bottom - cardH * 0.36f, rect.right, rect.bottom, scrim)

            // Corner tag: "07:30 ☕" (or "07:30 Coffee")
            val tag = if (entry.emoji != null) {
                "${formatClock(entry.startTime)} ${entry.emoji}"
            } else {
                "${formatClock(entry.startTime)} ${entry.name.take(8)}"
            }
            val tagW = tagTextPaint.measureText(tag)
            val padH = 14f
            val badgeH = 38f
            val badgeRight = rect.right - 14f
            val badgeBottom = rect.bottom - 14f
            val badgeRect = RectF(badgeRight - tagW - padH * 2f, badgeBottom - badgeH, badgeRight, badgeBottom)
            canvas.drawRoundRect(badgeRect, 12f, 12f, tagBgPaint)
            val fm = tagTextPaint.fontMetrics
            val baseline = badgeRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(tag, badgeRect.left + padH, baseline, tagTextPaint)

            canvas.restore()
        }
    }

    private fun drawCenterCropped(canvas: Canvas, src: Bitmap, dst: RectF) {
        val srcRatio = src.width.toFloat() / src.height.toFloat()
        val dstRatio = dst.width() / dst.height()
        val cropRect = if (srcRatio > dstRatio) {
            val newW = (src.height * dstRatio).toInt()
            val xOff = (src.width - newW) / 2
            Rect(xOff, 0, xOff + newW, src.height)
        } else {
            val newH = (src.width / dstRatio).toInt()
            val yOff = (src.height - newH) / 2
            Rect(0, yOff, src.width, yOff + newH)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, cropRect, dst, paint)
    }

    private fun decodeSampledBitmap(context: Context, uri: Uri, reqW: Int, reqH: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (_: Exception) {
            null
        }
    }

    /** Writes [bitmap] into cache/stories and returns a FileProvider content URI. */
    fun writeCachePng(context: Context, bitmap: Bitmap, date: LocalDate): Uri {
        val dir = File(context.cacheDir, "stories").apply { mkdirs() }
        val file = File(dir, "loglife_${date}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** Launches Instagram Stories directly, falling back to the system share sheet if Instagram isn't installed. */
    fun shareToInstagramStory(context: Context, bitmap: Bitmap, date: LocalDate) {
        val uri = writeCachePng(context, bitmap, date)
        val igIntent = Intent("com.instagram.share.ADD_TO_STORY").apply {
            setDataAndType(uri, "image/png")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canOpenIg = context.packageManager.resolveActivity(igIntent, 0) != null
        if (canOpenIg) {
            context.grantUriPermission("com.instagram.android", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(igIntent)
        } else {
            shareGeneric(context, uri)
        }
    }

    fun shareGeneric(context: Context, bitmap: Bitmap, date: LocalDate) {
        shareGeneric(context, writeCachePng(context, bitmap, date))
    }

    private fun shareGeneric(context: Context, uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, "Share your day").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    /** Saves the 1080×1920 PNG to Pictures/log.life via MediaStore. Returns true on success. */
    fun saveToGallery(context: Context, bitmap: Bitmap, date: LocalDate): Boolean {
        return try {
            val filename = "loglife_${date}_${System.currentTimeMillis() % 10_000}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/log.life")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
