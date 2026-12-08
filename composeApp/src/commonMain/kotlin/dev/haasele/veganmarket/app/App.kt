@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.haasele.veganmarket.app

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import dev.haasele.veganmarket.shared.*
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlin.math.roundToInt

@Composable
fun App() = CozyTheme {
    // Coil: Netzwerk-Fetcher (Ktor) und weiche Überblendung; läuft auf Web und Desktop gleich.
    setSingletonImageLoaderFactory { ctx ->
        ImageLoader.Builder(ctx).components { add(KtorNetworkFetcherFactory()) }.crossfade(true).build()
    }
    val scope = rememberCoroutineScope()
    val model = remember { AppModel(scope) }
    LaunchedEffect(model.lang) { applyDocumentLanguage(if (model.lang == Lang.DE) "de" else "en") }
    CompositionLocalProvider(LocalStrings provides stringsFor(model.lang), LocalLang provides model.lang) {
        // Erststart: Willkommens-Tour (Anmelden/Gast, Ernährungsweise); danach die App
        val fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        AnimatedContent(
            model.onboarded,
            transitionSpec = { fadeIn(fadeInSpec) togetherWith fadeOut(fadeOutSpec) },
        ) { done -> if (!done) WelcomeTour(model) else MainApp(model) }
        if (model.showLogin) LoginDialog(model)
    }
}

@Composable
private fun MainApp(model: AppModel) {
    var tab by remember { mutableStateOf(0) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val wide = maxWidth >= 840.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Spacer(Modifier.height(24.dp))
                    Logo(Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.height(24.dp))
                    NavItems(str).forEach { (i, label, icon) ->
                        NavigationRailItem(
                            selected = tab == i, onClick = { tab = i },
                            icon = { Icon(icon, null) }, label = { Text(label) },
                        )
                    }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f).nestedScroll(scroll.nestedScrollConnection),
                containerColor = MaterialTheme.colorScheme.surface,
                topBar = {
                    LargeFlexibleTopAppBar(
                        title = { Text("VeganMarket", fontWeight = FontWeight.ExtraBold) },
                        subtitle = { Text(str.tagline) },
                        navigationIcon = { if (!wide) Logo(Modifier.padding(start = 12.dp)) },
                        actions = { AccountAction(model) },
                        scrollBehavior = scroll,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    )
                },
                bottomBar = {
                    if (!wide) ShortNavigationBar {
                        NavItems(str).forEach { (i, label, icon) ->
                            ShortNavigationBarItem(
                                selected = tab == i, onClick = { tab = i },
                                icon = { Icon(icon, null) }, label = { Text(label) },
                            )
                        }
                    }
                },
            ) { padding ->
                Column(Modifier.padding(padding).fillMaxSize()) {
                    AnimatedVisibility(model.error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        ErrorBanner(model.error?.let { str.errorText(it) } ?: "")
                    }
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = {
                            val dir = if (targetState > initialState) 1 else -1
                            (slideInHorizontally(spatial) { dir * it / 6 } + fadeIn(effects)) togetherWith
                                (slideOutHorizontally(spatial) { -dir * it / 6 } + fadeOut(fastEffects))
                        },
                    ) { t -> if (t == 0) OffersScreen(model) else ShoppingScreen(model) }
                }
            }
        }

        AnimatedVisibility(
            model.showSettings,
            enter = slideInHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 2 } + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = slideOutHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) { it / 2 } + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
        ) { SettingsScreen(model) }
    }
}

/** Aktuelle Sprache (aus dem Composition-Local). */
private val str: S @Composable get() = LocalStrings.current

private fun NavItems(str: S) =
    listOf(Triple(0, str.navOffers, Lucide.Tags), Triple(1, str.navList, Lucide.ShoppingBasket))

