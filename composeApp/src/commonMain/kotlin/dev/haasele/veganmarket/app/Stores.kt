@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package dev.haasele.veganmarket.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import dev.haasele.veganmarket.shared.Retailer

/** Händler-Filter: mehrere gleichzeitig wählbar, optional nach Händler gruppiert. */
@Composable
fun StoreFilterSheet(model: AppModel, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    AdaptiveSheet(onDismiss, maxWidth = 640.dp) { wide ->
        Column(Modifier.padding(horizontal = 24.dp).padding(top = if (wide) 24.dp else 0.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Lucide.Store, null, tint = MaterialTheme.colorScheme.primary)
                Text(s.storesTitle, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            Text(s.storesHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { model.setStores(Retailer.entries.toSet()) }, shapes = ButtonDefaults.shapes()) {
                    Icon(Lucide.CheckCheck, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.storesSelectAll)
                }
                OutlinedButton(onClick = model::clearStores, enabled = model.retailers.isNotEmpty(), shapes = ButtonDefaults.shapes()) {
                    Icon(Lucide.RotateCcw, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.storesClearAll)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = if (wide) 3 else 2) {
                Retailer.entries.forEach { r ->
                    val on = r in model.retailers
                    Surface(
                        onClick = { model.toggleRetailer(r) }, shape = MaterialTheme.shapes.large,
                        color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.weight(1f).defaultMinSize(minWidth = 140.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Lucide.Store, null, tint = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(r.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Checkbox(checked = on, onCheckedChange = null)
                        }
                    }
                }
            }
            HorizontalDivider()
            Surface(onClick = { model.changeGroupByStore(!model.groupByStore) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Lucide.LayoutList, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        Text(s.groupByStore, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(s.groupByStoreHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = model.groupByStore, onCheckedChange = model::changeGroupByStore)
                }
            }
            Button(onClick = onDismiss, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(s.showResults) }
        }
    }
}

/** Kompakte Filterzeile auf der Hauptseite: Auswahl-Chip (mit Anzahl) + entfernbare Chips der gewählten Händler. */
@Composable
fun StoreFilterRow(model: AppModel, onOpen: () -> Unit) {
    val s = LocalStrings.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = model.retailers.isNotEmpty(), onClick = onOpen, label = { Text(s.storesCount(model.retailers.size)) },
            leadingIcon = { Icon(Lucide.Store, null, Modifier.size(FilterChipDefaults.IconSize)) },
            trailingIcon = { Icon(Lucide.ChevronDown, null, Modifier.size(FilterChipDefaults.IconSize)) },
            shape = CircleShape,
        )
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Retailer.entries.filter { it in model.retailers }.forEach { r ->
                InputChip(
                    selected = true, onClick = { model.toggleRetailer(r) }, label = { Text(r.label) }, shape = CircleShape,
                    trailingIcon = { Icon(Lucide.X, s.clear, Modifier.size(InputChipDefaults.IconSize)) },
                )
            }
        }
        if (model.retailers.isNotEmpty()) TextButton(onClick = model::clearStores) { Text(s.storesClearAll) }
    }
}
