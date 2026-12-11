@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.haasele.veganmarket.app

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import dev.haasele.veganmarket.shared.ViewMode

/** Die drei Ernährungsweisen der Tour (VEGAN wird mit dem Schalter "streng" zu VEGAN_ONLY). */
private enum class DietChoice { ALL, VEGETARIAN, VEGAN }

/**
 * Willkommens-Tour: Seite 1 Anmelden oder als Gast fortfahren (mit Hinweis zur Speicherung), Seite 2 die Frage,
 * was angezeigt werden soll. Ist ein Konto schon eingerichtet (anderes Gerät), entfällt die Tour von selbst.
 */
@Composable
fun WelcomeTour(model: AppModel) {
    val s = LocalStrings.current
    var step by remember { mutableStateOf(0) }
    // Nach erfolgreicher Registrierung/Anmeldung geht es mit der Frage weiter
    LaunchedEffect(model.loggedIn) { if (model.loggedIn && step == 0) step = 1 }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f), MaterialTheme.colorScheme.surface)),
        ),
    ) {
        Column(
            Modifier.align(Alignment.Center).safeDrawingPadding().widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
            val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(spatial) { dir * it / 3 } + fadeIn(effects)) togetherWith (slideOutHorizontally(spatial) { -dir * it / 3 } + fadeOut(effects))
                },
            ) { page ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (page == 0) WelcomePage(model, onGuest = { step = 1 }) else DietPage(model, onBack = { step = 0 })
                }
            }
            StepDots(step, 2)
            Text(s.stepOf(step + 1, 2), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun StepDots(current: Int, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val w by animateFloatAsState(if (i == current) 28f else 10f, spring(dampingRatio = 0.55f, stiffness = 380f))
            Box(Modifier.height(10.dp).width(w.dp).clip(CircleShape).background(if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
        }
    }
}

@Composable
private fun WelcomePage(model: AppModel, onGuest: () -> Unit) {
    val s = LocalStrings.current
    var showForm by remember { mutableStateOf(false) }
    Box(
        Modifier.size(96.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) { Icon(Lucide.Leaf, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onPrimary) }
    Text(s.welcomeTitle, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
    Text(s.welcomeSubtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

    // Gast vs. Konto: klar sagen, was wo gespeichert wird
    InfoCard(Lucide.Smartphone, s.guestTitle, s.guestInfo)
    InfoCard(Lucide.Cloud, s.accountTitle, s.accountInfo)

    AnimatedVisibility(showForm, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Box(Modifier.padding(16.dp)) { AuthForm(model) }
        }
    }
    Button(onClick = { showForm = !showForm }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Icon(Lucide.LogIn, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.signInOrRegister)
    }
    FilledTonalButton(onClick = onGuest, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Icon(Lucide.User, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.continueAsGuest)
    }
}

@Composable
private fun InfoCard(icon: ImageVector, title: String, text: String) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(MaterialShapes.Clover4Leaf.toShape()).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DietPage(model: AppModel, onBack: () -> Unit) {
    val s = LocalStrings.current
    var choice by remember { mutableStateOf(when (model.mode) { ViewMode.ALL -> DietChoice.ALL; ViewMode.VEGETARIAN -> DietChoice.VEGETARIAN; else -> DietChoice.VEGAN }) }
    var strict by remember { mutableStateOf(model.mode == ViewMode.VEGAN_ONLY) }
    Text(s.dietQuestionTitle, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
    Text(s.dietQuestionSubtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    ChoiceCard(Lucide.Utensils, s.dietAllTitle, s.dietAllText, choice == DietChoice.ALL) { choice = DietChoice.ALL }
    ChoiceCard(Lucide.Sprout, s.dietVegetarianTitle, s.dietVegetarianText, choice == DietChoice.VEGETARIAN) { choice = DietChoice.VEGETARIAN }
    ChoiceCard(Lucide.Leaf, s.dietVeganTitle, s.dietVeganText, choice == DietChoice.VEGAN) { choice = DietChoice.VEGAN }
    AnimatedVisibility(choice == DietChoice.VEGAN, enter = expandVertically(spring(0.7f, 400f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Surface(onClick = { strict = !strict }, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Lucide.ShieldCheck, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(s.strictTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(s.strictText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = strict, onCheckedChange = { strict = it })
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onBack, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 56.dp)) {
            Icon(Lucide.ArrowLeft, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Text(s.back)
        }
        Button(
            onClick = {
                model.completeOnboarding(when (choice) { DietChoice.ALL -> ViewMode.ALL; DietChoice.VEGETARIAN -> ViewMode.VEGETARIAN; DietChoice.VEGAN -> if (strict) ViewMode.VEGAN_ONLY else ViewMode.VEGAN })
            },
            shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).heightIn(min = 56.dp),
        ) { Text(s.getStarted); Spacer(Modifier.width(ButtonDefaults.IconSpacing)); Icon(Lucide.ArrowRight, null, Modifier.size(ButtonDefaults.IconSize)) }
    }
}

/** Auswahlkarte mit federnder Hervorhebung. */
@Composable
internal fun ChoiceCard(icon: ImageVector, title: String, text: String, selected: Boolean, onClick: () -> Unit) {
    val container by animateColorAsState(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.motionScheme.defaultEffectsSpec())
    val scale by animateFloatAsState(if (selected) 1.02f else 1f, MaterialTheme.motionScheme.fastSpatialSpec())
    Surface(
        onClick = onClick, shape = MaterialTheme.shapes.extraLarge, color = container,
        modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AnimatedVisibility(selected, enter = scaleIn(spring(0.45f, 500f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
                Icon(Lucide.CircleCheck, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** E-Mail/Passwort-Formular mit Umschalter Anmelden/Registrieren – in der Tour und im Dialog gleich. */
@Composable
fun AuthForm(model: AppModel) {
    val s = LocalStrings.current
    // Konto mit 2FA: zweiter Schritt statt des Passwortformulars
    if (model.mfaToken != null) { MfaStep(model); return }
    var forgot by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    if (forgot) ForgotPasswordDialog(model, onHaveCode = { forgot = false; reset = true }, onDismiss = { forgot = false })
    if (reset) ResetPasswordDialog(model) { reset = false }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    var showPw by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (register) s.loginCreateAccount else s.loginWelcomeBack, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            email, { email = it }, label = { Text(s.email) }, singleLine = true, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Lucide.Mail, null) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        OutlinedTextField(
            password, { password = it }, label = { Text(s.passwordHint) }, singleLine = true, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Lucide.Lock, null) },
            trailingIcon = { IconButton(onClick = { showPw = !showPw }) { Icon(if (showPw) Lucide.EyeOff else Lucide.Eye, s.showPassword) } },
            visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
        )
        model.authError?.let { Text(s.errorText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Button(onClick = { model.authenticate(email, password, register) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
            Text(if (register) s.register else s.signIn)
        }
        if (!register && model.passwordResetAvailable) TextButton(onClick = { forgot = true }) { Text(s.forgotLink) }
        TextButton(onClick = { register = !register }) { Text(if (register) s.haveAccount else s.newHere) }
    }
}
