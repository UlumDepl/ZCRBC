package com.pikoforge.vexel.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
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
                    text = "${"%.0f".format(percent)}%",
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
fun VexelLoadingDialog(message: String = "Memproses...") {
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
