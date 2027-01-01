package com.pikoforge.vexel.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.core.locale.LocaleHelper
import com.pikoforge.vexel.ui.theme.VexelTheme

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val splashStartMs = SystemClock.uptimeMillis()

        super.onCreate(savedInstanceState)

        splashScreen.setKeepOnScreenCondition {
            val elapsed = SystemClock.uptimeMillis() - splashStartMs
            val appReady = (application as? VexelApplication)?.isSettingsReady() == true
            !appReady && elapsed < MAX_SPLASH_HOLD_MS
        }

        splashScreen.setOnExitAnimationListener { splashScreenView ->
            val targetView = splashScreenView.view
            val fadeOut = ObjectAnimator.ofFloat(targetView, View.ALPHA, 1f, 0f)
            val scaleX = ObjectAnimator.ofFloat(targetView, View.SCALE_X, 1f, 1.04f)
            val scaleY = ObjectAnimator.ofFloat(targetView, View.SCALE_Y, 1f, 1.04f)
            val animatorSet = AnimatorSet().apply {
                duration = SPLASH_EXIT_DURATION_MS
                interpolator = DecelerateInterpolator()
                playTogether(fadeOut, scaleX, scaleY)
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        splashScreenView.remove()
                    }

                    override fun onAnimationCancel(animation: Animator) {
                        splashScreenView.remove()
                    }
                })
            }
            animatorSet.start()
        }

        enableEdgeToEdge()
        setContent {
            VexelTheme {
                AppNavigation(
                    onLanguageSelected = { mode ->
                        val app = application as? VexelApplication
                        app?.settings?.setLanguageMode(mode)
                        LocaleHelper.applyAppLocale(this, mode)
                        recreate()
                    }
                )
            }
        }
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val app = application as? VexelApplication
                app?.privilegeManager?.refresh()
                app?.capabilityRepository?.refresh()
            }
        })
    }

    companion object {
        private const val MAX_SPLASH_HOLD_MS = 700L
        private const val SPLASH_EXIT_DURATION_MS = 400L
    }
}
