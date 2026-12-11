@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package dev.haasele.veganmarket.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import kotlinx.coroutines.launch

/** QR-Code aus den Modulen des Servers (Zeilen aus '0'/'1'): weiße Fläche mit Ruhezone, damit er in jedem Thema scannbar bleibt. */
@Composable
fun QrCode(rows: List<String>, size: Dp = 200.dp) {
    val n = rows.size.coerceAtLeast(1); val quiet = 4
    Canvas(Modifier.size(size).background(Color.White, RoundedCornerShape(12.dp))) {
        val cell = this.size.width / (n + 2 * quiet)
        rows.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == '1') drawRect(Color.Black, Offset((x + quiet) * cell, (y + quiet) * cell), Size(cell + 0.5f, cell + 0.5f)) } }
    }
}

/** Zweiter Anmeldeschritt (anstelle des Passwortformulars). */
@Composable
fun MfaStep(model: AppModel) {
    val s = LocalStrings.current
    var code by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s.mfaTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(s.mfaIntro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            code, { code = it.take(24) }, label = { Text(s.mfaCodeLabel) }, singleLine = true, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Lucide.Smartphone, null) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        )
        model.authError?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Button(onClick = { model.submitMfa(code) }, enabled = code.isNotBlank(), shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) { Text(s.mfaVerify) }
        TextButton(onClick = model::cancelMfa) { Text(s.mfaBack) }
    }
}

/** "Passwort vergessen": E-Mail eingeben; die Antwort ist immer gleich (verrät nicht, ob es das Konto gibt). */
@Composable
fun ForgotPasswordDialog(model: AppModel, onHaveCode: () -> Unit, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<UiError?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Lucide.KeyRound, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(s.forgotTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sent) { Text(s.forgotSent); return@Column }
                Text(s.forgotIntro, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(email, { email = it }, label = { Text(s.email) }, singleLine = true, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
                    leadingIcon = { Icon(Lucide.Mail, null) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (sent) Button(onClick = onHaveCode, shapes = ButtonDefaults.shapes()) { Text(s.haveCode) }
            else Button(enabled = email.contains('@'), shapes = ButtonDefaults.shapes(), onClick = { scope.launch { error = model.forgotPassword(email); if (error == null) sent = true } }) { Text(s.forgotSend) }
        },
        dismissButton = { if (sent) TextButton(onClick = onDismiss) { Text(s.close) } else TextButton(onClick = onHaveCode) { Text(s.haveCode) } },
    )
}

/** Neues Passwort mit dem Code aus der E-Mail (oder vorbelegt aus dem Link). */
@Composable
fun ResetPasswordDialog(model: AppModel, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf(model.resetToken.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<UiError?>(null) }
    var done by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Lucide.KeyRound, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(s.resetTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (done) { Text(s.resetDone); return@Column }
                OutlinedTextField(code, { code = it }, label = { Text(s.resetCodeLabel) }, singleLine = true, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text(s.resetNewPassword) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth())
                error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (done) Button(onClick = { onDismiss(); model.showLogin = true }, shapes = ButtonDefaults.shapes()) { Text(s.signIn) }
            else Button(enabled = code.length > 10 && password.length >= 8, shapes = ButtonDefaults.shapes(), onClick = { scope.launch { error = model.resetPassword(code, password); if (error == null) done = true } }) { Text(s.resetDo) }
        },
        dismissButton = { if (!done) TextButton(onClick = onDismiss) { Text(s.cancel) } },
    )
}

