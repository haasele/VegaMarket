@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package dev.haasele.veganmarket.app

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.composables.icons.lucide.*
import dev.haasele.veganmarket.shared.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ShopDialog { EXPORT, SEND, RECEIVE }

@Composable
internal fun ShoppingScreen(model: AppModel) {
    val s = LocalStrings.current
    var detail by remember { mutableStateOf<Offer?>(null) }
    detail?.let { o -> OfferDetailSheet(model, o) { detail = null } }
    var dialog by remember { mutableStateOf<ShopDialog?>(null) }
    when (dialog) {
        ShopDialog.EXPORT -> ExportSheet(model) { dialog = null }
        ShopDialog.SEND -> SendSheet(model) { dialog = null }
        ShopDialog.RECEIVE -> ReceiveSheet(model) { dialog = null }
        null -> {}
    }
    var text by remember { mutableStateOf("") }
    val submit = { if (text.isNotBlank()) { model.addShoppingText(text); text = "" } }
    val view = model.shoppingView

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyVerticalGrid(
            columns = if (view == ShoppingView.TILES) GridCells.Adaptive(180.dp) else GridCells.Fixed(1),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(if (view == ShoppingView.COMPACT) 4.dp else 8.dp),
            modifier = Modifier.widthIn(max = 960.dp).fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, singleLine = true, shape = CircleShape,
                        placeholder = { Text(s.shopNewEntry) }, leadingIcon = { Icon(Lucide.ListPlus, null) },
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    FilledIconButton(onClick = submit, modifier = Modifier.size(56.dp)) { Icon(Lucide.Plus, s.addDesc) }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    ViewToggle(model)
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = { dialog = ShopDialog.EXPORT }, enabled = model.shopping.isNotEmpty(), shapes = ButtonDefaults.shapes()) {
                        Icon(Lucide.Download, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.exportList)
                    }
                    FilledTonalButton(onClick = { dialog = ShopDialog.SEND }, enabled = model.shopping.isNotEmpty(), shapes = ButtonDefaults.shapes()) {
                        Icon(Lucide.Smartphone, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.sendToPhone)
                    }
                    OutlinedButton(onClick = { dialog = ShopDialog.RECEIVE }, shapes = ButtonDefaults.shapes()) {
                        Icon(Lucide.ArrowDownToLine, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.receiveList)
                    }
                }
            }
            if (model.shopping.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                val done = model.shopping.count { it.done }
                val total = model.shopping.filter { !it.done }.sumOf { it.offer?.priceCents ?: 0 }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        s.doneCount(done, model.shopping.size) + if (total > 0) " · " + s.listTotal(total) else "",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                    )
                    if (done > 0) TextButton(onClick = model::clearDone) {
                        Icon(Lucide.ListChecks, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.clearDone)
                    }
                }
            }
            if (!model.loggedIn) item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, onClick = { model.showLogin = true }) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lucide.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(s.shopGuestNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text(s.signIn, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (model.shopping.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyState(Lucide.ShoppingBasket, s.shopEmptyTitle, s.shopEmptyText) }
            items(model.shopping, key = { it.id }) { item ->
                val anim = Modifier.animateItem(
                    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                    fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                )
                val open = item.offer?.let { o -> { detail = o } }
                when (view) {
                    ShoppingView.LIST -> ListRow(model, item, open, anim)
                    ShoppingView.COMPACT -> CompactRow(model, item, open, anim)
                    ShoppingView.TILES -> TileCard(model, item, open, anim)
                }
            }
        }
    }
}

@Composable
private fun ViewToggle(model: AppModel) {
    val s = LocalStrings.current
    val views = listOf(
        Triple(ShoppingView.LIST, Lucide.LayoutList, s.viewList),
        Triple(ShoppingView.COMPACT, Lucide.Rows3, s.viewCompact),
        Triple(ShoppingView.TILES, Lucide.LayoutGrid, s.viewTiles),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        views.forEachIndexed { i, (v, icon, label) ->
            val shapes = when (i) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                views.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            ToggleButton(checked = model.shoppingView == v, onCheckedChange = { model.changeShoppingView(v) }, shapes = shapes) {
                Icon(icon, null, Modifier.size(ToggleButtonDefaults.IconSize)); Spacer(Modifier.width(ToggleButtonDefaults.IconSpacing)); Text(label)
            }
        }
    }
}

