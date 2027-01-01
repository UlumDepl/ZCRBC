package com.pikoforge.vexel.ui

import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.core.locale.LocaleHelper
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.ui.theme.VexelTheme

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { false }
        splashScreen.setOnExitAnimationListener { splashScreenView ->
            splashScreenView.remove()
        }

        super.onCreate(savedInstanceState)
        VexelLogManager.event(TAG, "onCreate: sdk=${Build.VERSION.SDK_INT}, restored=${savedInstanceState != null}")

        enableEdgeToEdge()
        setContent {
            VexelTheme {
                AppNavigation(
                    onLanguageSelected = { mode ->
                        val app = application as? VexelApplication
                        app?.settings?.setLanguageMode(mode)
                        app?.let {
                            VexelLogManager.updateUiPreferences(
                                languageLabel = mode.name,
                                themeLabel = it.settings.getThemeMode().name
                            )
                        }
                        VexelLogManager.event(TAG, "Bahasa diubah ke ${mode.name}")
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
                VexelLogManager.refreshStatsAsync()
            }
        })
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
