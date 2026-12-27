package uniremote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uniremote.core.controller.PinRequest
import uniremote.core.controller.RemoteUiState
import uniremote.core.model.TvAppInfo
import uniremote.core.model.TvBrand
import uniremote.core.model.TvDevice

@Composable
private fun UniDialog(
    onDismiss: () -> Unit,
    title: String,
    confirmLabel: String,
    confirmEnabled: Boolean = true,
    onConfirm: () -> Unit,
    dismissLabel: String = "Annulla",
    onDismissClick: () -> Unit = onDismiss,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = UniColors.Surface,
        titleContentColor = UniColors.TextPrimary,
        textContentColor = UniColors.TextSecondary,
        shape = RoundedCornerShape(22.dp),
        title = { Text(title, color = UniColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = { content() },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = confirmEnabled) {
                Text(confirmLabel, color = if (confirmEnabled) UniColors.Accent else UniColors.TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissClick) {
                Text(dismissLabel, color = UniColors.TextSecondary, fontSize = 13.sp)
            }
        },
    )
}

@Composable
private fun UniTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    autoCorrectEnabled: Boolean? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(label, fontSize = 12.sp) },
        placeholder = placeholder?.let { { Text(it, color = UniColors.TextMuted, fontSize = 13.sp) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            autoCorrectEnabled = autoCorrectEnabled,
            capitalization = capitalization,
        ),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = UniColors.TextPrimary,
            unfocusedTextColor = UniColors.TextPrimary,
            focusedBorderColor = UniColors.Accent,
            unfocusedBorderColor = UniColors.Outline,
            focusedLabelColor = UniColors.Accent,
            unfocusedLabelColor = UniColors.TextSecondary,
            cursorColor = UniColors.Accent,
            focusedContainerColor = UniColors.Surface,
            unfocusedContainerColor = UniColors.Surface,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

// ------------------------------------------------------------------ selettore TV

@Composable
fun DevicePickerDialog(
    state: RemoteUiState,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onForget: (String) -> Unit,
    onScan: () -> Unit,
    onManual: () -> Unit,
) {
    UniDialog(
        onDismiss = onDismiss,
        title = "Scegli la TV",
        confirmLabel = if (state.isScanning) "Scansione…" else "Scansiona",
        confirmEnabled = !state.isScanning,
        onConfirm = onScan,
        dismissLabel = "Inserisci IP",
        onDismissClick = onManual,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.devices.isEmpty()) {
                    Text(
                        "Nessuna TV trovata. Avvia la scansione o inserisci l'indirizzo IP della TV.",
                        color = UniColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
                state.devices.forEach { device -> DeviceRow(device, selected = device.id == state.selectedDeviceId, onSelect = { onSelect(device.id) }, onForget = { onForget(device.id) }) }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun DeviceRow(device: TvDevice, selected: Boolean, onSelect: () -> Unit, onForget: () -> Unit) {
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) UniColors.SurfacePressed else UniColors.SurfaceHigh,
        border = if (selected) BorderStroke(1.dp, UniColors.Accent.copy(alpha = 0.6f)) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(8.dp).clip(CircleShape).background(
                    when {
                        device.paired -> UniColors.Accent
                        device.foundInLastScan -> UniColors.TextSecondary
                        else -> UniColors.TextMuted
                    }
                )
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(device.name, color = UniColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = buildString {
                    append(device.brand.displayName)
                    append(" · ")
                    append(device.ip)
                    if (device.paired) append(" · associata")
                }
                Text(detail, color = UniColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (device.saved) {
                TextButton(onClick = onForget) {
                    Text("Dimentica", color = UniColors.TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ inserimento manuale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManualDeviceDialog(onDismiss: () -> Unit, onAdd: (ip: String, mac: String?, brand: TvBrand?) -> Unit) {
    var ip by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf<TvBrand?>(null) }

    UniDialog(
        onDismiss = onDismiss,
        title = "Inserisci TV manualmente",
        confirmLabel = "Aggiungi",
        confirmEnabled = ip.isNotBlank(),
        onConfirm = { onAdd(ip.trim(), mac.trim().takeIf { it.isNotEmpty() }, brand) },
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            UniTextField(ip, { ip = it }, label = "Indirizzo IP della TV", placeholder = "192.168.1.50", keyboardType = KeyboardType.Uri)
            UniTextField(mac, { mac = it }, label = "MAC address (opzionale, per Wake-on-LAN)", placeholder = "AA:BB:CC:DD:EE:FF", keyboardType = KeyboardType.Ascii)
            Text("Tipo di TV: Automatico prova le porte note dei protocolli.", color = UniColors.TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BrandChip("Automatico", brand == null) { brand = null }
                BrandChip("Samsung", brand == TvBrand.SAMSUNG) { brand = TvBrand.SAMSUNG }
                BrandChip("LG", brand == TvBrand.LG) { brand = TvBrand.LG }
                BrandChip("Android TV", brand == TvBrand.ANDROID_TV) { brand = TvBrand.ANDROID_TV }
                BrandChip("Hisense", brand == TvBrand.HISENSE_VIDAA) { brand = TvBrand.HISENSE_VIDAA }
                BrandChip("Roku", brand == TvBrand.ROKU) { brand = TvBrand.ROKU }
            }
        }
    }
}

@Composable
private fun BrandChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) UniColors.SurfacePressed else UniColors.Surface,
        border = if (selected) BorderStroke(1.dp, UniColors.Accent.copy(alpha = 0.7f)) else BorderStroke(1.dp, UniColors.Outline),
    ) {
        Text(
            text = label,
            color = if (selected) UniColors.TextPrimary else UniColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}

// ------------------------------------------------------------------ invio testo

@Composable
fun TextInputDialog(deviceName: String, onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    UniDialog(
        onDismiss = onDismiss,
        title = "Scrivi sulla TV",
        confirmLabel = "Invia",
        confirmEnabled = text.isNotBlank(),
        onConfirm = { onSend(text) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Prima tocca il campo da riempire sulla TV (es. email o password, con la tastiera a schermo visibile). Poi scrivi qui: il testo viene digitato in quel campo di $deviceName.",
                color = UniColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            UniTextField(
                value = text,
                onValueChange = { text = it },
                label = "Testo",
                placeholder = "nome@email.it",
                keyboardType = KeyboardType.Text,
                autoCorrectEnabled = false,
                capitalization = KeyboardCapitalization.None,
            )
        }
    }
}

// ------------------------------------------------------------------ spegnimento programmato

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepTimerDialog(
    active: Boolean,
    activeMinutes: Int?,
    onDismiss: () -> Unit,
    onSet: (Int) -> Unit,
    onCancelTimer: () -> Unit,
) {
    UniDialog(
        onDismiss = onDismiss,
        title = "Spegnimento programmato",
        confirmLabel = "Chiudi",
        onConfirm = onDismiss,
        dismissLabel = if (active) "Annulla timer" else "Annulla",
        onDismissClick = { if (active) onCancelTimer() else onDismiss() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (active && activeMinutes != null) {
                    "La TV si spegnerà tra $activeMinutes min. Scegli un nuovo orario o annulla il timer."
                } else {
                    "Scegli tra quanto spegnere la TV. Allo scadere viene inviato il comando Power."
                },
                color = UniColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(15, 30, 45, 60, 90, 120).forEach { minutes ->
                    BrandChip("$minutes min", selected = false) { onSet(minutes) }
                }
            }
            Text(
                "Tieni l'app aperta in background: se la chiudi, il timer si annulla.",
                color = UniColors.TextMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
        }
    }
}

// ------------------------------------------------------------------ app sul TV

@Composable
fun TvAppsDialog(
    state: RemoteUiState,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onOpen: (TvAppInfo) -> Unit,
    onUninstall: (TvAppInfo) -> Unit,
    onInstallWeb: (name: String, url: String) -> Unit,
) {
    var confirmApp by remember { mutableStateOf<TvAppInfo?>(null) }
    var webName by remember { mutableStateOf("") }
    var webUrl by remember { mutableStateOf("") }
    val busy = state.tvAppsBusy
    val canAddWeb = !busy && webName.isNotBlank() && webUrl.isNotBlank()

    UniDialog(
        onDismiss = onDismiss,
        title = "App sul TV",
        confirmLabel = "Chiudi",
        confirmEnabled = !state.tvAppsLoading,
        onConfirm = onDismiss,
        dismissLabel = "Aggiorna",
        onDismissClick = onRefresh,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.tvAppsLoading || busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = UniColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.tvAppsLoading) "Leggo l'elenco app dalla TV…" else "Comunicazione con la TV…",
                        color = UniColors.TextSecondary,
                        fontSize = 11.sp,
                    )
                }
            }
            val errorText = state.tvAppsError
            if (errorText != null) {
                Text(errorText, color = UniColors.Error, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (state.tvApps.isEmpty() && !state.tvAppsLoading && errorText == null) {
                Text("Nessuna app nell'elenco della TV.", color = UniColors.TextSecondary, fontSize = 12.sp)
            }
            state.tvApps.forEach { app ->
                TvAppRow(app, enabled = !busy, onOpen = { onOpen(app) }, onUninstall = { confirmApp = app })
            }
            Spacer(Modifier.height(2.dp))
            Text("Aggiungi app web", color = UniColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Crea sulla home della TV una scorciatoia a un sito: apre la pagina nel browser della TV. Non è un'app dello store. Per installare app vere (Netflix, DAZN…) usa l'App Store sulla TV: VIDAA non permette di installarle da altri dispositivi.",
                color = UniColors.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
            UniTextField(webName, { webName = it }, label = "Nome", placeholder = "Es. Il mio sito")
            UniTextField(webUrl, { webUrl = it }, label = "Indirizzo web", placeholder = "https://esempio.it", keyboardType = KeyboardType.Uri)
            Surface(
                onClick = { onInstallWeb(webName, webUrl) },
                enabled = canAddWeb,
                shape = RoundedCornerShape(12.dp),
                color = if (canAddWeb) UniColors.SurfaceHigh else UniColors.SurfacePressed,
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        "Aggiungi alla home",
                        color = if (canAddWeb) UniColors.TextPrimary else UniColors.TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    val pending = confirmApp
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { confirmApp = null },
            containerColor = UniColors.Surface,
            titleContentColor = UniColors.TextPrimary,
            textContentColor = UniColors.TextSecondary,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Disinstalla app", color = UniColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("Rimuovere «${pending.name}» dalla TV?", color = UniColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp) },
            confirmButton = {
                TextButton(onClick = { confirmApp = null; onUninstall(pending) }) {
                    Text("Disinstalla", color = UniColors.Error, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmApp = null }) {
                    Text("Annulla", color = UniColors.TextSecondary, fontSize = 13.sp)
                }
            },
        )
    }
}

@Composable
private fun TvAppRow(app: TvAppInfo, enabled: Boolean, onOpen: () -> Unit, onUninstall: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = UniColors.SurfaceHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(UniColors.SurfacePressed),
                contentAlignment = Alignment.Center,
            ) {
                Text(app.name.take(1).uppercase(), color = UniColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(app.name, color = UniColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (app.isWebApp) "App web" else "App TV", color = UniColors.TextSecondary, fontSize = 10.sp, maxLines = 1)
            }
            TextButton(onClick = onOpen, enabled = enabled) {
                Text("Apri", color = if (enabled) UniColors.Accent else UniColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            if (app.removable) {
                TextButton(onClick = onUninstall, enabled = enabled) {
                    Text("Disinstalla", color = if (enabled) UniColors.Error else UniColors.TextMuted, fontSize = 11.sp)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ accensione da app

@Composable
fun WakeOnLanDialog(
    device: TvDevice?,
    notice: String?,
    error: String?,
    onDismiss: () -> Unit,
    onSaveMac: (String) -> Unit,
    onWake: () -> Unit,
) {
    var mac by remember(device?.id, device?.mac) { mutableStateOf(device?.mac.orEmpty()) }
    val macValid = mac.isBlank() || uniremote.core.util.MacAddress.isValid(mac)
    UniDialog(
        onDismiss = onDismiss,
        title = "Accensione da app",
        confirmLabel = "Salva MAC",
        confirmEnabled = mac.isNotBlank() && macValid,
        onConfirm = { onSaveMac(mac.trim()) },
        dismissLabel = "Chiudi",
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Per accendere la TV dall'app la TV deve accettare il segnale di accensione (Wake-on-LAN) e restare in standby collegata alla corrente.",
                color = UniColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            Text("Cosa attivare sulla TV", color = UniColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            val steps = listOf(
                "1. Apri Impostazioni → Connessione → Rete (sui modelli più vecchi: Impostazioni → Rete).",
                "2. Attiva «Wake on Wireless Network» se la TV usa il Wi-Fi, oppure «Wake on LAN» se usa il cavo di rete.",
                "3. Se c'è, in Impostazioni → Sistema attiva l'avvio rapido (Quick Start / Fast Power On).",
                "4. Spegni la TV col telecomando e non staccarla dalla corrente: dopo un'interruzione di corrente serve accenderla una volta col telecomando.",
            )
            steps.forEach { step ->
                Text(step, color = UniColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (device?.brand == TvBrand.HISENSE_VIDAA) {
                Text(
                    "Su Hisense VIDAA i nomi possono essere in italiano: «Riattivazione rete wireless» e «Riattivazione LAN». Su alcuni modelli queste voci non ci sono e la TV non si può accendere da app.",
                    color = UniColors.TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
            }
            Spacer(Modifier.height(2.dp))
            UniTextField(
                value = mac,
                onValueChange = { mac = it },
                label = "MAC address della TV",
                placeholder = "AA:BB:CC:DD:EE:FF",
                keyboardType = KeyboardType.Ascii,
            )
            if (!macValid) {
                Text("MAC address non valido. Esempio: AA:BB:CC:DD:EE:FF", color = UniColors.Error, fontSize = 11.sp)
            }
            Text(
                "Di solito il MAC è già salvato. Se manca, lo trovi sulla TV in Impostazioni → Rete (o Stato rete).",
                color = UniColors.TextMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
            val canWake = mac.isNotBlank() && macValid
            Surface(
                onClick = onWake,
                enabled = canWake,
                shape = RoundedCornerShape(12.dp),
                color = if (canWake) UniColors.SurfaceHigh else UniColors.SurfacePressed,
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        "Prova accensione",
                        color = if (canWake) UniColors.TextPrimary else UniColors.TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            val feedback = error ?: notice
            if (feedback != null) {
                Text(feedback, color = if (error != null) UniColors.Error else UniColors.Accent, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
    }
}

// ------------------------------------------------------------------ PIN di pairing

@Composable
fun PinDialog(request: PinRequest, busy: Boolean, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var value by remember(request.deviceId, request.title) { mutableStateOf("") }
    val hint = if (request.hexOnly) "Es. A1B2C3" else "Es. 1234"
    UniDialog(
        onDismiss = onCancel,
        title = request.title,
        confirmLabel = if (busy) "Verifica…" else "Conferma",
        confirmEnabled = !busy && value.length == request.length,
        onConfirm = { onSubmit(value) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${request.deviceName}: ${request.message}", color = UniColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
            UniTextField(
                value = value,
                onValueChange = { raw ->
                    val filtered = raw.uppercase().filter { if (request.hexOnly) it in "0123456789ABCDEF" else it.isDigit() }.take(request.length)
                    value = filtered
                },
                label = if (request.hexOnly) "Codice TV" else "PIN TV",
                placeholder = hint,
                keyboardType = if (request.hexOnly) KeyboardType.Ascii else KeyboardType.Number,
            )
            val errorText = request.error
            if (errorText != null) {
                Text(errorText, color = UniColors.Error, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = UniColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Comunicazione con la TV…", color = UniColors.TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

