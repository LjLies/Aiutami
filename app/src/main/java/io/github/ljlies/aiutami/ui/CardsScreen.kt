// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.nfc.NfcAdapter
import android.os.Build
import android.os.CancellationSignal
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.medical.ArrivalService
import io.github.ljlies.aiutami.medical.CardStore
import io.github.ljlies.aiutami.medical.Code39
import io.github.ljlies.aiutami.medical.HealthCard
import io.github.ljlies.aiutami.medical.Scan
import io.github.ljlies.aiutami.medical.Scans
import io.github.ljlies.aiutami.medical.replaced
import io.github.ljlies.aiutami.medical.with
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** The family's health cards, after the phone's own unlocking. With [arrival], this phone can show its owner's at the emergency room. */
@Composable
fun CardsScreen(store: CardStore, scans: Scans, arrival: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    /** null while locked */
    var cards by scans::unlocked
    // Nothing to unlock
    if (cards == null && !store.any) cards = emptyList()
    var unreadable by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val scan by scans.state.collectAsStateWithLifecycle()
    val waiting by scans.cards.collectAsStateWithLifecycle()
    val read = waiting.firstOrNull()
    val count by scans.count.collectAsStateWithLifecycle()
    /** The first card has just been read */
    var first by rememberSaveable { mutableStateOf(false) }
    /** The owner's card has just been read, but on arrival the screen may stay off */
    var askLocked by rememberSaveable { mutableStateOf(false) }
    val on by scans.on.collectAsStateWithLifecycle()

    Secret()
    fun load() {
        scope.launch {
            val all = withContext(Dispatchers.IO) { store.load() }
            // Unlocked twice, for two cards: a late answer must not undo what has changed since
            if (cards != null) return@launch
            unreadable = all == null
            cards = all
        }
    }
    fun save(all: List<HealthCard>) {
        // Shown at once, as another change can come before it's saved
        val before = cards
        cards = all
        // Not cut short if the phone is turned
        scans.viewModelScope.launch {
            scans.saving.withLock { failed = !withContext(Dispatchers.IO) { store.save(all) } }
            if (failed && cards != null) cards = before
        }
    }
    val unlock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) load() }
    val title = stringResource(R.string.cards_unlock_title)
    val done = if (read == null) null else stringResource(R.string.cards_unlock_read)
    fun unlock() {
        @Suppress("DEPRECATION") // The replacement needs a library before Android 11; this shows the same screen
        val ask = context.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, done)
        when {
            // Without a screen lock there's nothing to ask for
            ask == null -> load()
            // It stays above this page, instead of taking its place
            Build.VERSION.SDK_INT >= 30 -> if (!asking) {
                asking = true
                BiometricPrompt.Builder(context).setTitle(title).apply { done?.let(::setSubtitle) }
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build().authenticate(CancellationSignal(), context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            asking = false
                            load()
                        }

                        override fun onAuthenticationError(code: Int, message: CharSequence) { asking = false }
                    })
            }
            else -> unlock.launch(ask)
        }
    }
    // Not while reading: touching the phone could move the card. If that fails, it's for another try first.
    LaunchedEffect(count, scan) { if (cards == null && !unreadable && scan == Scan.WAITING) unlock() }
    fun keep(card: HealthCard) {
        val all = cards ?: return
        read?.let(scans::done)
        if (all.isEmpty()) first = true
        val now = all.with(card)
        save(now)
        // The others' cards don't show on arrival
        if (arrival && now.any { it.mine && it.taxCode == card.taxCode } && !ArrivalService.opensWhenLocked(context)) askLocked = true
        // It may be there already, or out of sight
        Toast.makeText(context, resources.getString(R.string.card_kept, card.name + " " + card.surname), Toast.LENGTH_SHORT).show()
    }
    val known = read?.let { card -> cards.orEmpty().any { it.taxCode == card.taxCode } } == true
    LaunchedEffect(read, cards != null) { read?.let { if (!arrival || known) keep(it) } }
    // On leaving the page; MainActivity does it on leaving the app
    DisposableEffect(Unit) {
        onDispose { if (activity?.isChangingConfigurations != true) cards = null }
    }

    CardList(
        cards, unreadable, failed, arrival, if (NfcAdapter.getDefaultAdapter(context) == null) null else on != false, scan, onBack,
        CardActions(
            onUnlock = ::unlock,
            onForget = {
                unreadable = false
                save(emptyList())
            },
            onChange = { before, now -> cards?.let { save(it.replaced(before, now)) } },
            onRemove = { card -> cards?.let { save(it - card) } },
        ),
        first,
    )
    val whose = read?.takeIf { cards != null && arrival && !known }
    // One question at a time, if another card has been read meanwhile
    if (askLocked && whose == null && Build.VERSION.SDK_INT >= 34) LockedDialog { askLocked = false }
    whose?.let { card ->
        AlertDialog(
            onDismissRequest = { scans.done(card) },
            title = { Text(stringResource(R.string.card_whose, card.name + " " + card.surname)) },
            text = { Text(stringResource(R.string.card_whose_text)) },
            confirmButton = { Button(onClick = { keep(card.copy(mine = true)) }) { Text(stringResource(R.string.patient_yes)) } },
            dismissButton = { FilledTonalButton(onClick = { keep(card) }) { Text(stringResource(R.string.patient_no)) } },
        )
    }
}

