package uniremote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uniremote.core.controller.LinkState
import uniremote.core.controller.RemoteController
import uniremote.core.controller.RemoteUiState
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.model.TvCapabilities
import kotlinx.coroutines.delay

/**
 * Schermata unica del telecomando, condivisa tra Android e Desktop.
 * - [onTextDialogChange] segnala quando la finestra di invio testo è aperta (per disattivare le scorciatoie da tastiera).
 */
@Composable
fun UniRemoteApp(
    controller: RemoteController,
    modifier: Modifier = Modifier,
    onTextDialogChange: (Boolean) -> Unit = {},
) {
    val state by controller.state.collectAsState()
    val haptics = LocalHapticFeedback.current
    var showPicker by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    var showText by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showApps by remember { mutableStateOf(false) }
    var showWake by remember { mutableStateOf(false) }

    LaunchedEffect(showText) { onTextDialogChange(showText) }
    DisposableEffect(Unit) { onDispose { onTextDialogChange(false) } }

    val press: (RemoteCommand) -> Unit = { command ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        controller.send(command)
    }

    UniRemoteTheme {
        Box(modifier.fillMaxSize().background(UniColors.Ink)) {
            Column(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp)
                    .padding(top = 14.dp, bottom = 14.dp),
            ) {
                TopBar(state = state, onOpenPicker = { showPicker = true })
                StatusArea(state, onDismissError = controller::dismissError, onDismissNotice = controller::dismissNotice)
                Spacer(Modifier.weight(0.6f))
                MainPad(state, onCommand = press)
                Spacer(Modifier.weight(0.5f))
                QuickRow(state, onCommand = press)
                Spacer(Modifier.height(8.dp))
                AppShortcuts(
                    state = state,
                    onApp = { app ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        controller.launchApp(app)
                    },
                )
                Spacer(Modifier.height(8.dp))
                ExtraControls(
                    state = state,
                    expanded = showMore,
                    onToggle = { showMore = !showMore },
                    onCommand = press,
                    onText = { showText = true },
                    onTimer = { showTimer = true },
                    onApps = {
                        controller.loadTvApps()
                        showApps = true
                    },
                    onWake = { showWake = true },
                )
                Spacer(Modifier.weight(0.4f))
            }
        }
        if (showPicker) {
            DevicePickerDialog(
                state = state,
                onDismiss = { showPicker = false },
                onSelect = { id ->
                    showPicker = false
                    controller.selectDevice(id)
                },
                onForget = controller::forgetDevice,
                onScan = { controller.scan() },
                onManual = {
                    showPicker = false
                    showManual = true
                },
            )
        }
        if (showManual) {
            ManualDeviceDialog(
                onDismiss = { showManual = false },
                onAdd = { ip, mac, brand ->
                    showManual = false
                    controller.addManualDevice(ip, mac, brand)
                },
            )
        }
        if (showText) {
            TextInputDialog(
                deviceName = state.selectedDevice?.name ?: "TV",
                onDismiss = { showText = false },
                onSend = { text ->
                    showText = false
                    controller.sendText(text)
                },
            )
        }
        if (showTimer) {
            SleepTimerDialog(
                active = state.sleepTimerEndsAt != null,
                activeMinutes = state.sleepTimerMinutesLeft,
                onDismiss = { showTimer = false },
                onSet = { minutes ->
                    showTimer = false
                    controller.setSleepTimer(minutes)
                },
                onCancelTimer = {
                    showTimer = false
                    controller.cancelSleepTimer()
                },
            )
        }
        if (showApps) {
            TvAppsDialog(
                state = state,
                onDismiss = { showApps = false },
                onRefresh = { controller.loadTvApps() },
                onOpen = { app -> controller.openTvApp(app) },
                onUninstall = { app -> controller.uninstallTvApp(app) },
                onInstallWeb = { name, url -> controller.installWebApp(name, url) },
            )
        }
        if (showWake) {
            WakeOnLanDialog(
                device = state.selectedDevice,
                notice = state.notice,
                error = state.error,
                onDismiss = { showWake = false },
                onSaveMac = { mac -> controller.updateDeviceMac(mac) },
                onWake = { controller.wakeTv() },
            )
        }
        state.pinRequest?.let { request ->
            PinDialog(request = request, busy = state.isBusy, onSubmit = controller::submitPin, onCancel = controller::cancelPin)
        }
    }
}

@Composable
private fun TopBar(state: RemoteUiState, onOpenPicker: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = onOpenPicker,
            shape = RoundedCornerShape(16.dp),
            color = UniColors.Surface,
            modifier = Modifier.fillMaxWidth().height(58.dp),
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusDot(state.link)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = state.selectedDevice?.name ?: "Seleziona TV",
                        color = UniColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = state.selectedDevice?.let { "${it.brand.displayName} · ${it.ip}" } ?: "Nessuna TV selezionata"
                    Text(
                        text = subtitle,
                        color = UniColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ArrowIcon(ArrowDirection.DOWN, UniColors.TextMuted, Modifier.size(12.dp))
            }
        }
    }
}

