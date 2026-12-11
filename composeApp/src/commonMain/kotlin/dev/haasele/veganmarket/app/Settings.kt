@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package dev.haasele.veganmarket.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import dev.haasele.veganmarket.shared.LanguagePref
import dev.haasele.veganmarket.shared.Retailer
import dev.haasele.veganmarket.shared.ViewMode

/** Vollbild-Einstellungen (Zahnrad in der Kopfzeile): Konto, Ernährungsweise, Händler, Sprache, Tour. */
@Composable
fun SettingsScreen(model: AppModel) {
    val s = LocalStrings.current
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopAppBar(
                title = { Text(s.settingsTitle, fontWeight = FontWeight.ExtraBold) },
                navigationIcon = { IconButton(onClick = { model.showSettings = false }) { Icon(Lucide.ArrowLeft, s.close) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp).widthIn(max = 720.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Section(s.settingsAccount, Lucide.User) {
                    if (model.loggedIn) {
                        Text(s.settingsSignedInAs(model.email ?: ""), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(s.settingsSyncedText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        var dialog by remember { mutableStateOf<AccountDialog?>(null) }
                        OutlinedButton(onClick = model::logout, shapes = ButtonDefaults.shapes()) {
                            Icon(Lucide.LogOut, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.signOut)
                        }
                        OutlinedButton(onClick = { dialog = AccountDialog.PASSWORD }, shapes = ButtonDefaults.shapes()) {
                            Icon(Lucide.KeyRound, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.changePassword)
                        }
                        OutlinedButton(onClick = model::logoutEverywhere, shapes = ButtonDefaults.shapes()) {
                            Icon(Lucide.MonitorOff, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.logoutEverywhere)
                        }
                        Text(s.logoutEverywhereHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        TextButton(onClick = { dialog = AccountDialog.DELETE }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Icon(Lucide.Trash2, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.deleteAccount)
                        }
                        when (dialog) {
                            AccountDialog.PASSWORD -> PasswordDialog(model) { dialog = null }
                            AccountDialog.DELETE -> DeleteAccountDialog(model) { dialog = null }
                            null -> {}
                        }
                    } else {
                        Text(s.settingsGuestText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { model.showLogin = true }, shapes = ButtonDefaults.shapes()) {
                            Icon(Lucide.LogIn, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.signInOrRegister)
                        }
                    }
                }
                Section(s.settingsDiet, Lucide.Salad) {
                    ViewMode.entries.forEach { m ->
                        ChoiceCard(
                            when (m) { ViewMode.ALL -> Lucide.Utensils; ViewMode.VEGETARIAN -> Lucide.Sprout; ViewMode.VEGAN -> Lucide.Leaf; ViewMode.VEGAN_ONLY -> Lucide.ShieldCheck },
                            s.modeLabel(m),
                            when (m) { ViewMode.ALL -> s.dietAllText; ViewMode.VEGETARIAN -> s.dietVegetarianText; ViewMode.VEGAN -> s.dietVeganText; ViewMode.VEGAN_ONLY -> s.strictText },
                            model.mode == m,
                        ) { model.changeMode(m) }
                    }
                    if (model.mode == ViewMode.VEGETARIAN || model.mode == ViewMode.VEGAN) {
                        Surface(onClick = { model.changeShowUnclear(!model.showUnclear) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(s.showUnclear, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Switch(checked = model.showUnclear, onCheckedChange = model::changeShowUnclear)
                            }
                        }
                    }
                }
                Section(s.settingsRetailers, Lucide.Store) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Retailer.entries.forEach { r ->
                            FilterChip(selected = r in model.retailers, onClick = { model.toggleRetailer(r) }, label = { Text(r.label) }, shape = CircleShape)
                        }
                    }
                }
                Section(s.settingsLanguage, Lucide.Languages) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(LanguagePref.SYSTEM to s.langSystem, LanguagePref.EN to s.langEnglish, LanguagePref.DE to s.langGerman).forEach { (p, label) ->
                            FilterChip(selected = model.languagePref == p, onClick = { model.changeLanguage(p) }, label = { Text(label) }, shape = CircleShape)
                        }
                    }
                }
                OutlinedButton(onClick = model::replayTour, shapes = ButtonDefaults.shapes()) {
                    Icon(Lucide.RotateCcw, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.replayTour)
                }
                Section(s.settingsAbout, Lucide.Info) {
                    Text(s.aboutText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private enum class AccountDialog { PASSWORD, DELETE }

@Composable
private fun PasswordDialog(model: AppModel, onDone: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<UiError?>(null) }
    var done by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDone, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Lucide.KeyRound, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(s.changePassword) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (done) { Text(s.passwordChanged); return@Column }
                OutlinedTextField(current, { current = it }, label = { Text(s.currentPassword) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(new, { new = it }, label = { Text(s.newPassword) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth())
                error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (done) Button(onClick = onDone, shapes = ButtonDefaults.shapes()) { Text(s.close) }
            else Button(onClick = { scope.launch { error = model.changePassword(current, new); if (error == null) done = true } }, shapes = ButtonDefaults.shapes(), enabled = current.isNotEmpty() && new.isNotEmpty()) { Text(s.save) }
        },
        dismissButton = { if (!done) TextButton(onClick = onDone) { Text(s.cancel) } },
    )
}

@Composable
private fun DeleteAccountDialog(model: AppModel, onDone: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<UiError?>(null) }
    AlertDialog(
        onDismissRequest = onDone, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Lucide.TriangleAlert, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(s.deleteAccount) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.deleteAccountWarning, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(password, { password = it }, label = { Text(s.password) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth())
                error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                onClick = { scope.launch { error = model.deleteAccount(password); if (error == null) onDone() } },
                enabled = password.isNotEmpty(), shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            ) { Text(s.deleteAccountConfirm) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(s.cancel) } },
    )
}

@Composable
private fun Section(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}
