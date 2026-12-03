package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.RiskTier
import com.example.data.ScanRecord
import com.example.engine.LabelHighlightOverlay
import com.example.ui.theme.LocalVerdictColors
import java.io.File
import java.io.FileOutputStream

/**
 * Displays the captured label photo with pixel-aligned color-coded bounding boxes
 * over flagged TRIGGER (red) and CAUTION (amber) ingredients.
 */
@Composable
fun HighlightedLabelPhoto(
    bitmap: Bitmap,
    highlights: List<LabelHighlightOverlay>,
    modifier: Modifier = Modifier
) {
    val verdictColors = LocalVerdictColors.current
    var showBoxes by remember { mutableStateOf(true) }
    var selectedOverlay by remember(highlights) { mutableStateOf<LabelHighlightOverlay?>(highlights.firstOrNull()) }
    val aspect = remember(bitmap) {
        (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()).coerceIn(0.65f, 2.2f)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (highlights.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CenterFocusStrong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.photo_highlights_count, highlights.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showBoxes = !showBoxes }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (showBoxes) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = stringResource(R.string.cd_toggle_highlights),
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(if (showBoxes) R.string.photo_boxes_on else R.string.photo_boxes_off),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF101916))
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.cd_highlighted_photo),
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )

            if (showBoxes && highlights.isNotEmpty()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(highlights) {
                            detectTapGestures { tap ->
                                val nx = tap.x / size.width.coerceAtLeast(1)
                                val ny = tap.y / size.height.coerceAtLeast(1)
                                val hit = highlights.firstOrNull { box ->
                                    nx in (box.left - 0.03f)..(box.right + 0.03f) &&
                                        ny in (box.top - 0.03f)..(box.bottom + 0.03f)
                                }
                                if (hit != null) {
                                    selectedOverlay = hit
                                }
                            }
                        }
                ) {
                    highlights.forEach { box ->
                        val isTrigger = box.riskTier == RiskTier.TRIGGER
                        val strokeCol = if (isTrigger) Color(0xFFFF3B30) else Color(0xFFFFB020)
                        val fillCol = if (isTrigger) Color(0x55FF3B30) else Color(0x50FFB020)
                        val isSelected = selectedOverlay == box

                        val l = (box.left * size.width).coerceIn(0f, size.width)
                        val t = (box.top * size.height).coerceIn(0f, size.height)
                        val w = ((box.right - box.left) * size.width).coerceAtLeast(12f)
                        val h = ((box.bottom - box.top) * size.height).coerceAtLeast(10f)

                        drawRoundRect(
                            color = fillCol,
                            topLeft = Offset(l - 2f, t - 2f),
                            size = Size(w + 4f, h + 4f),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                        drawRoundRect(
                            color = strokeCol,
                            topLeft = Offset(l - 2f, t - 2f),
                            size = Size(w + 4f, h + 4f),
                            cornerRadius = CornerRadius(6f, 6f),
                            style = Stroke(width = if (isSelected) 3.dp.toPx() else 1.8.dp.toPx())
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = showBoxes && selectedOverlay != null) {
            val sel = selectedOverlay
            if (sel != null) {
                val isTrigger = sel.riskTier == RiskTier.TRIGGER
                val bg = if (isTrigger) verdictColors.triggerBg else verdictColors.cautionBg
                val fg = if (isTrigger) verdictColors.triggerText else verdictColors.cautionText
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = bg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${sel.canonicalEn} • \"${sel.matchedText}\"" +
                                if (sel.matchedProfiles.isNotEmpty()) " (${sel.matchedProfiles.joinToString(", ")})" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = fg
                        )
                    }
                }
            }
        }
    }
}

/**
 * Renders a crisp 1080px-wide publication-grade Verdict Card PNG and shares it
 * via FileProvider without requiring any storage permissions.
 */
object VerdictCardShareHelper {