private fun ShoppingItem.title() = offer?.title ?: text
private fun ShoppingItem.itemContainer(): @Composable () -> Color = {
    if (done) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerHigh
}

/** Produktbild in kleiner Form: Illustration als Platzhalter, Foto darüber (weißer Hintergrund verschmilzt mit der Fläche). */
@Composable
internal fun ProductThumb(offer: Offer?, size: Dp, modifier: Modifier = Modifier, fill: Boolean = false) {
    val c = MaterialTheme.colorScheme
    val tint = if (offer != null) dietStyle(offer).container else c.secondaryContainer
    val dark = c.surface.luminanceIsDark()
    val shape = MaterialTheme.shapes.large
    val base = if (fill) modifier.fillMaxWidth().height(size) else modifier.size(size)
    Box(base.clip(shape).background(Brush.verticalGradient(listOf(tint, c.surfaceContainerLow))), contentAlignment = Alignment.Center) {
        Icon(if (offer != null) offerIcon(offer) else Lucide.Package, null, Modifier.size(size * 0.45f), tint = (if (offer != null) dietStyle(offer).content else c.onSecondaryContainer).copy(alpha = 0.55f))
        val url = offer?.imageUrl?.let(::absoluteImageUrl)
        if (url != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalPlatformContext.current).data(url).crossfade(true).build(),
                contentDescription = offer.title, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp).blendMultiply(!dark),
            )
        }
    }
}

@Composable
private fun androidx.compose.ui.graphics.Color.luminanceIsDark() = (red * 0.299f + green * 0.587f + blue * 0.114f) < 0.5f

