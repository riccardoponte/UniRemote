package uniremote.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import uniremote.core.controller.RemoteController
import uniremote.core.model.RemoteCommand
import uniremote.core.store.DeviceRepository
import uniremote.ui.UniRemoteApp
import java.io.File

fun main() = application {
    val controller = remember { RemoteController(DeviceRepository(appDataDir())).also { it.start() } }
    val state by controller.state.collectAsState()
    var textDialogOpen by remember { mutableStateOf(false) }
    val windowState = rememberWindowState(size = DpSize(360.dp, 720.dp), position = WindowPosition(Alignment.Center))

    DisposableEffect(Unit) {
        onDispose { controller.shutdown() }
    }

    Window(
        onCloseRequest = {
            controller.shutdown()
            exitApplication()
        },
        state = windowState,
        title = "UniRemote",
        resizable = true,
        onKeyEvent = { event ->
            val modalOpen = state.pinRequest != null || textDialogOpen
            handleShortcut(
                event = event,
                modalOpen = modalOpen,
                pinOpen = state.pinRequest != null,
                onCommand = controller::send,
                onCancelPin = controller::cancelPin,
            )
        },
    ) {
        UniRemoteApp(
            controller = controller,
            modifier = Modifier,
            onTextDialogChange = { textDialogOpen = it },
        )
    }
}

/**
 * Scorciatoie da tastiera: frecce = D-pad, Invio = OK, Esc/Backspace = Back,
 * + / - = volume, M = mute, Spazio = play/pausa. H = Home, P = Power.
 */
private fun handleShortcut(
    event: KeyEvent,
    modalOpen: Boolean,
    pinOpen: Boolean,
    onCommand: (RemoteCommand) -> Unit,
    onCancelPin: () -> Unit,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    if (modalOpen) {
        if (pinOpen && event.key == Key.Escape) {
            onCancelPin()
            return true
        }
        return false
    }
    val character = event.utf16CodePoint.toChar()
    val command: RemoteCommand? = when {
        event.key == Key.DirectionUp -> RemoteCommand.UP
        event.key == Key.DirectionDown -> RemoteCommand.DOWN
        event.key == Key.DirectionLeft -> RemoteCommand.LEFT
        event.key == Key.DirectionRight -> RemoteCommand.RIGHT
        event.key == Key.Enter || event.key == Key.NumPadEnter -> RemoteCommand.OK
        event.key == Key.Escape || event.key == Key.Backspace -> RemoteCommand.BACK
        character == '+' || character == '=' -> RemoteCommand.VOLUME_UP
        character == '-' || character == '_' -> RemoteCommand.VOLUME_DOWN
        character == 'm' || character == 'M' -> RemoteCommand.MUTE
        character == ' ' -> RemoteCommand.PLAY_PAUSE
        character == 'h' || character == 'H' -> RemoteCommand.HOME
        character == 'p' || character == 'P' -> RemoteCommand.POWER
        else -> null
    }
    if (command == null) return false
    onCommand(command)
    return true
}

/** Cartella dati per sistema operativo: %APPDATA%\\UniRemote, ~/Library/Application Support/UniRemote, ~/.local/share/uniremote. */
fun appDataDir(): File {
    val os = System.getProperty("os.name").lowercase()
    val home = System.getProperty("user.home")
    return when {
        os.contains("win") -> File(System.getenv("APPDATA") ?: File(home, "AppData/Roaming").path, "UniRemote")
        os.contains("mac") -> File(home, "Library/Application Support/UniRemote")
        else -> File(System.getenv("XDG_DATA_HOME") ?: File(home, ".local/share").path, "uniremote")
    }
}
