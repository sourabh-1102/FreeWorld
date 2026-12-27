package com.music.bitchord.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.AppUpdateChecker
import kotlinx.coroutines.delay

/** How long the thank-you stays if the system's own screen does not take over first. */
private const val THANKS_MS = 8_000L

/**
 * Explains Android's "install unknown apps" switch before sending anyone to it,
 * and carries on with the install by itself once they come back with it on.
 *
 * Always composed, though it draws nothing unless an install is waiting on that
 * switch: some Android versions restart the app when it is flipped, and then the
 * resume below is what finishes the job.
 */
@Composable
fun InstallPermissionScreen() {
    val context = LocalContext.current
    val step by AppUpdateChecker.permissionStep.collectAsStateWithLifecycle()

    LifecycleResumeEffect(Unit) {
        AppUpdateChecker.resumeInstall(context)
        onPauseOrDispose { }
    }

    val current = step ?: return
    val thanks = current == AppUpdateChecker.PermissionStep.Granted
    val dismiss = { AppUpdateChecker.closePermission(context) }

    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Badge(if (thanks) Icons.Rounded.Check else Icons.Rounded.Download)
                Text(
                    text = stringResource(if (thanks) R.string.install_permission_thanks else R.string.install_permission_title),
                    modifier = Modifier.padding(top = 24.dp),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(if (thanks) R.string.install_permission_installing else R.string.install_permission_body),
                    modifier = Modifier.padding(top = 10.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                )
                if (thanks) {
                    LaunchedEffect(Unit) {
                        delay(THANKS_MS)
                        dismiss()
                    }
                    TextButton(onClick = dismiss, modifier = Modifier.padding(top = 20.dp)) {
                        Text(stringResource(R.string.close))
                    }
                } else {
                    Column(
                        modifier = Modifier.padding(top = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Point(Icons.Rounded.Settings, stringResource(R.string.install_permission_step))
                        Point(Icons.Rounded.Lock, stringResource(R.string.install_permission_signed))
                    }
                    Spacer(Modifier.height(32.dp))
                    Button(
                        onClick = { AppUpdateChecker.openInstallPermission(context) },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        Text(stringResource(R.string.install_permission_continue), fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = dismiss, modifier = Modifier.padding(top = 6.dp)) {
                        Text(stringResource(R.string.later))
                    }
                }
            }
        }
    }
}

@Composable
private fun Badge(icon: ImageVector) {
    Box(
        Modifier
            .size(76.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
    }
}
