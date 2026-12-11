@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.haasele.veganmarket.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import dev.haasele.veganmarket.shared.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Problem zu einem Produkt melden: Vorlage wählen, je nach Vorlage Vorschlag (richtige Einstufung / richtiger Preis) und Freitext.
 * Die Prüfung läuft mit denselben Regeln wie auf dem Server ([ReportRules]); ab mehreren Meldungen verschiedener Personen landet
 * das Produkt in der Admin-Warteschlange.
 */
@Composable
fun ReportDialog(model: AppModel, productId: Long, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var type by remember { mutableStateOf<ReportType?>(null) }
    var diet by remember { mutableStateOf<Diet?>(null) }
    var price by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<UiError?>(null) }
    var sending by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<Boolean?>(null) } // null = noch nicht gesendet; Wert = bestehende Meldung aktualisiert

    val request: ReportRequest? = type?.let { t ->
        val cents = price.trim().replace(',', '.').toDoubleOrNull()?.let { (it * 100).roundToInt() }
        ReportRequest(t, diet.takeIf { t == ReportType.WRONG_CATEGORY }, cents.takeIf { t == ReportType.WRONG_PRICE }, text.trim().ifEmpty { null })
    }
    val problem = request?.let { ReportRules.validate(it) }
    // Ungültige Preis-Eingabe ("abc") nicht stillschweigend als "kein Preis" durchgehen lassen
    val priceTypo = type == ReportType.WRONG_PRICE && price.isNotBlank() && price.trim().replace(',', '.').toDoubleOrNull() == null

    AdaptiveSheet(onDismiss, maxWidth = 640.dp) { wide ->
        Column(Modifier.padding(horizontal = 28.dp).padding(top = if (wide) 28.dp else 0.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.padding(end = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Lucide.Flag, null, tint = MaterialTheme.colorScheme.secondary)
                Text(if (done != null) s.reportThanks else s.reportTitle, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (done != null) {
                    Text(if (done == true) s.reportUpdated else s.reportThanksNote, style = MaterialTheme.typography.bodyLarge)
                    return@Column
                }
                Text(s.reportIntro, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ReportType.entries.forEach { rt ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = type == rt, role = Role.RadioButton, onClick = { type = rt; error = null }).padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = type == rt, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        Text(s.reportType(rt), style = MaterialTheme.typography.bodyLarge, fontWeight = if (type == rt) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
                AnimatedVisibility(type == ReportType.WRONG_CATEGORY) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(s.reportDietPrompt, style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(Diet.VEGAN, Diet.VEGETARIAN, Diet.ANIMAL).forEach { d ->
                                FilterChip(selected = diet == d, onClick = { diet = d }, label = { Text(s.dietLabel(d, false)) }, shape = CircleShape)
                            }
                        }
                    }
                }
                AnimatedVisibility(type == ReportType.WRONG_PRICE) {
                    OutlinedTextField(
                        price, { price = it }, singleLine = true, label = { Text(s.reportPricePrompt) }, supportingText = { Text(s.reportPriceHint) },
                        isError = priceTypo, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
                    )
                }
                AnimatedVisibility(type != null) {
                    val required = type != null && type != ReportType.WRONG_IMAGE && type != ReportType.WRONG_CATEGORY && !(type == ReportType.WRONG_PRICE)
                    OutlinedTextField(
                        text, { if (it.length <= ReportRules.MAX_TEXT) text = it }, minLines = 2, maxLines = 5, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (required) s.reportTextRequired else s.reportTextOptional) },
                        placeholder = { Text(type?.let { s.reportTypeHint(it) } ?: "") },
                        supportingText = { Text("${text.length}/${ReportRules.MAX_TEXT}") },
                    )
                }
                error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (done == null) TextButton(onClick = onDismiss) { Text(s.cancel) }
            if (done != null) Button(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(s.close) }
            else Button(
                enabled = request != null && problem == null && !priceTypo && !sending,
                onClick = {
                    val r = request ?: return@Button
                    sending = true
                    scope.launch {
                        val (updated, err) = model.report(productId, r)
                        sending = false
                        if (err == null) done = updated else error = err
                    }
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text(s.reportSend) }
        
            }
        }
    }
}
