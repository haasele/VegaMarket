package de.prospektkompass.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.prospektkompass.shared.*

private val Green = Color(0xFF2E7D32)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val scope = rememberCoroutineScope()
    val model = remember { AppModel(scope) }
    var tab by remember { mutableStateOf(0) }

    MaterialTheme(colorScheme = lightColorScheme(primary = Green, secondary = Green)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Prospekt-Kompass") },
                    actions = {
                        if (model.loggedIn) {
                            Text(model.email ?: "", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = model::logout) { Text("Abmelden") }
                        } else {
                            TextButton(onClick = { model.showLogin = true }) { Text("Anmelden") }
                        }
                    },
                )
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Angebote") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Einkaufsliste") })
                }
                model.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
                }
                if (tab == 0) OffersScreen(model) else ShoppingScreen(model)
            }
        }
        if (model.showLogin) LoginDialog(model)
    }
}

private fun modeLabel(m: ViewMode) = when (m) {
    ViewMode.ALL -> "Alle"
    ViewMode.VEGETARIAN -> "Vegetarisch"
    ViewMode.VEGAN -> "Vegan"
    ViewMode.VEGAN_ONLY -> "Nur vegan"
}

@Composable
private fun OffersScreen(model: AppModel) {
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ViewMode.entries.forEach { m ->
                FilterChip(selected = model.mode == m, onClick = { model.changeMode(m) }, label = { Text(modeLabel(m)) })
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Retailer.entries.forEach { r ->
                FilterChip(selected = r in model.retailers, onClick = { model.toggleRetailer(r) }, label = { Text(r.label) })
            }
        }
        OutlinedTextField(
            value = model.query, onValueChange = model::changeQuery, singleLine = true,
            label = { Text("Suchen (z. B. Hafer, Tofu)") }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        if (model.mode == ViewMode.VEGETARIAN || model.mode == ViewMode.VEGAN) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = model.showUnclear, onCheckedChange = model::changeShowUnclear)
                Text("Auch unklare Angebote zeigen")
            }
        }
        if (model.hiddenCount > 0) {
            Text(
                "${model.hiddenCount} Angebote ausgeblendet",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
            )
        }
        if (model.loading && model.offers.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (model.offers.isEmpty()) {
            Text("Keine Angebote gefunden.", modifier = Modifier.padding(16.dp))
        }
        LazyVerticalGrid(columns = GridCells.Adaptive(300.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(model.offers, key = { it.id }) { OfferCard(model, it) }
        }
    }
}

private fun euro(cents: Int) = "${cents / 100},${(cents % 100).toString().padStart(2, '0')} €"

@Composable
private fun OfferCard(model: AppModel, o: Offer) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(o.retailer.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.weight(1f))
                // Im Modus "Nur vegan" gibt es keine Kennzeichnung, weil ohnehin alles vegan ist.
                if (model.mode != ViewMode.VEGAN_ONLY) DietBadge(o)
            }
            Text(o.title, style = MaterialTheme.typography.titleMedium)
            o.brand?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                o.priceCents?.let { Text(euro(it), style = MaterialTheme.typography.titleLarge) }
                o.originalPriceCents?.let {
                    Text(euro(it), textDecoration = TextDecoration.LineThrough, style = MaterialTheme.typography.bodySmall)
                }
                o.unit?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            Text("gültig bis ${o.validTo}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            if (model.mode != ViewMode.VEGAN_ONLY) {
                Text(o.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            Row {
                TextButton(onClick = { model.toggleFavorite(o) }) { Text(if (o.id in model.favorites) "★ Favorit" else "☆ Merken") }
                TextButton(onClick = { model.addToShopping(o) }) { Text("+ Liste") }
            }
        }
    }
}

@Composable
private fun DietBadge(o: Offer) {
    val (text, color) = when (o.diet) {
        Diet.VEGAN -> (if (o.confidence >= ModeFilter.STRICT_CONFIDENCE) "vegan" else "wahrsch. vegan") to Green
        Diet.VEGETARIAN -> "vegetarisch" to Color(0xFF9E9D24)
        Diet.ANIMAL -> "tierisch" to Color(0xFFC62828)
        Diet.UNKNOWN -> "unklar" to Color(0xFF757575)
        Diet.NON_FOOD -> "Non-Food" to Color(0xFF455A64)
    }
    Surface(color = color, shape = MaterialTheme.shapes.small) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

@Composable
private fun ShoppingScreen(model: AppModel) {
    if (!model.loggedIn) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Die Einkaufsliste, Favoriten und gespeicherte Einstellungen gibt es mit Anmeldung.")
            Button(onClick = { model.showLogin = true }) { Text("Anmelden / Registrieren") }
        }
        return
    }
    var text by remember { mutableStateOf("") }
    Column(Modifier.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Neuer Eintrag") }, modifier = Modifier.weight(1f))
            Button(onClick = { model.addShoppingText(text); text = "" }) { Text("Hinzufügen") }
        }
        LazyColumn {
            items(model.shopping, key = { it.id }) { item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = item.done, onCheckedChange = { model.toggleShopping(item) })
                    Text(
                        item.text, modifier = Modifier.weight(1f),
                        textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    )
                    TextButton(onClick = { model.deleteShopping(item) }) { Text("Löschen") }
                }
            }
        }
    }
}

@Composable
private fun LoginDialog(model: AppModel) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { model.showLogin = false },
        title = { Text(if (register) "Registrieren" else "Anmelden") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(email, { email = it }, label = { Text("E-Mail") }, singleLine = true)
                OutlinedTextField(
                    password, { password = it }, label = { Text("Passwort (mind. 8 Zeichen)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                model.authError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { register = !register }) {
                    Text(if (register) "Schon ein Konto? Anmelden" else "Neu hier? Konto anlegen")
                }
            }
        },
        confirmButton = { Button(onClick = { model.authenticate(email, password, register) }) { Text(if (register) "Registrieren" else "Anmelden") } },
        dismissButton = { TextButton(onClick = { model.showLogin = false }) { Text("Abbrechen") } },
    )
}