/** Android has a page for this permission, instead of a question of its own. */
@RequiresApi(34)
@Composable
internal fun LockedDialog(onDone: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.locked_title)) },
        text = { Text(stringResource(R.string.locked_text)) },
        confirmButton = {
            Button(onClick = {
                onDone()
                context.open(ArrivalService.lockedSetting(context), R.string.settings_locked_none)
            }) { Text(stringResource(R.string.locked_allow)) }
        },
        dismissButton = { FilledTonalButton(onClick = onDone) { Text(stringResource(R.string.locked_no)) } },
    )
}

class CardActions(
    val onUnlock: () -> Unit = {},
    /** Remove cards that can no longer be read */
    val onForget: () -> Unit = {},
    val onChange: (HealthCard, HealthCard) -> Unit = { _, _ -> },
    val onRemove: (HealthCard) -> Unit = {},
)

/** Not in screenshots, nor in the list of recent apps */
@Composable
private fun Secret() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** [cards] is null while they're locked, or if they're [unreadable]; [nfc] if there's none, and false if it's off. */
@Composable
internal fun CardList(
    cards: List<HealthCard>?, unreadable: Boolean, failed: Boolean, arrival: Boolean, nfc: Boolean?, scan: Scan, onBack: () -> Unit, actions: CardActions = CardActions(),
    first: Boolean = false,
) {
    /** The place in [cards] of the one whose doctor is being typed, and what has been typed: the name and two phones. They outlast turning the phone, and locking. */
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var doctor by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var removing by remember { mutableStateOf<HealthCard?>(null) }
    Scaffold(topBar = { BackTopBar(stringResource(R.string.cards), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val none = cards?.isEmpty() == true
            if (none) ScanPrompt(nfc, scan, big = true)
            if (failed) SoftCard(container = MaterialTheme.colorScheme.errorContainer) { Text(stringResource(R.string.cards_not_saved)) }
            when {
                unreadable -> SoftCard(container = MaterialTheme.colorScheme.errorContainer) {
                    Text(stringResource(R.string.cards_unreadable))
                    FilledTonalButton(onClick = actions.onForget) { Text(stringResource(R.string.cards_forget)) }
                }
                cards == null -> Button(onClick = actions.onUnlock, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cards_unlock))
                }
                else -> {
                    if (cards.isEmpty()) Text(stringResource(R.string.cards_intro))
                    else if (first) SoftCard(container = MaterialTheme.colorScheme.primaryContainer) {
                        Text(stringResource(R.string.cards_where))
                        if (cards.none { it.hasDoctor }) Text(stringResource(R.string.cards_doctor))
                    }
                    for ((i, card) in cards.withIndex()) CardView(card) {
                        if (arrival) Row(
                            Modifier.fillMaxWidth().toggleable(card.mine, role = Role.Switch) { actions.onChange(card, card.copy(mine = it)) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.card_mine), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(12.dp))
                            Switch(card.mine, onCheckedChange = null)
                        }
                        if (arrival && card.mine) LockedHint(MaterialTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                doctor = listOf(card.doctor, card.doctorPhone, card.doctorPhone2)
                                editing = i
                            }) { Text(stringResource(if (card.hasDoctor) R.string.card_doctor_edit else R.string.card_doctor_add)) }
                            TextButton(onClick = { removing = card }) { Text(stringResource(R.string.arrived_remove)) }
                        }
                    }
                }
            }
            if (!none) ScanPrompt(nfc, scan, big = false)
            Text(stringResource(R.string.cards_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    editing?.let { cards?.getOrNull(it) }?.let { card ->
        DoctorDialog(doctor, { doctor = it }, onDismiss = { editing = null }) {
            editing = null
            val (name, phone, phone2) = doctor.map { it.trim() }
            actions.onChange(card, card.copy(doctor = name, doctorPhone = phone, doctorPhone2 = phone2))
        }
    }
    removing?.let { card ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.card_remove_title, card.name + " " + card.surname)) },
            text = { Text(stringResource(R.string.card_remove_text)) },
            confirmButton = {
                Button(onClick = {
                    removing = null
                    actions.onRemove(card)
                }) { Text(stringResource(R.string.arrived_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** What's on [card], large enough to be copied by somebody else. [dial] where the phone is unlocked. */
@Composable
internal fun CardView(card: HealthCard, dial: Boolean = true, more: @Composable () -> Unit = {}) = SoftCard {
    val context = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val who: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(card.surname + " " + card.name, style = MaterialTheme.typography.titleLarge)
                Labelled(stringResource(R.string.card_tax_code)) {
                    Text(card.taxCode, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
        // Side by side on a phone held horizontally, which is too low for one above the other
        val code = (maxWidth / 2).coerceIn(288.dp, 420.dp)
        if (maxWidth >= 540.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            who(Modifier.weight(1f))
            Barcode(card.taxCode, Modifier.width(code))
        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            who(Modifier)
            Barcode(card.taxCode, Modifier.widthIn(max = 420.dp).fillMaxWidth())
        }
    }
    card.born?.let { Labelled(stringResource(R.string.card_born)) { Text(it.format(DATE) + if (card.sex.isEmpty()) "" else " · " + card.sex) } }
    if (card.number.isNotEmpty()) Labelled(stringResource(R.string.card_number)) { Text(card.number, fontFamily = FontFamily.Monospace) }
    card.expires?.let {
        val expired = it < LocalDate.now()
        Labelled(stringResource(if (expired) R.string.card_expired else R.string.card_expires)) {
            Text(it.format(DATE), color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
    }
    if (card.hasDoctor) Labelled(stringResource(R.string.card_doctor)) {
        if (card.doctor.isNotEmpty()) Text(card.doctor)
        if (!dial) for (phone in card.doctorPhones) Text(phone, style = MaterialTheme.typography.titleMedium)
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (phone in card.doctorPhones) FilledTonalButton(onClick = { context.dial(phone) }) {
                Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(phone)
            }
        }
    }
    more()
}

/** The one on the back of the card, that pharmacies scan. Black on white in the dark theme too, for the scanners. */
@Composable
private fun Barcode(taxCode: String, modifier: Modifier) {
    val description = stringResource(R.string.card_barcode)
    Canvas(
        modifier.height(80.dp).clip(MaterialTheme.shapes.small).background(Color.White)
            .semantics { contentDescription = description },
    ) {
        val margin = 8.dp.toPx()
        for (bar in Code39.bars(taxCode, size.width.toInt())) {
            drawRect(Color.Black, Offset(bar.first.toFloat(), margin), Size(bar.count().toFloat(), size.height - 2 * margin))
        }
    }
}

@Composable
private fun Labelled(label: String, content: @Composable () -> Unit) = Column {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    content()
}

@Composable
private fun DoctorDialog(typed: List<String>, onType: (List<String>) -> Unit, onDismiss: () -> Unit, onDone: () -> Unit) {
    val (name, phone, phone2) = typed
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.card_doctor)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { onType(listOf(it, phone, phone2)) }, singleLine = true, label = { Text(stringResource(R.string.card_doctor_name)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                OutlinedTextField(
                    phone, { onType(listOf(name, it, phone2)) }, singleLine = true, label = { Text(stringResource(R.string.card_doctor_phone)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                OutlinedTextField(
                    phone2, { onType(listOf(name, phone, it)) }, singleLine = true, label = { Text(stringResource(R.string.card_doctor_phone2)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
            }
        },
        confirmButton = { Button(onClick = onDone) { Text(stringResource(R.string.card_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Cards are read as long as the page is open, so there's nothing to tap. [big], with a circle that breathes, if
 * none has been read yet. With [onDismiss], it can be closed.
 */
@Composable
internal fun ScanPrompt(nfc: Boolean?, scan: Scan, big: Boolean, title: Int = R.string.card_scan, hint: Int = R.string.card_hold, onDismiss: (() -> Unit)? = null) = SoftCard {
    val context = LocalContext.current
    val text = stringResource(when {
        nfc == null -> R.string.card_no_nfc
        !nfc -> R.string.card_nfc_off
        scan == Scan.READING -> R.string.card_reading
        scan == Scan.LOST -> R.string.card_lost
        scan == Scan.OTHER_CARD -> R.string.card_other
        else -> hint
    })
    val spoken = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val close: @Composable (Modifier) -> Unit = { modifier ->
        onDismiss?.let { IconButton(onClick = it, modifier = modifier) { Icon(Icons.Filled.Close, stringResource(R.string.dismiss)) } }
    }
    if (big && nfc == true) Box {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val breath by rememberInfiniteTransition(label = "breath").animateFloat(1f, 1.08f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "size")
            Box(
                // Only drawn again, not laid out
                Modifier.size(140.dp).graphicsLayer {
                    scaleX = breath
                    scaleY = breath
                }.background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Contactless, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(text, spoken, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        // In the corner, where the card's own margin would keep it too far in
        close(Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-12).dp))
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Contactless, null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            close(Modifier.offset(x = 12.dp))
        }
        Text(text, spoken, style = MaterialTheme.typography.bodyMedium)
    }
    if (nfc == false) FilledTonalButton(onClick = { context.open(Intent(Settings.ACTION_NFC_SETTINGS), R.string.settings_locked_none) }) { Text(stringResource(R.string.card_nfc_settings)) }
    else if (nfc == true && scan == Scan.READING) LinearProgressIndicator(Modifier.fillMaxWidth())
}