    fun shareVisualCard(context: Context, scan: ScanRecord, fallbackCaption: String) {
        val bitmap = renderVerdictCardBitmap(scan, context)
        val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
        // Clean stale cards so cache stays tiny
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }

        val outFile = File(dir, "labellens_verdict_${System.currentTimeMillis()}.png")
        FileOutputStream(outFile).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, stream)
        }
        bitmap.recycle()

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, fallbackCaption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_verdict_chooser)))
    }

    fun renderVerdictCardBitmap(scan: ScanRecord, context: Context? = null): Bitmap {
        fun tr(resId: Int, fallback: String, vararg args: Any): String =
            context?.getString(resId, *args) ?: fallback

        val width = 1080
        val pad = 56f
        val contentWidth = (width - pad * 2).toInt()
        val ingredients = scan.decodedIngredients()
        val flagged = ingredients.filter { it.tierEnum() != RiskTier.CLEAR }.take(6)

        // Pre-measure height dynamically
        val summaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#1B2622")
            textSize = 34f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val summaryLayout = StaticLayout.Builder
            .obtain(scan.plainEnglishSummary, 0, scan.plainEnglishSummary.length, summaryPaint, contentWidth - 48)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(8f, 1f)
            .build()

        val profilesRowHeight = if (scan.checkedProfileNames.isNotEmpty()) 96 else 0
        val flagsHeight = if (flagged.isNotEmpty()) 80 + flagged.size * 92 else 0
        val facilityHeight = if (scan.crossContaminationWarning.isNotBlank()) 130 else 0
        val totalHeight = (420 + summaryLayout.height + profilesRowHeight + flagsHeight + facilityHeight + 170)
            .coerceIn(780, 1920)

        val bmp = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // Warm linen paper background
        canvas.drawColor(AndroidColor.parseColor("#FAF8F4"))

        // Deep Emerald Brand Header
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#0D3B2E")
        }
        canvas.drawRect(0f, 0f, width.toFloat(), 176f, headerPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 46f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#A7E8CC")
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(tr(R.string.app_name, "LabelLens"), pad, 86f, brandPaint)
        canvas.drawText(
            tr(
                R.string.card_header_subtitle,
                "FAMILY SHIELD CHECK CARD  •  ${scan.detectedLanguage.uppercase()}",
                scan.detectedLanguage.uppercase()
            ),
            pad,
            132f,
            subtitlePaint
        )

        // Verdict Banner
        val tier = scan.tierEnum()
        val (bannerBg, bannerBorder, bannerFg, tierTitle) = when (tier) {
            RiskTier.TRIGGER -> arrayOf("#FDECEC", "#C93B3B", "#9E1C1C", tr(R.string.card_tier_trigger, "CONFIRMED TRIGGER"))
            RiskTier.CAUTION -> arrayOf("#FEF5E4", "#C98A1C", "#8A5A06", tr(R.string.card_tier_caution, "AMBIGUOUS / VERIFY"))
            RiskTier.CLEAR -> arrayOf("#E8F6EE", "#1B7A4B", "#0E5A35", tr(R.string.card_tier_clear, "CLEAR FOR PROFILES"))
        }

        var y = 212f
        val bannerTop = y
        val bannerHeight = 148f + summaryLayout.height + 36f
        val bannerRect = RectF(pad, bannerTop, width - pad, bannerTop + bannerHeight)

        val bannerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor(bannerBg)
        }
        val bannerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor(bannerBorder)
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        canvas.drawRoundRect(bannerRect, 32f, 32f, bannerFillPaint)
        canvas.drawRoundRect(bannerRect, 32f, 32f, bannerStrokePaint)

        val tierPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor(bannerFg)
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val productPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#111D19")
            textSize = 40f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(tierTitle, pad + 30f, bannerTop + 56f, tierPaint)
        canvas.drawText(scan.productName.take(42), pad + 30f, bannerTop + 110f, productPaint)

        canvas.save()
        canvas.translate(pad + 30f, bannerTop + 136f)
        summaryLayout.draw(canvas)
        canvas.restore()

        y = bannerTop + bannerHeight + 36f

        // Per-profile chips
        if (scan.checkedProfileNames.isNotEmpty()) {
            var chipX = pad
            val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val chipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 27f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            for (pName in scan.checkedProfileNames.take(5)) {
                val pTriggers = ingredients.count { it.tierEnum() == RiskTier.TRIGGER && pName in it.matchedProfiles }
                val pCautions = ingredients.count { it.tierEnum() == RiskTier.CAUTION && pName in it.matchedProfiles }
                val (cBg, cFg, status) = when {
                    pTriggers > 0 -> Triple("#FDECEC", "#9E1C1C", tr(R.string.verdict_avoid, "Avoid"))
                    pCautions > 0 -> Triple("#FEF5E4", "#8A5A06", tr(R.string.verdict_verify, "Verify"))
                    else -> Triple("#E8F6EE", "#0E5A35", tr(R.string.verdict_clear, "Clear"))
                }
                val label = "$pName: $status"
                val w = chipTextPaint.measureText(label) + 42f
                if (chipX + w > width - pad) break
                chipPaint.color = AndroidColor.parseColor(cBg)
                canvas.drawRoundRect(RectF(chipX, y, chipX + w, y + 58f), 18f, 18f, chipPaint)
                chipTextPaint.color = AndroidColor.parseColor(cFg)
                canvas.drawText(label, chipX + 21f, y + 38f, chipTextPaint)
                chipX += w + 16f
            }
            y += 90f
        }

        // Key Flagged Ingredients
        if (flagged.isNotEmpty()) {
            val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#0D3B2E")
                textSize = 30f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText(tr(R.string.card_key_flagged, "KEY FLAGGED INGREDIENTS"), pad, y + 26f, sectionPaint)
            y += 54f

            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
            val titleP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 28f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val subP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#4F5E58")
                textSize = 23f
            }

            for (item in flagged) {
                val isTrig = item.tierEnum() == RiskTier.TRIGGER
                val accent = AndroidColor.parseColor(if (isTrig) "#C93B3B" else "#C98A1C")
                canvas.drawRoundRect(RectF(pad, y, width - pad, y + 76f), 16f, 16f, cardPaint)
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
                canvas.drawRoundRect(RectF(pad, y, pad + 12f, y + 76f), 8f, 8f, barPaint)

                titleP.color = accent
                val headerLine = "${item.canonicalEn} (${item.raw})".take(54)
                canvas.drawText(headerLine, pad + 30f, y + 34f, titleP)
                val reasonLine = item.reason.ifBlank { tr(item.tierEnum().labelRes, item.tierEnum().label) }.take(74)
                canvas.drawText(reasonLine, pad + 30f, y + 62f, subP)
                y += 88f
            }
        }

        // Cross-contamination notice
        if (scan.crossContaminationWarning.isNotBlank()) {
            y += 12f
            val facBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.parseColor("#FEF5E4") }
            canvas.drawRoundRect(RectF(pad, y, width - pad, y + 96f), 16f, 16f, facBg)
            val facTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#8A5A06")
                textSize = 25f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val facBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#3B3220")
                textSize = 23f
            }
            canvas.drawText(tr(R.string.card_facility_notice, "FACILITY / MAY CONTAIN NOTICE"), pad + 24f, y + 36f, facTitle)
            canvas.drawText(scan.crossContaminationWarning.take(72), pad + 24f, y + 70f, facBody)
            y += 116f
        }

        // Footer disclaimer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.parseColor("#6D7B75")
            textSize = 22f
        }
        canvas.drawText(
            tr(R.string.result_medical_notice, "Informational guide — always verify physical packaging for severe allergies."),
            pad,
            (totalHeight - 44).toFloat(),
            footerPaint
        )

        return bmp
    }
}