@Composable
private fun Logo(modifier: Modifier = Modifier) {
    Box(
        modifier.size(44.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) { Icon(Lucide.Leaf, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun AccountAction(model: AppModel) {
    if (!model.loggedIn) {
        FilledTonalButton(onClick = { model.showLogin = true }, shapes = ButtonDefaults.shapes()) {
            Icon(Lucide.LogIn, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(str.signIn)
        }
    }
    IconButton(onClick = { model.showSettings = true }) { Icon(Lucide.Settings, str.settings) }
    Spacer(Modifier.width(4.dp))
}

@Composable
private fun ErrorBanner(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.large, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Lucide.CircleAlert, null)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun modeIcon(m: ViewMode) = when (m) {
    ViewMode.ALL -> Lucide.Utensils
    ViewMode.VEGETARIAN -> Lucide.Sprout
    ViewMode.VEGAN -> Lucide.Leaf
    ViewMode.VEGAN_ONLY -> Lucide.ShieldCheck
}

@Composable
private fun OffersScreen(model: AppModel) {
    var selected by remember { mutableStateOf<Offer?>(null) }
    selected?.let { o -> OfferDetailSheet(model, o) { selected = null } }
    // Bilder der ersten Treffer vorab laden, damit sie beim Scrollen schon im Cache sind
    val ctx = LocalPlatformContext.current
    LaunchedEffect(model.offers) {
        val loader = SingletonImageLoader.get(ctx)
        model.offers.take(30).mapNotNull { it.imageUrl }.forEach { loader.enqueue(ImageRequest.Builder(ctx).data(it).build()) }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(280.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Filters(model) }
        if (model.loading && model.offers.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
            }
        } else if (model.offers.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(Lucide.SearchX, str.emptyTitle, str.emptyText)
            }
        }
        itemsIndexed(model.offers, key = { _, o -> o.id }) { index, o ->
            OfferCard(model, o, index, { selected = o }, Modifier.animateItem(
                fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            ))
        }
    }
}

@Composable
private fun Filters(model: AppModel) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Suche
        OutlinedTextField(
            value = model.query, onValueChange = model::changeQuery, singleLine = true,
            placeholder = { Text(str.searchPlaceholder) },
            leadingIcon = { Icon(Lucide.Search, null) },
            trailingIcon = {
                AnimatedVisibility(model.query.isNotEmpty(), enter = scaleIn(spring(0.5f, 500f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
                    IconButton(onClick = { model.changeQuery("") }) { Icon(Lucide.X, str.clear) }
                }
            },
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedBorderColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        // Modi als verbundene Toggle-Buttons (Button Group, Expressive)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            val modes = ViewMode.entries
            modes.forEachIndexed { i, m ->
                val shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                ToggleButton(checked = model.mode == m, onCheckedChange = { model.changeMode(m) }, shapes = shapes) {
                    Icon(modeIcon(m), null, Modifier.size(ToggleButtonDefaults.IconSize))
                    Spacer(Modifier.width(ToggleButtonDefaults.IconSpacing))
                    Text(str.modeLabel(m))
                }
            }
        }
        // Händler
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Retailer.entries.forEach { r ->
                val sel = r in model.retailers
                FilterChip(
                    selected = sel, onClick = { model.toggleRetailer(r) }, label = { Text(r.label) },
                    leadingIcon = {
                        AnimatedContent(sel, transitionSpec = { scaleIn(spring(0.5f, 500f)) togetherWith scaleOut() }) { s ->
                            Icon(if (s) Lucide.Check else Lucide.Store, null, Modifier.size(FilterChipDefaults.IconSize))
                        }
                    },
                    shape = CircleShape,
                )
            }
        }
        // Unklare Angebote
        AnimatedVisibility(model.mode == ViewMode.VEGETARIAN || model.mode == ViewMode.VEGAN) {
            Surface(
                onClick = { model.changeShowUnclear(!model.showUnclear) },
                shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.CircleQuestionMark, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(str.showUnclear, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = model.showUnclear, onCheckedChange = model::changeShowUnclear)
                }
            }
        }
        AnimatedVisibility(model.hiddenCount > 0) {
            AssistChip(
                onClick = {}, label = { Text(str.hiddenOffers(model.hiddenCount)) },
                leadingIcon = { Icon(Lucide.EyeOff, null, Modifier.size(AssistChipDefaults.IconSize)) },
                shape = CircleShape,
            )
        }
    }
}

private data class DietStyle(val label: String, val container: Color, val content: Color)

@Composable
private fun dietStyle(o: Offer): DietStyle {
    val c = MaterialTheme.colorScheme
    val label = str.dietLabel(o.diet, o.diet == Diet.VEGAN && o.confidence < ModeFilter.STRICT_CONFIDENCE)
    return when (o.diet) {
        Diet.VEGAN -> DietStyle(label, c.primaryContainer, c.onPrimaryContainer)
        Diet.VEGETARIAN -> DietStyle(label, c.tertiaryContainer, c.onTertiaryContainer)
        Diet.ANIMAL -> DietStyle(label, c.errorContainer, c.onErrorContainer)
        Diet.UNKNOWN -> DietStyle(label, c.surfaceVariant, c.onSurfaceVariant)
        Diet.NON_FOOD -> DietStyle(label, c.secondaryContainer, c.onSecondaryContainer)
    }
}

@Composable
private fun OfferCard(model: AppModel, o: Offer, index: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val style = dietStyle(o)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsStateSpring(if (pressed) 0.96f else 1f)

    // Gestaffelter, federnder Auftritt
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay((index.coerceAtMost(12) * 40).toLong())
        enter.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 260f))
    }

    ElevatedCard(
        onClick = onOpen, interactionSource = interaction, shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.fillMaxWidth().graphicsLayer {
            val s = (0.85f + 0.15f * enter.value) * press
            scaleX = s; scaleY = s; alpha = enter.value.coerceIn(0f, 1f)
        },
    ) {
        // Bildfläche: tonaler Verlauf mit Cookie-Shape und Motiv-Icon
        Box(
            Modifier.fillMaxWidth().height(132.dp).background(
                Brush.verticalGradient(listOf(style.container, MaterialTheme.colorScheme.surfaceContainerLow)),
            ),
            contentAlignment = Alignment.Center,
        ) {
            OfferImage(o, style)

            Row(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                // Im Modus "Nur vegan" gibt es keine Kennzeichnung, weil ohnehin alles vegan ist.
                if (model.mode != ViewMode.VEGAN_ONLY) DietBadge(o, style)
            }
            val pct = discountPercent(o)
            if (pct != null) {
                Surface(
                    Modifier.align(Alignment.TopEnd).padding(12.dp), shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondary, contentColor = MaterialTheme.colorScheme.onSecondary,
                ) {
                    Text("−$pct %", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
            Text(o.retailer.label.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(o.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            o.brand?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                o.priceCents?.let { Text(str.money(it), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold) }
                o.originalPriceCents?.let {
                    Text(str.money(it), textDecoration = TextDecoration.LineThrough, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
                }
                o.unit?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Text(str.validUntil(o.validTo), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            if (model.mode != ViewMode.VEGAN_ONLY) {
                Text(Reasons.render(o.reason, LocalLang.current), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                FavoriteButton(o.id in model.favorites) { model.toggleFavorite(o) }
                Spacer(Modifier.weight(1f))
                FilledTonalButton(onClick = { model.addToShopping(o) }, shapes = ButtonDefaults.shapes()) {
                    Icon(Lucide.Plus, null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(str.listShort)
                }
            }
        }
    }
}

@Composable
private fun OfferImage(o: Offer, style: DietStyle) {
    // Die Illustration liegt immer darunter: sie ist Vorschau beim Laden und Ersatz bei fehlendem/defektem Foto.
    Box(
        Modifier.size(92.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(style.content.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) { Icon(offerIcon(o), null, tint = style.content, modifier = Modifier.size(44.dp)) }

    val url = o.imageUrl ?: return
    var loaded by remember(url) { mutableStateOf(false) }
    val show by animateFloatAsState(if (loaded) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec())
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = show }, contentAlignment = Alignment.Center) {
        Surface(
            Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 12.dp), shape = MaterialTheme.shapes.large,
            color = Color.White.copy(alpha = 0.92f),
        ) {
            AsyncImage(
                model = ImageRequest.Builder(LocalPlatformContext.current).data(url).crossfade(true).build(),
                contentDescription = o.title, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.padding(6.dp),
                onSuccess = { loaded = true }, onError = { loaded = false },
            )
        }
        // Lizenz (CC-BY-SA) verlangt Quellenangabe
        Text(
            str.photoCredit, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 2.dp),
        )
    }
}

@Composable
private fun OfferDetailSheet(model: AppModel, o: Offer, onDismiss: () -> Unit) {
    val style = dietStyle(o)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.extraLarge)
                    .background(Brush.verticalGradient(listOf(style.container, MaterialTheme.colorScheme.surfaceContainerLow))),
                contentAlignment = Alignment.Center,
            ) { OfferImage(o, style) }
            Text(o.retailer.label.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(o.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            o.brand?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (model.mode != ViewMode.VEGAN_ONLY) DietBadge(o, style)
                o.priceCents?.let { Text(str.money(it), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold) }
                o.unit?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (model.mode != ViewMode.VEGAN_ONLY) {
                Text(Reasons.render(o.reason, LocalLang.current), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Lucide.ScrollText, null, tint = MaterialTheme.colorScheme.primary)
                Text(str.ingredients, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            if (o.ingredients != null) {
                Text(o.ingredients!!, style = MaterialTheme.typography.bodyLarge)
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        Icon(Lucide.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            str.ingredientsSource(o.dataSource, o.ean, o.ingredientsReliable),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(
                    if (o.ean == null) str.noBarcode else str.noIngredientsForBarcode(o.ean!!),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (o.productId != null) ProductDataSection(model, o)
            if (o.imageUrl != null && o.dataSource == null && !o.imageVerified) {
                Text(str.photoMatchedByTitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { model.addToShopping(o) }, shapes = ButtonDefaults.shapes()) {
                    Icon(Lucide.Plus, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(str.addToListLong)
                }
                FilledTonalButton(onClick = { model.toggleFavorite(o) }, shapes = ButtonDefaults.shapes()) {
                    Icon(Lucide.Heart, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(if (o.id in model.favorites) str.saved else str.save)
                }
            }
            // Problem melden (nur angemeldet: so zählt jede Person einmal)
            var showReport by remember { mutableStateOf(false) }
            if (o.productId != null) {
                TextButton(onClick = { if (model.loggedIn) showReport = true else model.showLogin = true }) {
                    Icon(Lucide.Flag, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(str.reportAction)
                }
                if (!model.loggedIn) Text(str.reportLoginNeeded, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                if (showReport) ReportDialog(model, o.productId!!) { showReport = false }
            }
        }
    }
}

/** Prüfstatus je Feld, Belege und Preisverlauf aus der Produktdatenbank. */
@Composable
private fun ProductDataSection(model: AppModel, o: Offer) {
    val detail by produceState<ProductDetail?>(null, o.productId) { value = model.loadProduct(o.productId!!) }
    val d = detail ?: return
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Lucide.ShieldCheck, null, tint = MaterialTheme.colorScheme.primary)
        Text(str.dataQuality, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VerifyChip(str.chipClassification, d.dietVerification)
        VerifyChip(str.chipIngredients, d.ingredientsVerification)
        VerifyChip(str.chipPhoto, d.images.firstOrNull { it.url == o.imageUrl }?.verification ?: Verification.UNVERIFIED)
    }
    d.dietVerifiedBy?.let { Text(str.classificationConfirmedBy(Reasons.render(it, LocalLang.current)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    d.verification?.let { v ->
        Text(v.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        v.evidence.take(4).forEach { e ->
            val host = e.url.removePrefix("https://").substringBefore('/')
            Surface(onClick = { runCatching { uri.openUri(e.url) } }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(if (e.quoteFound) Lucide.CircleCheck else Lucide.CircleAlert, null, Modifier.size(18.dp),
                        tint = if (e.quoteFound) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    Column {
                        Text(host, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text("„${e.quote}“", style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(if (e.quoteFound) str.quoteFound else str.quoteNotFound, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
    }
    if (d.alternativeNames.isNotEmpty()) {
        Text(str.alsoKnownAs(d.alternativeNames.take(5).joinToString(" · ")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (d.priceHistory.size >= 2) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Lucide.TrendingDown, null, tint = MaterialTheme.colorScheme.primary)
            Text(str.priceHistory, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        PriceSpark(d.priceHistory.map { it.priceCents }, Modifier.fillMaxWidth().height(64.dp))
        d.priceHistory.takeLast(6).reversed().forEach {
            Text("${it.retailer.label} · ${str.date(it.validFrom)} – ${str.date(it.validTo)} · ${str.money(it.priceCents)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun VerifyChip(label: String, v: Verification) {
    val c = MaterialTheme.colorScheme
    val (icon, text, bg, fg) = when (v) {
        Verification.VERIFIED -> listOf(Lucide.ShieldCheck, str.chipVerified(label), c.primaryContainer, c.onPrimaryContainer)
        Verification.DISPUTED -> listOf(Lucide.TriangleAlert, str.chipDisputed(label), c.errorContainer, c.onErrorContainer)
        Verification.REJECTED -> listOf(Lucide.ShieldX, str.chipRejected(label), c.errorContainer, c.onErrorContainer)
        Verification.UNVERIFIED -> listOf(Lucide.ShieldQuestionMark, str.chipUnverified(label), c.surfaceVariant, c.onSurfaceVariant)
    }
    @Suppress("UNCHECKED_CAST")
    Surface(color = bg as Color, contentColor = fg as Color, shape = CircleShape) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon as androidx.compose.ui.graphics.vector.ImageVector, null, Modifier.size(16.dp))
            Text(text as String, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun PriceSpark(values: List<Int>, modifier: Modifier = Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.secondary
    androidx.compose.foundation.Canvas(modifier) {
        val lo = values.min().toFloat(); val hi = values.max().toFloat(); val span = (hi - lo).coerceAtLeast(1f)
        val pts = values.mapIndexed { i, v ->
            androidx.compose.ui.geometry.Offset(
                if (values.size == 1) size.width / 2 else size.width * i / (values.size - 1),
                size.height - 8f - (v - lo) / span * (size.height - 16f),
            )
        }
        pts.zipWithNext { a, b -> drawLine(line, a, b, strokeWidth = 5f, cap = androidx.compose.ui.graphics.StrokeCap.Round) }
        pts.forEach { drawCircle(dot, 7f, it) }
    }
}

@Composable
private fun animateFloatAsStateSpring(target: Float): State<Float> =
    animateFloatAsState(target, MaterialTheme.motionScheme.fastSpatialSpec())

private fun discountPercent(o: Offer): Int? {
    val p = o.priceCents ?: return null
    val old = o.originalPriceCents ?: return null
    if (old <= p) return null
    return ((old - p) * 100f / old).roundToInt().takeIf { it > 0 }
}

@Composable
private fun DietBadge(o: Offer, s: DietStyle) {
    Surface(color = s.container, contentColor = s.content, shape = CircleShape) {
        Row(Modifier.padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(dietIcon(o.diet), null, Modifier.size(16.dp))
            Text(s.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (o.dietVerified) Icon(Lucide.ShieldCheck, str.verifiedDesc, Modifier.size(16.dp))
        }
    }
}

/** Herz mit federndem "Pop" beim Umschalten. */
@Composable
private fun FavoriteButton(favorite: Boolean, onClick: () -> Unit) {
    val pop = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(favorite) {
        if (first) { first = false; return@LaunchedEffect }
        pop.snapTo(0.5f)
        pop.animateTo(1f, spring(dampingRatio = 0.3f, stiffness = 380f))
    }
    FilledIconToggleButton(
        checked = favorite, onCheckedChange = { onClick() },
        colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            checkedContentColor = MaterialTheme.colorScheme.secondary,
        ),
    ) {
        Icon(
            Lucide.Heart, if (favorite) str.removeFavorite else str.saveFavorite,
            modifier = Modifier.scale(pop.value),
            tint = if (favorite) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, action: (@Composable () -> Unit)? = null) {
    val pop = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 200f)) }
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(120.dp).scale(pop.value).clip(MaterialShapes.Clover4Leaf.toShape()).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.invoke()
    }
}

@Composable
private fun ShoppingScreen(model: AppModel) {
    if (!model.loggedIn) {
        EmptyState(
            Lucide.ShoppingBasket, str.shopTitle,
            str.shopGuestText,
        ) {
            Button(onClick = { model.showLogin = true }, shapes = ButtonDefaults.shapes()) {
                Icon(Lucide.LogIn, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(str.signInOrRegister)
            }
        }
        return
    }
    var text by remember { mutableStateOf("") }
    val submit = { if (text.isNotBlank()) { model.addShoppingText(text); text = "" } }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true, shape = CircleShape,
                placeholder = { Text(str.shopNewEntry) }, leadingIcon = { Icon(Lucide.ListPlus, null) },
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedBorderColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f),
            )
            FilledIconButton(onClick = submit, modifier = Modifier.size(56.dp)) { Icon(Lucide.Plus, str.addDesc) }
        }
        if (model.shopping.isEmpty()) {
            EmptyState(Lucide.ShoppingBasket, str.shopEmptyTitle, str.shopEmptyText)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(model.shopping, key = { it.id }) { item ->
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = if (item.done) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().animateItem(
                        fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                        placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                    ),
                ) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = item.done, onCheckedChange = { model.toggleShopping(item) })
                        Text(
                            item.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                            textDecoration = if (item.done) TextDecoration.LineThrough else null,
                            color = if (item.done) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                        )
                        IconButton(onClick = { model.deleteShopping(item) }) { Icon(Lucide.Trash2, str.delete, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginDialog(model: AppModel) {
    AlertDialog(
        onDismissRequest = { model.showLogin = false },
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            Box(Modifier.size(64.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Lucide.Leaf, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(30.dp))
            }
        },
        text = { AuthForm(model) },
        confirmButton = { TextButton(onClick = { model.showLogin = false }) { Text(str.cancel) } },
    )
}