@Composable
private fun SubLine(item: ShoppingItem) {
    val s = LocalStrings.current
    val o = item.offer ?: return
    Text(
        listOfNotNull(o.retailer.label, o.priceCents?.let { s.money(it) }, o.unit).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ListRow(model: AppModel, item: ShoppingItem, open: (() -> Unit)?, modifier: Modifier) {
    val s = LocalStrings.current
    Surface(shape = MaterialTheme.shapes.extraLarge, color = item.itemContainer()(), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Checkbox(checked = item.done, onCheckedChange = { model.toggleShopping(item) })
            ProductThumb(item.offer, 56.dp, if (open != null) Modifier.clickable(onClick = open) else Modifier)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f).let { if (open != null) it.clickable(onClick = open) else it }) {
                Text(
                    item.title(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    color = if (item.done) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                )
                SubLine(item)
            }
            if (open != null) IconButton(onClick = open) { Icon(Lucide.ExternalLink, s.openProduct, tint = MaterialTheme.colorScheme.primary) }
            IconButton(onClick = { model.deleteShopping(item) }) { Icon(Lucide.Trash2, s.delete, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun CompactRow(model: AppModel, item: ShoppingItem, open: (() -> Unit)?, modifier: Modifier) {
    val s = LocalStrings.current
    Surface(shape = MaterialTheme.shapes.large, color = item.itemContainer()(), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = item.done, onCheckedChange = { model.toggleShopping(item) })
            Text(
                item.title(), Modifier.weight(1f).let { if (open != null) it.clickable(onClick = open) else it }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textDecoration = if (item.done) TextDecoration.LineThrough else null,
                color = if (item.done) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
            )
            item.offer?.let { o ->
                Text(listOfNotNull(o.retailer.label, o.priceCents?.let { s.money(it) }).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            IconButton(onClick = { model.deleteShopping(item) }, modifier = Modifier.size(40.dp)) { Icon(Lucide.X, s.delete, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun TileCard(model: AppModel, item: ShoppingItem, open: (() -> Unit)?, modifier: Modifier) {
    val s = LocalStrings.current
    Surface(shape = MaterialTheme.shapes.extraLarge, color = item.itemContainer()(), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ProductThumb(item.offer, 110.dp, if (open != null) Modifier.clickable(onClick = open) else Modifier, fill = true)
            Text(
                item.title(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2,
                textDecoration = if (item.done) TextDecoration.LineThrough else null,
                color = if (item.done) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                modifier = if (open != null) Modifier.clickable(onClick = open) else Modifier,
            )
            SubLine(item)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = item.done, onCheckedChange = { model.toggleShopping(item) })
                Spacer(Modifier.weight(1f))
                if (open != null) IconButton(onClick = open, modifier = Modifier.size(40.dp)) { Icon(Lucide.ExternalLink, s.openProduct, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) }
                IconButton(onClick = { model.deleteShopping(item) }, modifier = Modifier.size(40.dp)) { Icon(Lucide.Trash2, s.delete, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

// ---------------------------------------------------------------- Export / Übertragen / Empfangen

@Composable
private fun SheetHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    Row(Modifier.padding(end = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ExportSheet(model: AppModel, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val clipboard = LocalClipboardManager.current
    val text = remember(model.shopping.toList()) { model.exportText(s.exportHeader, s.doneMark, s.openMark) }
    var info by remember { mutableStateOf<String?>(null) }
    AdaptiveSheet(onDismiss, maxWidth = 560.dp) { wide ->
        Column(Modifier.padding(horizontal = 24.dp).padding(top = if (wide) 24.dp else 0.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SheetHeader(Lucide.Download, s.exportTitle)
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                SelectionContainer { Text(text, Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodyMedium) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { clipboard.setText(AnnotatedString(text)); info = s.exportCopied }, shapes = ButtonDefaults.shapes()) {
                    Icon(Lucide.Copy, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.exportCopy)
                }
                FilledTonalButton(onClick = { info = saveTextFile(s.exportFile, text)?.let { s.exportSavedTo(it) } }, shapes = ButtonDefaults.shapes()) {
                    Icon(Lucide.FileDown, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.exportSave)
                }
            }
            info?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun SendSheet(model: AppModel, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var created by remember { mutableStateOf<TransferCreated?>(null) }
    var left by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<UiError?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(created) {
        val c = created ?: return@LaunchedEffect
        left = c.expiresInSeconds
        while (left > 0) { delay(1000); left-- }
    }
    AdaptiveSheet(onDismiss, maxWidth = 520.dp) { wide ->
        Column(Modifier.padding(horizontal = 24.dp).padding(top = if (wide) 24.dp else 0.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth()) { SheetHeader(Lucide.Smartphone, s.sendTitle) }
            Text(s.sendHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val c = created
            if (c != null && left > 0) {
                Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        c.code.chunked(3).joinToString(" "), Modifier.padding(horizontal = 32.dp, vertical = 18.dp),
                        style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Text("${left / 60}:${(left % 60).toString().padStart(2, '0')} · " + s.transferExpires(c.expiresInSeconds / 60), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Button(
                    enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 52.dp),
                    onClick = { busy = true; scope.launch { val (r, e) = model.sendToPhone(); busy = false; created = r; error = e } },
                ) { Icon(Lucide.KeyRound, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.sendCreate) }
            }
            error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error) }
            Text(s.sendNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun ReceiveSheet(model: AppModel, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<UiError?>(null) }
    var result by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { delay(300); runCatching { focus.requestFocus() } }
    AdaptiveSheet(onDismiss, maxWidth = 480.dp) { wide ->
        Column(Modifier.padding(horizontal = 24.dp).padding(top = if (wide) 24.dp else 0.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SheetHeader(Lucide.ArrowDownToLine, s.receiveTitle)
            if (result != null) {
                Text(s.received(result!!), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                Button(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(s.close) }
            } else {
                Text(s.receiveHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    code, { v -> code = v.filter { it.isDigit() }.take(6); error = null }, singleLine = true, label = { Text(s.codeLabel) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), isError = error != null,
                    textStyle = MaterialTheme.typography.headlineSmall, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                error?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error) }
                Button(
                    enabled = code.length == 6 && !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    onClick = { busy = true; scope.launch { val (n, e) = model.receiveList(code); busy = false; error = e; if (e == null) result = n } },
                ) { Text(s.receiveButton) }
            }
        }
    }
}
