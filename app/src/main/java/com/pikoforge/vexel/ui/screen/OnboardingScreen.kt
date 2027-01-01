package com.pikoforge.vexel.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.R
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.core.PrivilegeMode
import com.pikoforge.vexel.ui.components.VexelSquircleIcon
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.VexelBrandWordmarkStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun OnboardingScreen(
    onDone: (PrivilegeMode, Boolean) -> Unit
) {
    val app = VexelApplication.instance
    val palette = LocalVexelPalette.current
    val scope = rememberCoroutineScope()

    var showRisk by remember { mutableStateOf(false) }
    var busyMode by remember { mutableStateOf<PrivilegeMode?>(null) }
    var probingRoot by remember { mutableStateOf(false) }
    var inlineError by remember { mutableStateOf<String?>(null) }
    var dialogError by remember { mutableStateOf<String?>(null) }

    val basicDesc = stringResource(R.string.mode_basic_desc)
    val shizukuDesc = stringResource(R.string.mode_shizuku_desc)
    val rootDesc = stringResource(R.string.mode_root_desc)
    val probeFailedText = stringResource(R.string.risk_probe_failed)
    val shizukuNeededText = stringResource(R.string.mode_shizuku_needs_permission)
    val titleText = stringResource(R.string.onboarding_title)

    fun selectBasic() {
        if (busyMode != null) return
        inlineError = null
        busyMode = PrivilegeMode.BASIC
        app.settings.setPrivilegeMode(PrivilegeMode.BASIC)
        app.privilegeManager.refresh()
        onDone(PrivilegeMode.BASIC, false)
    }

    fun selectShizuku() {
        if (busyMode != null) return
        inlineError = null
        busyMode = PrivilegeMode.SHIZUKU
        scope.launch {
            try {
                app.settings.setPrivilegeMode(PrivilegeMode.SHIZUKU)
                withContext(Dispatchers.IO) {
                    app.privilegeManager.refresh()
                }
                app.shizukuBridge.requestPermission()
                onDone(PrivilegeMode.SHIZUKU, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                inlineError = "$shizukuNeededText ${e.message.orEmpty()}".trim()
                busyMode = null
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))

        Image(
            painter = painterResource(R.drawable.ic_vexel_logo_transparent),
            contentDescription = "Vexel",
            modifier = Modifier.size(116.dp)
        )

        Spacer(Modifier.height(18.dp))

        Text(
            text = "VEXEL",
            style = VexelBrandWordmarkStyle,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = titleText,
            style = MaterialTheme.typography.titleMedium,
            color = palette.primaryText
        )

        Spacer(Modifier.height(32.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OnboardingModeRow(
                icon = Icons.Rounded.Devices,
                title = "Dasar",
                badge = "Tanpa Izin",
                description = basicDesc,
                loading = busyMode == PrivilegeMode.BASIC,
                enabled = busyMode == null,
                onClick = ::selectBasic
            )

            OnboardingModeRow(
                icon = Icons.Rounded.Shield,
                title = "Shizuku",
                badge = "ADB",
                description = shizukuDesc,
                loading = busyMode == PrivilegeMode.SHIZUKU,
                enabled = busyMode == null,
                onClick = ::selectShizuku
            )

            OnboardingModeRow(
                icon = Icons.Rounded.AdminPanelSettings,
                title = "Root",
                badge = "Penuh",
                description = rootDesc,
                loading = busyMode == PrivilegeMode.ROOT && !showRisk,
                enabled = busyMode == null,
                onClick = {
                    if (busyMode != null) return@OnboardingModeRow
                    inlineError = null
                    dialogError = null
                    showRisk = true
                }
            )
        }

        if (inlineError != null) {
            Spacer(Modifier.height(16.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                shape = RoundedCornerShape(14.dp),
                color = palette.tileSurface
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = palette.danger,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = inlineError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { inlineError = null }) {
                        Text(text = "Tutup", color = palette.primaryText)
                    }
                }
            }
        }
    }

    RootRiskDialog(
        visible = showRisk,
        probing = probingRoot,
        error = dialogError,
        onDismiss = {
            if (!probingRoot) {
                showRisk = false
                dialogError = null
            }
        },
        onConfirm = {
            if (probingRoot) return@RootRiskDialog
            probingRoot = true
            dialogError = null
            scope.launch {
                try {
                    val probe = withContext(Dispatchers.IO) {
                        app.rootShell.probeRoot()
                    }
                    if (probe.granted && probe.writable) {
                        app.settings.setRootRiskAccepted(true)
                        app.settings.setPrivilegeMode(PrivilegeMode.ROOT)
                        app.privilegeManager.refresh()
                        probingRoot = false
                        showRisk = false
                        busyMode = PrivilegeMode.ROOT
                        onDone(PrivilegeMode.ROOT, true)
                    } else {
                        probingRoot = false
                        dialogError = probeFailedText
                    }
                } catch (e: CancellationException) {
                    probingRoot = false
                    throw e
                } catch (e: Exception) {
                    probingRoot = false
                    dialogError = "$probeFailedText ${e.message.orEmpty()}".trim()
                }
            }
        }
    )
}

@Composable
private fun OnboardingModeRow(
    icon: ImageVector,
    title: String,
    badge: String,
    description: String,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalVexelPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        VexelSquircleIcon(size = 44.dp, cornerRadius = 12.dp, gradient = true) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = CircleShape,
                    color = palette.badgeBg
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }

        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
