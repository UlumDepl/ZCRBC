package com.pikoforge.vexel.ui.splash

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pikoforge.vexel.R
import com.pikoforge.vexel.ui.theme.LocalVexelIsDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Penanda tingkat proses agar Splash VEXEL hanya diputar satu kali saat cold-start,
 * tidak pernah berulang saat rotasi layar, toggle tema, recreate() bahasa, atau resume.
 */
object SplashState {
    @Volatile
    var hasShownSplashThisProcess: Boolean = false
}

/**
 * Overlay splash minimalis VEXEL:
 * - Memakai aset PNG transparan asli repo (`ic_vexel_logo_transparent`, bukan adaptive icon mipmap).
 * - Non-blocking: berjalan murni di Main UI coroutine (~1040 ms) tanpa menunggu Root/sensor.
 * - Light Mode: logo dibungkus badge rounded (RoundedCornerShape 24.dp, 96..104.dp, fill #141721, border 1.dp #D0D7E6, padding 16.dp) agar kedua sayap kontras tinggi.
 * - Dark Mode: logo transparan langsung seperti semula.
 */
@Composable
fun VexelSplashOverlay(
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        Settings.Global.getInt(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1000
        ) <= 0
    }
    val isDark = LocalVexelIsDark.current

    val alpha = remember { Animatable(if (reduceMotion) 1f else 0.15f) }
    val scale = remember { Animatable(if (reduceMotion) 1f else 0.92f) }

    LaunchedEffect(Unit) {
        SplashState.hasShownSplashThisProcess = true
        if (reduceMotion) {
            delay(360L)
            alpha.animateTo(0f, animationSpec = tween(160))
        } else {
            val enterAlpha = launch {
                alpha.animateTo(1f, animationSpec = tween(280, easing = FastOutSlowInEasing))
            }
            val enterScale = launch {
                scale.animateTo(1f, animationSpec = tween(280, easing = FastOutSlowInEasing))
            }
            enterAlpha.join()
            enterScale.join()
            delay(540L)
            alpha.animateTo(0f, animationSpec = tween(220, easing = FastOutLinearInEasing))
        }
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .graphicsLayer { this.alpha = alpha.value },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
        ) {
            if (isDark) {
                Image(
                    painter = painterResource(R.drawable.ic_vexel_logo_transparent),
                    contentDescription = "Vexel",
                    modifier = Modifier.size(96.dp)
                )
            } else {
                Surface(
                    modifier = Modifier.size(104.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFF141721),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFD0D7E6))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_vexel_logo_transparent),
                            contentDescription = "Vexel",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "VEXEL",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}