/** Wiederherstellungsschlüssel (nur dieses eine Mal sichtbar). */
@Composable
fun RecoveryKeysDialog(codes: List<String>, onDone: () -> Unit) {
    val s = LocalStrings.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {}, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Lucide.KeyRound, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(s.recoveryTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(s.recoveryText, style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
                    codes.forEach { c ->
                        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.weight(1f)) {
                            Text(c, Modifier.padding(horizontal = 10.dp, vertical = 8.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(codes.joinToString("\n"))); copied = true }, shapes = ButtonDefaults.shapes()) {
                    Icon(Lucide.Copy, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(if (copied) s.recoveryCopied else s.recoveryCopy)
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(saved, { saved = it }); Text(s.recoveryDone, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = { Button(onClick = onDone, enabled = saved, shapes = ButtonDefaults.shapes()) { Text(s.close) } },
    )
}

/** 2FA einrichten: QR/Schlüssel anzeigen, Code bestätigen, dann Wiederherstellungsschlüssel. */
@Composable
fun TwoFactorSetupDialog(model: AppModel, onDone: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var setup by remember { mutableStateOf<dev.haasele.veganmarket.shared.TwoFactorSetup?>(null) }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<UiError?>(null) }
    var keys by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) { val (r, e) = model.twoFactorSetup(); setup = r; error = e }
    keys?.let { RecoveryKeysDialog(it, onDone); return }
    AlertDialog(
        onDismissRequest = onDone, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(Lucide.QrCode, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(s.twoFactorTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val st = setup
                if (st == null) { error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error) } ?: LoadingIndicator(); return@Column }
                Text(s.setupScan, style = MaterialTheme.typography.bodyMedium)
                QrCode(st.qr, 200.dp)
                Text(s.setupKey, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(st.secret.chunked(4).joinToString(" "), Modifier.padding(10.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(code, { code = it.filter { c -> c.isDigit() }.take(6) }, label = { Text(s.setupCode) }, singleLine = true, shape = MaterialTheme.shapes.large,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = setup != null && code.length == 6, shapes = ButtonDefaults.shapes(), onClick = { scope.launch { val (k, e) = model.twoFactorEnable(code); error = e; keys = k } }) { Text(s.setupActivate) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(s.cancel) } },
    )
}

/** Passwort + aktueller Code: zum Ausschalten bzw. für neue Wiederherstellungsschlüssel. */
@Composable
fun TwoFactorConfirmDialog(model: AppModel, disable: Boolean, onDone: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<UiError?>(null) }
    var keys by remember { mutableStateOf<List<String>?>(null) }
    keys?.let { RecoveryKeysDialog(it, onDone); return }
    AlertDialog(
        onDismissRequest = onDone, shape = MaterialTheme.shapes.extraLarge,
        icon = { Icon(if (disable) Lucide.ShieldOff else Lucide.KeyRound, null, tint = if (disable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
        title = { Text(if (disable) s.disableTitle else s.newKeysTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (disable) s.disableText else s.newKeysText, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(password, { password = it }, label = { Text(s.password) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(code, { code = it.take(24) }, label = { Text(s.mfaCodeLabel) }, singleLine = true, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth())
                error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = password.isNotEmpty() && code.isNotBlank(), shapes = ButtonDefaults.shapes(), onClick = {
                scope.launch {
                    if (disable) { error = model.twoFactorDisable(password, code); if (error == null) onDone() }
                    else { val (k, e) = model.twoFactorNewRecovery(password, code); error = e; keys = k }
                }
            }) { Text(if (disable) s.twoFactorDisable else s.twoFactorNewKeys) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(s.cancel) } },
    )
}

/** Abschnitt in den Einstellungen. */
@Composable
fun SecuritySection(model: AppModel) {
    val s = LocalStrings.current
    val st = model.twoFactor ?: return
    var dialog by remember { mutableStateOf<String?>(null) }
    when (dialog) {
        "setup" -> TwoFactorSetupDialog(model) { dialog = null }
        "disable" -> TwoFactorConfirmDialog(model, disable = true) { dialog = null }
        "keys" -> TwoFactorConfirmDialog(model, disable = false) { dialog = null }
    }
    Text(if (st.enabled) s.twoFactorOnText(st.recoveryCodesLeft) else s.twoFactorOffText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (st.required) Text(s.twoFactorRequiredAdmin, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!st.enabled) Button(onClick = { dialog = "setup" }, shapes = ButtonDefaults.shapes()) {
            Icon(Lucide.ShieldCheck, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.twoFactorEnable)
        } else {
            OutlinedButton(onClick = { dialog = "keys" }, shapes = ButtonDefaults.shapes()) {
                Icon(Lucide.KeyRound, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.twoFactorNewKeys)
            }
            if (!st.required) TextButton(onClick = { dialog = "disable" }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Lucide.ShieldOff, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.twoFactorDisable)
            }
        }
    }
}