@Composable
private fun StatusDot(link: LinkState) {
    val color = when (link) {
        LinkState.CONNECTED -> UniColors.Accent
        LinkState.CONNECTING, LinkState.PAIRING -> UniColors.Accent.copy(alpha = 0.55f)
        LinkState.DISCONNECTED -> UniColors.TextMuted
    }
    Box(Modifier.size(9.dp).clip(CircleShape).background(color))
}

@Composable
private fun StatusArea(state: RemoteUiState, onDismissError: () -> Unit, onDismissNotice: () -> Unit) {
    val error = state.error
    val notice = state.notice
    if (error == null && notice == null) return
    if (error == null && notice != null) {
        LaunchedEffect(notice) {
            delay(2500)
            onDismissNotice()
        }
    }
    Spacer(Modifier.height(10.dp))
    Surface(shape = RoundedCornerShape(14.dp), color = UniColors.SurfaceHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(6.dp).clip(CircleShape).background(if (error != null) UniColors.Error else UniColors.Accent)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = error ?: notice ?: "",
                color = if (error != null) UniColors.TextPrimary else UniColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f).padding(vertical = 6.dp),
            )
            Surface(
                onClick = { if (error != null) onDismissError() else onDismissNotice() },
                shape = RoundedCornerShape(10.dp),
                color = UniColors.SurfaceHigh,
            ) {
                Text(
                    text = "Chiudi",
                    color = UniColors.Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun MainPad(state: RemoteUiState, onCommand: (RemoteCommand) -> Unit) {
    val connected = state.isConnected
    val caps = state.selectedDevice?.capabilities
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(
            Modifier.width(54.dp).height(216.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RockerButton("+", 22, enabled = connected && caps.allows(RemoteCommand.VOLUME_UP), modifier = Modifier.fillMaxWidth().weight(1f)) {
                onCommand(RemoteCommand.VOLUME_UP)
            }
            Surface(
                onClick = { onCommand(RemoteCommand.MUTE) },
                enabled = connected && caps.allows(RemoteCommand.MUTE),
                shape = RoundedCornerShape(18.dp),
                color = UniColors.Surface,
                modifier = Modifier.fillMaxWidth().height(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    MuteIcon(if (connected && caps.allows(RemoteCommand.MUTE)) UniColors.TextPrimary else UniColors.TextMuted, Modifier.size(20.dp))
                }
            }
            RockerButton("−", 22, enabled = connected && caps.allows(RemoteCommand.VOLUME_DOWN), modifier = Modifier.fillMaxWidth().weight(1f)) {
                onCommand(RemoteCommand.VOLUME_DOWN)
            }
        }

        DPad(state, onCommand)

        Column(
            Modifier.width(54.dp).height(216.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RockerButton("CH+", 12, enabled = connected && caps.allows(RemoteCommand.CHANNEL_UP), modifier = Modifier.fillMaxWidth().weight(1f)) {
                onCommand(RemoteCommand.CHANNEL_UP)
            }
            RockerButton("CH−", 12, enabled = connected && caps.allows(RemoteCommand.CHANNEL_DOWN), modifier = Modifier.fillMaxWidth().weight(1f)) {
                onCommand(RemoteCommand.CHANNEL_DOWN)
            }
        }
    }
}

private fun TvCapabilities?.allows(command: RemoteCommand): Boolean = this != null && supports(command)

@Composable
private fun RockerButton(label: String, fontSize: Int, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        color = UniColors.Surface,
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                color = if (enabled) UniColors.TextPrimary else UniColors.TextMuted,
                fontSize = fontSize.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun DPad(state: RemoteUiState, onCommand: (RemoteCommand) -> Unit) {
    val connected = state.isConnected
    val caps = state.selectedDevice?.capabilities
    Box(
        Modifier.size(216.dp).clip(CircleShape).background(UniColors.Surface).border(1.dp, UniColors.Outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxSize().padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DPadArrow(ArrowDirection.UP, RemoteCommand.UP, connected && caps.allows(RemoteCommand.UP), onCommand)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                DPadArrow(ArrowDirection.LEFT, RemoteCommand.LEFT, connected && caps.allows(RemoteCommand.LEFT), onCommand)
                Surface(
                    onClick = { onCommand(RemoteCommand.OK) },
                    enabled = connected && caps.allows(RemoteCommand.OK),
                    shape = CircleShape,
                    color = UniColors.SurfaceHigh,
                    border = BorderStroke(1.dp, UniColors.Outline),
                    modifier = Modifier.size(76.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "OK",
                            color = if (connected && caps.allows(RemoteCommand.OK)) UniColors.TextPrimary else UniColors.TextMuted,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                DPadArrow(ArrowDirection.RIGHT, RemoteCommand.RIGHT, connected && caps.allows(RemoteCommand.RIGHT), onCommand)
            }
            DPadArrow(ArrowDirection.DOWN, RemoteCommand.DOWN, connected && caps.allows(RemoteCommand.DOWN), onCommand)
        }
    }
}

@Composable
private fun DPadArrow(direction: ArrowDirection, command: RemoteCommand, enabled: Boolean, onCommand: (RemoteCommand) -> Unit) {
    Surface(
        onClick = { onCommand(command) },
        enabled = enabled,
        shape = CircleShape,
        color = UniColors.Surface,
        modifier = Modifier.size(56.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            ArrowIcon(direction, if (enabled) UniColors.TextPrimary else UniColors.TextMuted, Modifier.size(22.dp))
        }
    }
}

@Composable
private fun QuickRow(state: RemoteUiState, onCommand: (RemoteCommand) -> Unit) {
    val connected = state.isConnected
    val caps = state.selectedDevice?.capabilities
    val device = state.selectedDevice
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val backEnabled = connected && caps.allows(RemoteCommand.BACK)
        QuickButton(Modifier.weight(1f), backEnabled, onClick = { onCommand(RemoteCommand.BACK) }) {
            BackIcon(if (backEnabled) UniColors.TextPrimary else UniColors.TextMuted, Modifier.size(22.dp))
        }
        val homeEnabled = connected && caps.allows(RemoteCommand.HOME)
        QuickButton(Modifier.weight(1f), homeEnabled, onClick = { onCommand(RemoteCommand.HOME) }) {
            HomeIcon(if (homeEnabled) UniColors.TextPrimary else UniColors.TextMuted, Modifier.size(22.dp))
        }
        val playEnabled = connected && caps.allows(RemoteCommand.PLAY_PAUSE)
        QuickButton(Modifier.weight(1f), playEnabled, onClick = { onCommand(RemoteCommand.PLAY_PAUSE) }) {
            PlayPauseIcon(if (playEnabled) UniColors.TextPrimary else UniColors.TextMuted, Modifier.size(22.dp))
        }
        val powerEnabled = device != null && (connected || device.wakeOnLanAvailable)
        val powerTint = when {
            !powerEnabled -> UniColors.TextMuted
            connected -> UniColors.Accent
            else -> UniColors.TextSecondary
        }
        QuickButton(Modifier.weight(1f), powerEnabled, onClick = { onCommand(RemoteCommand.POWER) }) {
            PowerIcon(powerTint, Modifier.size(22.dp))
        }
    }
}

@Composable
private fun QuickButton(modifier: Modifier, enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        color = UniColors.Surface,
        modifier = modifier.height(58.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun AppShortcuts(state: RemoteUiState, onApp: (TvApp) -> Unit) {
    val connected = state.isConnected
    val caps = state.selectedDevice?.capabilities
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TvApp.entries.forEach { app ->
            val enabled = connected && caps?.supportsApp(app) == true
            Surface(
                onClick = { onApp(app) },
                enabled = enabled,
                shape = RoundedCornerShape(16.dp),
                color = UniColors.Surface,
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = app.displayName,
                        color = if (enabled) UniColors.TextPrimary else UniColors.TextMuted.copy(alpha = 0.55f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtraControls(
    state: RemoteUiState,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCommand: (RemoteCommand) -> Unit,
    onText: () -> Unit,
    onTimer: () -> Unit,
    onApps: () -> Unit,
    onWake: () -> Unit,
) {
    val connected = state.isConnected
    val caps = state.selectedDevice?.capabilities
    val timerActive = state.sleepTimerEndsAt != null
    val timerLeft = state.sleepTimerMinutesLeft
    val moreLabel = when {
        expanded -> "Meno"
        timerActive -> "Altro · spegne tra ${timerLeft ?: 1} min"
        else -> "Altro"
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Chip(moreLabel, true, Modifier.weight(1f), onClick = onToggle)
        }
        if (expanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Rew", connected && caps.allows(RemoteCommand.REWIND), Modifier.weight(1f)) { onCommand(RemoteCommand.REWIND) }
                Chip("Stop", connected && caps.allows(RemoteCommand.STOP), Modifier.weight(1f)) { onCommand(RemoteCommand.STOP) }
                Chip("FF", connected && caps.allows(RemoteCommand.FAST_FORWARD), Modifier.weight(1f)) { onCommand(RemoteCommand.FAST_FORWARD) }
                Chip("Testo", connected && caps?.textInput == true, Modifier.weight(1f), onClick = onText)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Menu", connected && caps.allows(RemoteCommand.MENU), Modifier.weight(1f)) { onCommand(RemoteCommand.MENU) }
                Chip("Source", connected && caps.allows(RemoteCommand.SOURCE), Modifier.weight(1f)) { onCommand(RemoteCommand.SOURCE) }
                Chip("Impostazioni", connected && caps.allows(RemoteCommand.SETTINGS), Modifier.weight(1f)) { onCommand(RemoteCommand.SETTINGS) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("App sul TV", connected && caps?.appManagement == true, Modifier.weight(1f), onClick = onApps)
                Chip("Spegni tra", true, Modifier.weight(1f), onClick = onTimer)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Accensione da app", state.selectedDevice != null, Modifier.weight(1f), onClick = onWake)
            }
        }
    }
}

@Composable
private fun Chip(label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = UniColors.Surface,
        modifier = modifier.height(36.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                text = label,
                color = if (enabled) UniColors.TextSecondary else UniColors.TextMuted.copy(alpha = 0.55f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
