package com.pikoforge.vexel.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pikoforge.vexel.R
import com.pikoforge.vexel.ui.theme.BorderStrokeWidth
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.VexelCardRadius
import com.pikoforge.vexel.ui.theme.VexelDialogRadius
import com.pikoforge.vexel.ui.theme.tabular

/**
 * Kartu standar instrumen teknis Vexel dengan border halus 1.dp.
 */
@Composable
fun VexelCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalVexelPalette.current
    val shape = RoundedCornerShape(VexelCardRadius)
    val border = BorderStroke(BorderStrokeWidth, palette.borderSubtle)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = palette.cardSurface,
            border = border
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                content = content
            )
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = palette.cardSurface,
            border = border
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                content = content
            )
        }
    }
}

/**
 * Ring gauge beranimasi halus dengan ujung StrokeCap.Round dan track #282D3D.
 */
@Composable
fun VexelRingGauge(
    progress: Float,
    label: String,
    valueText: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 92.dp,
    strokeWidth: Dp = 8.dp
) {
    val palette = LocalVexelPalette.current
    val trackColor = palette.track
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "ring_gauge_$label"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val diameter = this.size.minDimension - strokePx
            val topLeft = Offset(inset, inset)
            val arcSize = Size(diameter, diameter)

            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            if (animated > 0.001f) {
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = animated * 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleMedium.tabular(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            if (label.isNotBlank()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Linear progress bar tipis beranimasi untuk RAM/Swap.
 */
@Composable
fun VexelLinearBar(
    progress: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp
) {
    val palette = LocalVexelPalette.current
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
        label = "linear_bar"
    )
    val trackColor = palette.track

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            size = size,
            cornerRadius = radius
        )
        val fillWidth = (size.width * animated).coerceAtLeast(0f)
        if (fillWidth > 1f) {
            drawRoundRect(
                color = accentColor,
                size = Size(fillWidth, size.height),
                cornerRadius = radius
            )
        }
    }
}

/**
 * Kartu vertikal per-core CPU dengan batang isi naik dari bawah dan transisi warna beban.
 */
@Composable
fun VexelCpuCoreBar(
    coreIndex: Int,
    percent: Double,
    curMhzText: String,
    rangeText: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    val clamped = (percent / 100.0).toFloat().coerceIn(0f, 1f)
    val animatedFill by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "cpu_core_$coreIndex"
    )
    val targetColor = when {
        percent >= 80.0 -> palette.danger
        percent >= 50.0 -> palette.warning
        else -> MaterialTheme.colorScheme.primary
    }
    val barColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 280),
        label = "cpu_color_$coreIndex"
    )

    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .height(92.dp)
            .clip(shape)
            .background(palette.tileSurface)
    ) {
        // Rising fill from bottom
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(animatedFill)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            barColor.copy(alpha = 0.40f),
                            barColor.copy(alpha = 0.14f)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "C$coreIndex",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${String.format(java.util.Locale.US, "%.0f", percent)}%",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = barColor
                )
            }
            Text(
                text = curMhzText,
                style = MaterialTheme.typography.titleSmall.tabular(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = rangeText,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Clip
            )
        }
    }
}

/**
 * Sparkline telemetri mulus pada Canvas dengan area fill gradasi transparan.
 * Seluruh warna di-hoist di luar Canvas dan skala memakai dp.toPx().
 */
@Composable
fun VexelSparkline(
    samples: List<Float>,
    accentColor: Color,
    modifier: Modifier = Modifier,
    minValue: Float = 0f,
    maxValue: Float = 100f,
    strokeWidth: Dp = 2.dp
) {
    val palette = LocalVexelPalette.current
    val gridColor = palette.borderSubtle.copy(alpha = 0.5f)
    val fillTop = accentColor.copy(alpha = 0.30f)
    val fillBottom = accentColor.copy(alpha = 0.02f)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val linePx = strokeWidth.toPx()

        // Hairline guide line at mid
        drawLine(
            color = gridColor,
            start = Offset(0f, h * 0.5f),
            end = Offset(w, h * 0.5f),
            strokeWidth = 1.dp.toPx()
        )

        if (samples.size < 2 || w <= 0f || h <= 0f) return@Canvas
        val range = (maxValue - minValue).coerceAtLeast(1e-3f)
        val stepX = w / (samples.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val areaPath = Path()
        samples.forEachIndexed { idx, value ->
            val norm = ((value - minValue) / range).coerceIn(0f, 1f)
            val x = idx * stepX
            val y = h - norm * (h - linePx * 2f) - linePx
            if (idx == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, h)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
        }
        areaPath.lineTo((samples.size - 1) * stepX, h)
        areaPath.close()

        drawPath(
            path = areaPath,
            brush = Brush.verticalGradient(colors = listOf(fillTop, fillBottom))
        )
        drawPath(
            path = linePath,
            color = accentColor,
            style = Stroke(width = linePx, cap = StrokeCap.Round)
        )
    }
}

/**
 * Helper modifier untuk efek blur latar khusus Android 12+ (API 31+).
 * Pada API 26-30, aman tanpa crash karena hanya mengembalikan modifier asli.
 */
fun Modifier.vexelBackdropBlur(active: Boolean): Modifier {
    return if (active && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        this.blur(12.dp)
    } else {
        this
    }
}

/**
 * Dialog modal membulat 24.dp dengan scrim gelap #08090D alpha 0.72f dan tombol pill.
 */
@Composable
fun VexelBlurredDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean = true,
    dismissText: String? = null,
    onDismissButton: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalVexelPalette.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.scrim)
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(VexelDialogRadius),
                color = palette.cardSurface,
                border = BorderStroke(BorderStrokeWidth, palette.borderSubtle),
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    content()
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (dismissText != null && onDismissButton != null) {
                            Button(
                                onClick = onDismissButton,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.tileSurface,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                )
                            ) {
                                Text(text = dismissText, maxLines = 1)
                            }
                        }
                        Button(
                            onClick = onConfirm,
                            enabled = confirmEnabled,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text(text = confirmText, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dialog progres saat menjalankan perintah Root/Shizuku atau menerapkan preset.
 */
@Composable
fun VexelLoadingDialog(message: String = "Processing...") {
    val palette = LocalVexelPalette.current
    Dialog(
        onDismissRequest = { /* modal blocking selama operasi berlangsung */ },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(VexelDialogRadius),
            color = palette.cardSurface,
            border = BorderStroke(BorderStrokeWidth, palette.borderSubtle)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = palette.track
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/**
 * Snackbar / toast berbentuk pil mengambang dengan ikon aplikasi kecil.
 */
@Composable
fun VexelToastPill(
    message: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = palette.tileSurface,
        border = BorderStroke(BorderStrokeWidth, palette.borderSubtle),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_vexel_logo_transparent),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Badge squircle 40.dp / 44.dp tonal gradasi lembut aksen logo.
 */
@Composable
fun VexelSquircleIcon(
    size: Dp = 40.dp,
    cornerRadius: Dp = 12.dp,
    gradient: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = LocalVexelPalette.current
    val bgModifier = if (gradient) {
        Modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    MaterialTheme.colorScheme.primary,
                    palette.accentGradientEnd
                )
            )
        )
    } else {
        Modifier.background(palette.badgeBg)
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .then(bgModifier),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * Tombol aksi bulat 48x48 dp simetris untuk header Monitor.
 * Mendukung ketuk tunggal maupun tekan lama (untuk reset tema FOLLOW_SYSTEM).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VexelCircularIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    content: @Composable () -> Unit
) {
    val palette = LocalVexelPalette.current
    Surface(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = CircleShape,
        color = palette.cardSurface,
        border = BorderStroke(BorderStrokeWidth, palette.borderSubtle)
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

/**
 * Grafik live radar waveform berbasis ring buffer sampel aktual (40..60 titik).
 * Interpolasi halus cubic bezier, titik indikator depan aktif, sapuan gradien ekor,
 * terkunci pada rentang [minValue, maxValue], atau garis datar netral saat dibatasi OS.
 */
@Composable
fun VexelRadarWaveform(
    samples: List<Float>,
    accentColor: Color,
    active: Boolean,
    modifier: Modifier = Modifier,
    minValue: Float = 0f,
    maxValue: Float = 100f,
    strokeWidth: Dp = 2.dp,
    reduceMotion: Boolean = false
) {
    val palette = LocalVexelPalette.current
    val gridColor = palette.borderSubtle.copy(alpha = 0.65f)
    val inactiveColor = palette.track
    val fillTop = accentColor.copy(alpha = 0.28f)
    val fillBottom = accentColor.copy(alpha = 0.02f)
    val haloColor = accentColor.copy(alpha = 0.26f)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val linePx = strokeWidth.toPx()

        // Horizontal reference grid lines (25%, 50%, 75%)
        val gridStroke = 0.8.dp.toPx()
        listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
            val gy = h * frac
            drawLine(
                color = gridColor,
                start = Offset(0f, gy),
                end = Offset(w, gy),
                strokeWidth = gridStroke
            )
        }

        if (!active || samples.isEmpty()) {
            // Honest neutral inactive flat line when OS blocks telemetry
            val baseY = h - linePx * 2f
            drawLine(
                color = inactiveColor,
                start = Offset(0f, baseY),
                end = Offset(w, baseY),
                strokeWidth = linePx,
                cap = StrokeCap.Round
            )
            return@Canvas
        }

        val range = (maxValue - minValue).coerceAtLeast(1e-3f)
        val count = samples.size
        val points = samples.mapIndexed { idx, raw ->
            val clamped = ((raw - minValue) / range).coerceIn(0f, 1f)
            val x = if (count == 1) w else (idx.toFloat() / (count - 1).toFloat()) * w
            val y = h - clamped * (h - linePx * 3f) - linePx * 1.5f
            Offset(x, y)
        }

        val linePath = Path()
        val areaPath = Path()
        linePath.moveTo(points.first().x, points.first().y)
        areaPath.moveTo(points.first().x, h)
        areaPath.lineTo(points.first().x, points.first().y)

        if (points.size >= 2) {
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val curr = points[i]
                if (reduceMotion) {
                    linePath.lineTo(curr.x, curr.y)
                    areaPath.lineTo(curr.x, curr.y)
                } else {
                    val midX = (prev.x + curr.x) / 2f
                    linePath.cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                    areaPath.cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                }
            }
        }
        areaPath.lineTo(points.last().x, h)
        areaPath.close()

        drawPath(
            path = areaPath,
            brush = Brush.verticalGradient(colors = listOf(fillTop, fillBottom))
        )
        drawPath(
            path = linePath,
            color = accentColor,
            style = Stroke(width = linePx, cap = StrokeCap.Round)
        )

        // Active leading radar dot
        val head = points.last()
        drawCircle(
            color = haloColor,
            radius = linePx * 3.2f,
            center = head
        )
        drawCircle(
            color = accentColor,
            radius = linePx * 1.7f,
            center = head
        )
    }
}

/**
 * 3-ring konsentris untuk Memori: luar = RAM, tengah = ZRAM, dalam = Swap.
 * Menggunakan StrokeCap.Round dan track redup senada.
 */
@Composable
fun VexelConcentricMemoryRings(
    ramRatio: Float,
    zramRatio: Float,
    swapRatio: Float,
    ramColor: Color,
    zramColor: Color,
    swapColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 88.dp,
    strokeWidth: Dp = 6.dp,
    gap: Dp = 4.dp
) {
    val animRam by animateFloatAsState(
        targetValue = ramRatio.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "mem_ring_ram"
    )
    val animZram by animateFloatAsState(
        targetValue = zramRatio.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "mem_ring_zram"
    )
    val animSwap by animateFloatAsState(
        targetValue = swapRatio.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "mem_ring_swap"
    )

    val ramTrack = ramColor.copy(alpha = 0.20f)
    val zramTrack = zramColor.copy(alpha = 0.20f)
    val swapTrack = swapColor.copy(alpha = 0.20f)

    Canvas(modifier = modifier.size(size)) {
        val sw = strokeWidth.toPx()
        val gp = gap.toPx()
        val rings = listOf(
            Triple(0f, animRam, ramColor to ramTrack),
            Triple(1f, animZram, zramColor to zramTrack),
            Triple(2f, animSwap, swapColor to swapTrack)
        )
        rings.forEach { (idx, progress, colors) ->
            val inset = sw / 2f + idx * (sw + gp)
            val diameter = (this.size.minDimension - inset * 2f).coerceAtLeast(4f)
            val tl = Offset(inset, inset)
            val sz = Size(diameter, diameter)
            drawArc(
                color = colors.second,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = tl,
                size = sz,
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
            if (progress > 0.002f) {
                drawArc(
                    color = colors.first,
                    startAngle = -90f,
                    sweepAngle = progress * 360f,
                    useCenter = false,
                    topLeft = tl,
                    size = sz,
                    style = Stroke(width = sw, cap = StrokeCap.Round)
                )
            }
        }
    }
}

/**
 * KeyValueRow universal anti teks terjepit 1 huruf per baris:
 * Nilai pendek memakai Row (42% label / 12.dp / 58% nilai rata kanan),
 * nilai panjang atau forceStacked otomatis bertumpuk vertikal Column rata kiri.
 */
@Composable
fun KeyValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    forceStacked: Boolean = false,
    monospaced: Boolean = false
) {
    val stack = forceStacked || value.length > 26 || value.contains('\n')
    val valueStyle = if (monospaced) {
        MaterialTheme.typography.bodySmall.copy(
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            fontFeatureSettings = "tnum"
        )
    } else {
        MaterialTheme.typography.bodySmall.tabular()
    }
    if (stack) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = valueStyle,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                modifier = Modifier.weight(0.42f)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = valueStyle,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.58f)
            )
        }
    }
}

/**
 * Ikon termometer dinamis berlapis Canvas dengan:
 * - Tabung kaca outline tebal 2.4.dp dan bohlam bawah
 * - Kolom cairan animasi halus (20.0 C -> 0.14f sampai 80.0 C -> 0.94f; kosong saat null)
 * - 5 garis skala horizontal di kanan tabung yang menyala sesuai tinggi cairan
 * - Transisi warna halus mengikuti tier suhu (Normal / Hangat / Panas / Kritis)
 */
@Composable
fun DynamicThermometerIcon(
    tempCelsius: Double?,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp
) {
    val palette = LocalVexelPalette.current
    val targetColor = when {
        tempCelsius == null -> MaterialTheme.colorScheme.onSurfaceVariant
        tempCelsius >= 70.0 -> palette.thermalCritical
        tempCelsius >= 55.0 -> palette.thermalHot
        tempCelsius >= 40.0 -> palette.thermalWarm
        else -> palette.thermalNormal
    }
    val targetLevel = if (tempCelsius == null) {
        0f
    } else {
        val norm = ((tempCelsius - 20.0) / 60.0).toFloat().coerceIn(0f, 1f)
        0.14f + norm * 0.80f
    }

    val animLevel by animateFloatAsState(
        targetValue = targetLevel,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "thermo_level"
    )
    val animColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 360),
        label = "thermo_color"
    )
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.40f)
    val outlineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokePx = 2.4.dp.toPx()

        val tubeCenterX = w * 0.36f
        val tubeW = w * 0.24f
        val tubeLeft = tubeCenterX - tubeW / 2f
        val tubeTop = h * 0.10f
        val bulbRadius = w * 0.22f
        val bulbCenterY = h - bulbRadius - strokePx
        val tubeBottom = bulbCenterY - bulbRadius * 0.45f
        val tubeHeight = (tubeBottom - tubeTop).coerceAtLeast(4f)

        // Outer glass tube outline
        drawRoundRect(
            color = outlineColor,
            topLeft = Offset(tubeLeft, tubeTop),
            size = Size(tubeW, tubeHeight + bulbRadius * 0.5f),
            cornerRadius = CornerRadius(tubeW / 2f, tubeW / 2f),
            style = Stroke(width = strokePx)
        )
        // Outer bulb
        drawCircle(
            color = outlineColor,
            radius = bulbRadius,
            center = Offset(tubeCenterX, bulbCenterY),
            style = Stroke(width = strokePx)
        )

        // Inner liquid bulb fill
        val innerGap = strokePx * 1.15f
        if (tempCelsius != null) {
            drawCircle(
                color = animColor,
                radius = (bulbRadius - innerGap).coerceAtLeast(2f),
                center = Offset(tubeCenterX, bulbCenterY)
            )
            // Rising liquid column
            val colW = (tubeW - innerGap * 1.5f).coerceAtLeast(2f)
            val colLeft = tubeCenterX - colW / 2f
            val colFullH = (tubeBottom - (tubeTop + innerGap)).coerceAtLeast(2f)
            val colH = (colFullH * animLevel).coerceAtLeast(2f)
            val colTop = tubeBottom - colH
            drawRoundRect(
                color = animColor,
                topLeft = Offset(colLeft, colTop),
                size = Size(colW, colH + bulbRadius * 0.4f),
                cornerRadius = CornerRadius(colW / 2f, colW / 2f)
            )
        }

        // 5 horizontal tick marks to the right of the tube
        val tickXStart = tubeLeft + tubeW + w * 0.10f
        val tickXEnd = w * 0.90f
        val tickStroke = 2.1.dp.toPx()
        for (i in 0..4) {
            val frac = i / 4f // 0 bottom .. 1 top
            val y = tubeBottom - (tubeHeight - innerGap) * (0.14f + frac * 0.78f)
            val lit = tempCelsius != null && animLevel >= (0.14f + frac * 0.78f) - 0.04f
            drawLine(
                color = if (lit) animColor else mutedColor,
                start = Offset(tickXStart, y),
                end = Offset(tickXEnd, y),
                strokeWidth = tickStroke,
                cap = StrokeCap.Round
            )
        }
    }
}
