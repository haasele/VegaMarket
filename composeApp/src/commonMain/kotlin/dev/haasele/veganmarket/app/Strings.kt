package dev.haasele.veganmarket.app

import androidx.compose.runtime.staticCompositionLocalOf
import dev.haasele.veganmarket.shared.Diet
import dev.haasele.veganmarket.shared.Lang
import dev.haasele.veganmarket.shared.ReportType
import dev.haasele.veganmarket.shared.ViewMode

fun stringsFor(lang: Lang): S = if (lang == Lang.DE) GermanStrings else EnglishStrings

val LocalStrings = staticCompositionLocalOf<S> { EnglishStrings }
val LocalLang = staticCompositionLocalOf { Lang.EN }

/** Ein Fehler in der Oberfläche, sprachneutral gehalten und erst bei der Anzeige übersetzt. */
class UiError(val kind: Kind, val code: String? = null, val detail: String? = null) {
    enum class Kind { LOAD_OFFERS, API, GENERIC }
}

/** Alle sichtbaren Texte. Jede Sprache muss alles implementieren (der Compiler erzwingt Vollständigkeit). */
interface S {
    // App
    val tagline: String
    val navOffers: String
    val navList: String
    val signIn: String
    val signOut: String
    val signInOrRegister: String
    val settings: String
    // Modi
    fun modeLabel(m: ViewMode): String
    // Suche / Filter
    val searchPlaceholder: String
    val clear: String
    fun hiddenOffers(n: Int): String
    val emptyTitle: String
    val emptyText: String
    val showUnclear: String
    // Diät-Labels
    fun dietLabel(d: Diet, probablyVegan: Boolean): String
    // Karten
    fun validUntil(isoDate: String): String
    fun date(isoDate: String): String
    fun money(cents: Int): String
    val listShort: String
    val verifiedDesc: String
    val addDesc: String
    val photoCredit: String
    val saveFavorite: String
    val removeFavorite: String
    // Detail
    val ingredients: String
    fun ingredientsSource(source: String?, ean: String?, complete: Boolean): String
    val noBarcode: String
    fun noIngredientsForBarcode(ean: String): String
    val photoMatchedByTitle: String
    val addToListLong: String
    val saved: String
    val save: String
    val dataQuality: String
    val chipClassification: String
    val chipIngredients: String
    val chipPhoto: String
    fun chipVerified(label: String): String
    fun chipDisputed(label: String): String
    fun chipRejected(label: String): String
    fun chipUnverified(label: String): String
    fun classificationConfirmedBy(by: String): String
    val quoteFound: String
    val quoteNotFound: String
    fun alsoKnownAs(names: String): String
    val priceHistory: String
    // Einkaufsliste
    val shopTitle: String
    val shopGuestText: String
    val shopNewEntry: String
    val shopEmptyTitle: String
    val shopEmptyText: String
    val delete: String
    // Login
    val loginWelcomeBack: String
    val loginCreateAccount: String
    val email: String
    val passwordHint: String
    val showPassword: String
    val haveAccount: String
    val newHere: String
    val register: String
    val cancel: String
    // Melden
    val reportAction: String
    val reportTitle: String
    val reportIntro: String
    fun reportType(t: ReportType): String
    fun reportTypeHint(t: ReportType): String
    val reportDietPrompt: String
    val reportPricePrompt: String
    val reportPriceHint: String
    val reportTextOptional: String
    val reportTextRequired: String
    val reportSend: String
    val reportThanks: String
    val reportUpdated: String
    val reportThanksNote: String
    val reportLoginNeeded: String
    // Fehler
    fun errorText(e: UiError): String
    // Willkommens-Tour
    val welcomeTitle: String
    val welcomeSubtitle: String
    val continueAsGuest: String
    val guestTitle: String
    val guestInfo: String
    val accountTitle: String
    val accountInfo: String
    val dietQuestionTitle: String
    val dietQuestionSubtitle: String
    val dietAllTitle: String
    val dietAllText: String
    val dietVegetarianTitle: String
    val dietVegetarianText: String
    val dietVeganTitle: String
    val dietVeganText: String
    val strictTitle: String
    val strictText: String
    val back: String
    val getStarted: String
    val next: String
    fun stepOf(i: Int, n: Int): String
    // Einstellungen
    val settingsTitle: String
    val settingsAccount: String
    val settingsGuestText: String
    fun settingsSignedInAs(email: String): String
    val settingsSyncedText: String
    val settingsDiet: String
    val settingsRetailers: String
    val settingsLanguage: String
    val langSystem: String
    val langEnglish: String
    val langGerman: String
    val replayTour: String
    val settingsAbout: String
    val aboutText: String
    val close: String
    // Konto-Verwaltung
    val changePassword: String
    val password: String
    val currentPassword: String
    val newPassword: String
    val logoutEverywhere: String
    val logoutEverywhereHint: String
    val deleteAccount: String
    val deleteAccountWarning: String
    val deleteAccountConfirm: String
    val passwordChanged: String
    val storesLabel: String
    val storesTitle: String
    val storesHint: String
    val storesSelectAll: String
    val storesClearAll: String
    val groupByStore: String
    val groupByStoreHint: String
    val showResults: String
    val viewList: String
    val viewCompact: String
    val viewTiles: String
    val exportList: String
    val exportTitle: String
    val exportCopy: String
    val exportCopied: String
    val exportSave: String
    val exportHeader: String
    val exportFile: String
    val sendToPhone: String
    val sendTitle: String
    val sendHint: String
    val sendCreate: String
    val sendNote: String
    val receiveList: String
    val receiveTitle: String
    val receiveHint: String
    val codeLabel: String
    val receiveButton: String
    val openProduct: String
    val clearDone: String
    val shopGuestNote: String
    val openMark: String
    val doneMark: String
    fun transferExpires(minutes: Int): String
    fun received(n: Int): String
    fun doneCount(done: Int, total: Int): String
    fun storesCount(n: Int): String
    fun exportSavedTo(where: String): String
    fun listTotal(cents: Int): String
    val mfaTitle: String
    val mfaIntro: String
    val mfaCodeLabel: String
    val mfaVerify: String
    val mfaBack: String
    val forgotLink: String
    val forgotTitle: String
    val forgotIntro: String
    val forgotSend: String
    val forgotSent: String
    val haveCode: String
    val resetTitle: String
    val resetCodeLabel: String
    val resetNewPassword: String
    val resetDo: String
    val resetDone: String
    val settingsSecurity: String
    val twoFactorTitle: String
    val twoFactorOffText: String
    val twoFactorRequiredAdmin: String
    val twoFactorEnable: String
    val twoFactorDisable: String
    val twoFactorNewKeys: String
    val setupScan: String
    val setupKey: String
    val setupCode: String
    val setupActivate: String
    val recoveryTitle: String
    val recoveryText: String
    val recoveryCopy: String
    val recoveryCopied: String
    val recoveryDone: String
    val disableTitle: String
    val disableText: String
    val newKeysTitle: String
    val newKeysText: String
    fun twoFactorOnText(left: Int): String
}

private fun errorCommon(e: UiError, de: Boolean): String? = when (e.code) {
    "invalid_code" -> if (de) "Code falsch" else "Wrong code"
    "invalid_reset_token" -> if (de) "Dieser Link oder Code ist ungültig oder abgelaufen" else "This link or code is invalid or has expired"
    "reset_unavailable" -> if (de) "Zurücksetzen per E-Mail ist auf diesem Server nicht eingerichtet" else "Password reset by email is not set up on this server"
    "invalid_mfa_token" -> if (de) "Bitte noch einmal mit Passwort anmelden" else "Please sign in again with your password"
    "mfa_already_enabled" -> if (de) "2FA ist schon eingeschaltet" else "2FA is already on"
    "mfa_setup_missing" -> if (de) "Bitte die Einrichtung neu starten" else "Please start the setup again"
    "mfa_required_for_admin" -> if (de) "Für Administratoren lässt sich 2FA nicht ausschalten" else "2FA cannot be turned off for administrators"
    "transfer_not_found" -> if (de) "Code ungültig oder abgelaufen" else "Code invalid or expired"
    "invalid_list" -> if (de) "Diese Liste kann nicht übertragen werden (leer oder zu groß)" else "This list can't be sent (empty or too large)"
    "invalid_email" -> if (de) "Ungültige E-Mail-Adresse" else "Invalid email address"
    "password_short" -> if (de) "Das Passwort muss mindestens 8 Zeichen lang sein" else "The password must be at least 8 characters"
    "email_taken" -> if (de) "Diese E-Mail ist bereits registriert" else "This email is already registered"
    "bad_credentials" -> if (de) "E-Mail oder Passwort falsch" else "Wrong email or password"
    "invalid_text" -> if (de) "Ungültiger Text" else "Invalid text"
    "product_not_found" -> if (de) "Produkt nicht gefunden" else "Product not found"
    "diet_required" -> if (de) "Bitte wähle, was stimmt" else "Please choose what is correct"
    "price_required" -> if (de) "Bitte gib den richtigen Preis oder eine Beschreibung an" else "Please enter the correct price or a description"
    "price_invalid" -> if (de) "Ungültiger Preis" else "Invalid price"
    "text_required" -> if (de) "Bitte beschreibe kurz, was nicht stimmt" else "Please describe briefly what is wrong"
    "text_too_long" -> if (de) "Der Text ist zu lang (max. 500 Zeichen)" else "The text is too long (max. 500 characters)"
    "rate_limited" -> if (de) "Zu viele Meldungen heute – bitte morgen wieder" else "Too many reports today – please try again tomorrow"
    "too_many_requests" -> if (de) "Zu viele Versuche – bitte warte ein paar Minuten" else "Too many attempts – please wait a few minutes"
    "password_long" -> if (de) "Das Passwort ist zu lang (höchstens 72 Bytes)" else "The password is too long (at most 72 bytes)"
    "limit_reached" -> if (de) "Obergrenze erreicht" else "Limit reached"
    "payload_too_large" -> if (de) "Die Eingabe ist zu groß" else "The input is too large"
    "bad_request" -> if (de) "Ungültige Anfrage" else "Invalid request"
    "unauthorized" -> if (de) "Bitte melde dich erneut an" else "Please sign in again"
    "internal" -> if (de) "Interner Fehler – bitte später erneut versuchen" else "Internal error – please try again later"
    else -> null
}

object EnglishStrings : S {
    override val tagline = "Fresh deals – honestly classified"
    override val navOffers = "Deals"
    override val navList = "Shopping list"
    override val signIn = "Sign in"
    override val signOut = "Sign out"
    override val signInOrRegister = "Sign in / Register"
    override val settings = "Settings"
    override fun modeLabel(m: ViewMode) = when (m) {
        ViewMode.ALL -> "All"; ViewMode.VEGETARIAN -> "Vegetarian"; ViewMode.VEGAN -> "Vegan"; ViewMode.VEGAN_ONLY -> "Vegan only"
    }
    override val searchPlaceholder = "Search, e.g. oat, tofu …"
    override val clear = "Clear"
    override fun hiddenOffers(n: Int) = if (n == 1) "1 deal hidden" else "$n deals hidden"
    override val emptyTitle = "Nothing found"
    override val emptyText = "Try another mode, other stores or a different search term."
    override val showUnclear = "Also show unclear deals"
    override fun dietLabel(d: Diet, probablyVegan: Boolean) = when (d) {
        Diet.VEGAN -> if (probablyVegan) "probably vegan" else "vegan"
        Diet.VEGETARIAN -> "vegetarian"; Diet.ANIMAL -> "animal-based"; Diet.UNKNOWN -> "unclear"; Diet.NON_FOOD -> "non-food"
    }
    override fun validUntil(isoDate: String) = "valid until ${date(isoDate)}"
    override fun date(isoDate: String): String {
        val p = isoDate.split('-'); if (p.size != 3) return isoDate
        val m = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec").getOrNull((p[1].toIntOrNull() ?: 0) - 1) ?: return isoDate
        return "$m ${p[2].toIntOrNull() ?: p[2]}"
    }
    override fun money(cents: Int) = "€${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
    override val listShort = "List"
    override val verifiedDesc = "verified"
    override val addDesc = "Add"
    override val photoCredit = "Photo: Open Food Facts"
    override val saveFavorite = "Save"
    override val removeFavorite = "Remove from favorites"
    override val ingredients = "Ingredients"
    override fun ingredientsSource(source: String?, ean: String?, complete: Boolean) =
        "Source: ${source ?: "product catalog"} (community-maintained, no guarantee) · matched exactly via barcode $ean" +
            if (complete) " · ingredient list marked as complete." else " · ingredient list not marked as complete – please check the package."
    override val noBarcode = "This deal has no barcode, so there is no verified ingredient list."
    override fun noIngredientsForBarcode(ean: String) = "The product catalog has no ingredient list for barcode $ean."
    override val photoMatchedByTitle = "The photo was matched automatically by title and may differ."
    override val addToListLong = "Add to list"
    override val saved = "Saved"
    override val save = "Save"
    override val dataQuality = "Data quality"
    override val chipClassification = "Classification"
    override val chipIngredients = "Ingredients"
    override val chipPhoto = "Photo"
    override fun chipVerified(label: String) = "$label verified"
    override fun chipDisputed(label: String) = "$label disputed"
    override fun chipRejected(label: String) = "$label rejected"
    override fun chipUnverified(label: String) = "$label unverified"
    override fun classificationConfirmedBy(by: String) = "Classification confirmed by: $by"
    override val quoteFound = "Quote found on the page"
    override val quoteNotFound = "Quote not found on the page"
    override fun alsoKnownAs(names: String) = "Also known as: $names"
    override val priceHistory = "Price history"
    override val shopTitle = "Your shopping list"
    override val shopGuestText = "The shopping list, favorites and synced settings need an account."
    override val shopNewEntry = "New item …"
    override val shopEmptyTitle = "Nothing here yet"
    override val shopEmptyText = "Add something above or tap “List” on a deal."
    override val delete = "Delete"
    override val loginWelcomeBack = "Welcome back"
    override val loginCreateAccount = "Create account"
    override val email = "Email"
    override val passwordHint = "Password (min. 8 characters)"
    override val showPassword = "Show password"
    override val haveAccount = "Already have an account? Sign in"
    override val newHere = "New here? Create an account"
    override val register = "Register"
    override val cancel = "Cancel"
    override val reportAction = "Report an issue"
    override val reportTitle = "What is wrong?"
    override val reportIntro = "If several people report a product, it is reviewed by our team."
    override fun reportType(t: ReportType) = when (t) {
        ReportType.WRONG_NAME -> "Name or description is wrong"; ReportType.WRONG_CATEGORY -> "Wrong classification (vegan / not vegan)"
        ReportType.WRONG_PRICE -> "Price is wrong"; ReportType.WRONG_IMAGE -> "Image is wrong"
        ReportType.WRONG_INGREDIENTS -> "Ingredient list is wrong"; ReportType.OTHER -> "Something else"
    }
    override fun reportTypeHint(t: ReportType) = when (t) {
        ReportType.WRONG_NAME -> "What should it say?"; ReportType.WRONG_CATEGORY -> "Tell us what you know (e.g. package says “contains milk”)"
        ReportType.WRONG_PRICE -> "Where did you see the price? (optional)"; ReportType.WRONG_IMAGE -> "What does the image show instead? (optional)"
        ReportType.WRONG_INGREDIENTS -> "What does the package say?"; ReportType.OTHER -> "Describe the problem"
    }
    override val reportDietPrompt = "It should be:"
    override val reportPricePrompt = "Correct price in €"
    override val reportPriceHint = "or describe it below"
    override val reportTextOptional = "Details (optional)"
    override val reportTextRequired = "Details"
    override val reportSend = "Send report"
    override val reportThanks = "Thank you!"
    override val reportUpdated = "Your earlier report was updated."
    override val reportThanksNote = "Your report helps everyone get better data."
    override val reportLoginNeeded = "Sign in to report a problem – this way every person counts once."
    override fun errorText(e: UiError) = errorCommon(e, false) ?: when (e.kind) {
        UiError.Kind.LOAD_OFFERS -> "Could not load deals: ${e.detail}"
        else -> e.detail ?: "Something went wrong"
    }
    override val welcomeTitle = "Welcome to VeganMarket"
    override val welcomeSubtitle = "Supermarket deals, honestly sorted into vegan, vegetarian and animal-based."
    override val continueAsGuest = "Continue as guest"
    override val guestTitle = "Guest"
    override val guestInfo = "Your settings and lists are saved only on this device."
    override val accountTitle = "Account"
    override val accountInfo = "Everything is synced across all your devices."
    override val dietQuestionTitle = "What do you want to see?"
    override val dietQuestionSubtitle = "You can change this any time in the settings."
    override val dietAllTitle = "Everything"
    override val dietAllText = "Show all deals, clearly labelled."
    override val dietVegetarianTitle = "Vegetarian"
    override val dietVegetarianText = "Only vegetarian and vegan deals."
    override val dietVeganTitle = "Vegan"
    override val dietVeganText = "Only vegan deals, with a note on what is hidden."
    override val strictTitle = "Only what is certainly vegan"
    override val strictText = "Hides everything else without any hint. Anything unclear never appears."
    override val back = "Back"
    override val getStarted = "Get started"
    override val next = "Next"
    override fun stepOf(i: Int, n: Int) = "Step $i of $n"
    override val settingsTitle = "Settings"
    override val settingsAccount = "Account"
    override val settingsGuestText = "You are using the app as a guest. Settings and lists stay on this device only. With an account they sync across all your devices."
    override fun settingsSignedInAs(email: String) = "Signed in as $email"
    override val settingsSyncedText = "Your settings, favorites and shopping list are synced across all your devices."
    override val settingsDiet = "What do you want to see?"
    override val settingsRetailers = "Stores"
    override val settingsLanguage = "Language"
    override val langSystem = "Device language"
    override val langEnglish = "English"
    override val langGerman = "Deutsch"
    override val replayTour = "Show welcome tour again"
    override val settingsAbout = "About"
    override val aboutText = "Classifications come from product titles, ingredient lists (Open Food Facts) and vegan seals, and can be verified by an AI check with cited sources. They are guidance, not a guarantee – please check the package if in doubt."
    override val close = "Close"
    override val storesLabel = "Stores"
    override val storesTitle = "Which stores?"
    override val storesHint = "Tick as many as you like – the list shows deals from all ticked stores."
    override val storesSelectAll = "Select all"
    override val storesClearAll = "Clear"
    override val groupByStore = "Group by store"
    override val groupByStoreHint = "Deals are shown in one section per store instead of mixed together."
    override val showResults = "Show deals"
    override val viewList = "List"
    override val viewCompact = "Compact"
    override val viewTiles = "Tiles"
    override val exportList = "Export"
    override val exportTitle = "Export your list"
    override val exportCopy = "Copy text"
    override val exportCopied = "Copied to clipboard"
    override val exportSave = "Save as file"
    override val exportHeader = "VeganMarket shopping list"
    override val exportFile = "veganmarket-list.txt"
    override val sendToPhone = "Send to my phone"
    override val sendTitle = "Send to your phone"
    override val sendHint = "Open VeganMarket on your phone, go to the shopping list and choose “Receive list”. Then type this code:"
    override val sendCreate = "Create code"
    override val sendNote = "The list is kept on the server for 5 minutes and can be fetched once. No account needed."
    override val receiveList = "Receive list"
    override val receiveTitle = "Receive a list"
    override val receiveHint = "Enter the 6-digit code shown on the other device."
    override val codeLabel = "6-digit code"
    override val receiveButton = "Fetch list"
    override val openProduct = "Open product"
    override val clearDone = "Remove checked"
    override val shopGuestNote = "Saved on this device only. Sign in to sync across devices."
    override val openMark = "[ ]"
    override val doneMark = "[x]"
    override fun transferExpires(minutes: Int) = "Valid for $minutes minutes"
    override fun received(n: Int) = "$n items added to your list"
    override fun doneCount(done: Int, total: Int) = "$done of $total checked"
    override fun storesCount(n: Int) = if (n == 0) "Stores" else "Stores · $n"
    override fun exportSavedTo(where: String) = "Saved: $where"
    override fun listTotal(cents: Int) = "approx. ${money(cents)}"
    override val mfaTitle = "Two-step verification"
    override val mfaIntro = "Enter the 6-digit code from your authenticator app – or one of your recovery keys."
    override val mfaCodeLabel = "Code or recovery key"
    override val mfaVerify = "Verify"
    override val mfaBack = "Back"
    override val forgotLink = "Forgot password?"
    override val forgotTitle = "Reset your password"
    override val forgotIntro = "Enter your email address. If there is an account, we send a link and a code (valid for 30 minutes)."
    override val forgotSend = "Send link"
    override val forgotSent = "If this address has an account, an email is on its way."
    override val haveCode = "I have a code"
    override val resetTitle = "Choose a new password"
    override val resetCodeLabel = "Code from the email"
    override val resetNewPassword = "New password"
    override val resetDo = "Set password"
    override val resetDone = "Password changed. You can sign in now."
    override val settingsSecurity = "Security"
    override val twoFactorTitle = "Two-step verification (2FA)"
    override val twoFactorOffText = "Adds a code from an authenticator app to your sign-in."
    override val twoFactorRequiredAdmin = "Required for administrator accounts."
    override val twoFactorEnable = "Turn on"
    override val twoFactorDisable = "Turn off"
    override val twoFactorNewKeys = "New recovery keys"
    override val setupScan = "Scan this QR code with an authenticator app (Aegis, 2FAS, Google Authenticator, Bitwarden …) or enter the key by hand."
    override val setupKey = "Setup key"
    override val setupCode = "6-digit code"
    override val setupActivate = "Activate"
    override val recoveryTitle = "Your recovery keys"
    override val recoveryText = "Each key works once – use one if you lose your device. They are shown only now, so store them safely (password manager, printout)."
    override val recoveryCopy = "Copy all"
    override val recoveryCopied = "Copied"
    override val recoveryDone = "I stored them safely"
    override val disableTitle = "Turn off 2FA?"
    override val disableText = "Enter your password and a current code or recovery key."
    override val newKeysTitle = "Generate new recovery keys"
    override val newKeysText = "This replaces all existing keys. Enter your password and a current code."
    override fun twoFactorOnText(left: Int) = "On · $left recovery keys left"
    override val changePassword = "Change password"
    override val password = "Password"
    override val currentPassword = "Current password"
    override val newPassword = "New password (min. 8 characters)"
    override val logoutEverywhere = "Sign out on all devices"
    override val logoutEverywhereHint = "Ends every session, including this one."
    override val deleteAccount = "Delete account"
    override val deleteAccountWarning = "This permanently deletes your account, favorites, shopping list and reports. It cannot be undone."
    override val deleteAccountConfirm = "Delete permanently"
    override val passwordChanged = "Password changed. Other devices were signed out."
}

object GermanStrings : S {
    override val tagline = "Frische Angebote – ehrlich eingestuft"
    override val navOffers = "Angebote"
    override val navList = "Einkaufsliste"
    override val signIn = "Anmelden"
    override val signOut = "Abmelden"
    override val signInOrRegister = "Anmelden / Registrieren"
    override val settings = "Einstellungen"
    override fun modeLabel(m: ViewMode) = when (m) {
        ViewMode.ALL -> "Alle"; ViewMode.VEGETARIAN -> "Vegetarisch"; ViewMode.VEGAN -> "Vegan"; ViewMode.VEGAN_ONLY -> "Nur vegan"
    }
    override val searchPlaceholder = "Suchen, z. B. Hafer, Tofu …"
    override val clear = "Leeren"
    override fun hiddenOffers(n: Int) = if (n == 1) "1 Angebot ausgeblendet" else "$n Angebote ausgeblendet"
    override val emptyTitle = "Nichts gefunden"
    override val emptyText = "Probiere einen anderen Modus, andere Händler oder einen anderen Suchbegriff."
    override val showUnclear = "Auch unklare Angebote zeigen"
    override fun dietLabel(d: Diet, probablyVegan: Boolean) = when (d) {
        Diet.VEGAN -> if (probablyVegan) "wahrsch. vegan" else "vegan"
        Diet.VEGETARIAN -> "vegetarisch"; Diet.ANIMAL -> "tierisch"; Diet.UNKNOWN -> "unklar"; Diet.NON_FOOD -> "Non-Food"
    }
    override fun validUntil(isoDate: String) = "gültig bis ${date(isoDate)}"
    override fun date(isoDate: String): String {
        val p = isoDate.split('-'); if (p.size != 3) return isoDate
        return "${p[2].toIntOrNull() ?: p[2]}.${p[1].toIntOrNull() ?: p[1]}."
    }
    override fun money(cents: Int) = "${cents / 100},${(cents % 100).toString().padStart(2, '0')} €"
    override val listShort = "Liste"
    override val verifiedDesc = "geprüft"
    override val addDesc = "Hinzufügen"
    override val photoCredit = "Foto: Open Food Facts"
    override val saveFavorite = "Merken"
    override val removeFavorite = "Aus Favoriten entfernen"
    override val ingredients = "Zutaten"
    override fun ingredientsSource(source: String?, ean: String?, complete: Boolean) =
        "Quelle: ${source ?: "Produktkatalog"} (Community-gepflegt, ohne Gewähr) · exakt über Barcode $ean zugeordnet" +
            if (complete) " · Zutatenliste als vollständig markiert." else " · Zutatenliste nicht als vollständig markiert – bitte Packung prüfen."
    override val noBarcode = "Für dieses Angebot liegt kein Barcode vor, daher gibt es keine geprüfte Zutatenliste."
    override fun noIngredientsForBarcode(ean: String) = "Zum Barcode $ean ist keine Zutatenliste im Produktkatalog hinterlegt."
    override val photoMatchedByTitle = "Das Foto wurde automatisch über den Titel zugeordnet und kann abweichen."
    override val addToListLong = "Auf die Liste"
    override val saved = "Gemerkt"
    override val save = "Merken"
    override val dataQuality = "Datenqualität"
    override val chipClassification = "Einstufung"
    override val chipIngredients = "Zutaten"
    override val chipPhoto = "Foto"
    override fun chipVerified(label: String) = "$label geprüft"
    override fun chipDisputed(label: String) = "$label strittig"
    override fun chipRejected(label: String) = "$label abgelehnt"
    override fun chipUnverified(label: String) = "$label ungeprüft"
    override fun classificationConfirmedBy(by: String) = "Einstufung bestätigt durch: $by"
    override val quoteFound = "Zitat auf der Seite gefunden"
    override val quoteNotFound = "Zitat nicht auf der Seite gefunden"
    override fun alsoKnownAs(names: String) = "Auch bekannt als: $names"
    override val priceHistory = "Preisverlauf"
    override val shopTitle = "Deine Einkaufsliste"
    override val shopGuestText = "Einkaufsliste, Favoriten und synchronisierte Einstellungen gibt es mit Konto."
    override val shopNewEntry = "Neuer Eintrag …"
    override val shopEmptyTitle = "Noch leer"
    override val shopEmptyText = "Füge oben etwas hinzu oder tippe bei einem Angebot auf „Liste“."
    override val delete = "Löschen"
    override val loginWelcomeBack = "Willkommen zurück"
    override val loginCreateAccount = "Konto anlegen"
    override val email = "E-Mail"
    override val passwordHint = "Passwort (mind. 8 Zeichen)"
    override val showPassword = "Passwort anzeigen"
    override val haveAccount = "Schon ein Konto? Anmelden"
    override val newHere = "Neu hier? Konto anlegen"
    override val register = "Registrieren"
    override val cancel = "Abbrechen"
    override val reportAction = "Problem melden"
    override val reportTitle = "Was stimmt nicht?"
    override val reportIntro = "Wenn mehrere Personen ein Produkt melden, prüft unser Team es."
    override fun reportType(t: ReportType) = when (t) {
        ReportType.WRONG_NAME -> "Name oder Beschreibung falsch"; ReportType.WRONG_CATEGORY -> "Falsche Einstufung (vegan / nicht vegan)"
        ReportType.WRONG_PRICE -> "Preis falsch"; ReportType.WRONG_IMAGE -> "Bild falsch"
        ReportType.WRONG_INGREDIENTS -> "Zutatenliste falsch"; ReportType.OTHER -> "Etwas anderes"
    }
    override fun reportTypeHint(t: ReportType) = when (t) {
        ReportType.WRONG_NAME -> "Wie müsste es heißen?"; ReportType.WRONG_CATEGORY -> "Was weißt du? (z. B. Packung sagt „enthält Milch“)"
        ReportType.WRONG_PRICE -> "Wo hast du den Preis gesehen? (optional)"; ReportType.WRONG_IMAGE -> "Was zeigt das Bild stattdessen? (optional)"
        ReportType.WRONG_INGREDIENTS -> "Was steht auf der Packung?"; ReportType.OTHER -> "Beschreibe das Problem"
    }
    override val reportDietPrompt = "Richtig wäre:"
    override val reportPricePrompt = "Richtiger Preis in €"
    override val reportPriceHint = "oder unten beschreiben"
    override val reportTextOptional = "Details (optional)"
    override val reportTextRequired = "Details"
    override val reportSend = "Meldung senden"
    override val reportThanks = "Danke!"
    override val reportUpdated = "Deine frühere Meldung wurde aktualisiert."
    override val reportThanksNote = "Deine Meldung hilft, die Daten für alle zu verbessern."
    override val reportLoginNeeded = "Melde dich an, um ein Problem zu melden – so zählt jede Person nur einmal."
    override fun errorText(e: UiError) = errorCommon(e, true) ?: when (e.kind) {
        UiError.Kind.LOAD_OFFERS -> "Angebote konnten nicht geladen werden: ${e.detail}"
        else -> e.detail ?: "Etwas ist schiefgelaufen"
    }
    override val welcomeTitle = "Willkommen bei VeganMarket"
    override val welcomeSubtitle = "Supermarkt-Angebote, ehrlich sortiert in vegan, vegetarisch und tierisch."
    override val continueAsGuest = "Als Gast fortfahren"
    override val guestTitle = "Gast"
    override val guestInfo = "Deine Einstellungen und Listen werden nur auf diesem Gerät gespeichert."
    override val accountTitle = "Konto"
    override val accountInfo = "Alles wird auf all deinen Geräten synchronisiert."
    override val dietQuestionTitle = "Was möchtest du sehen?"
    override val dietQuestionSubtitle = "Du kannst das jederzeit in den Einstellungen ändern."
    override val dietAllTitle = "Alles"
    override val dietAllText = "Alle Angebote zeigen, klar gekennzeichnet."
    override val dietVegetarianTitle = "Vegetarisch"
    override val dietVegetarianText = "Nur vegetarische und vegane Angebote."
    override val dietVeganTitle = "Vegan"
    override val dietVeganText = "Nur vegane Angebote, mit Hinweis, was ausgeblendet wird."
    override val strictTitle = "Nur sicher Veganes"
    override val strictText = "Blendet alles andere ohne jeden Hinweis aus. Unklares erscheint nie."
    override val back = "Zurück"
    override val getStarted = "Los geht’s"
    override val next = "Weiter"
    override fun stepOf(i: Int, n: Int) = "Schritt $i von $n"
    override val settingsTitle = "Einstellungen"
    override val settingsAccount = "Konto"
    override val settingsGuestText = "Du nutzt die App als Gast. Einstellungen und Listen bleiben nur auf diesem Gerät. Mit einem Konto werden sie auf all deinen Geräten synchronisiert."
    override fun settingsSignedInAs(email: String) = "Angemeldet als $email"
    override val settingsSyncedText = "Einstellungen, Favoriten und Einkaufsliste werden auf all deinen Geräten synchronisiert."
    override val settingsDiet = "Was möchtest du sehen?"
    override val settingsRetailers = "Händler"
    override val settingsLanguage = "Sprache"
    override val langSystem = "Gerätesprache"
    override val langEnglish = "English"
    override val langGerman = "Deutsch"
    override val replayTour = "Willkommens-Tour erneut anzeigen"
    override val settingsAbout = "Über die App"
    override val aboutText = "Einstufungen stammen aus Produkttiteln, Zutatenlisten (Open Food Facts) und Vegan-Siegeln und können per KI-Prüfung mit Quellenbelegen verifiziert werden. Sie sind eine Orientierung, keine Garantie – im Zweifel bitte die Packung prüfen."
    override val close = "Schließen"
    override val storesLabel = "Händler"
    override val storesTitle = "Welche Händler?"
    override val storesHint = "Hake beliebig viele an – die Liste zeigt Angebote aller gewählten Händler."
    override val storesSelectAll = "Alle wählen"
    override val storesClearAll = "Zurücksetzen"
    override val groupByStore = "Nach Händler gruppieren"
    override val groupByStoreHint = "Angebote erscheinen je Händler in einem eigenen Abschnitt statt gemischt."
    override val showResults = "Angebote zeigen"
    override val viewList = "Liste"
    override val viewCompact = "Kompakt"
    override val viewTiles = "Kacheln"
    override val exportList = "Exportieren"
    override val exportTitle = "Liste exportieren"
    override val exportCopy = "Text kopieren"
    override val exportCopied = "In die Zwischenablage kopiert"
    override val exportSave = "Als Datei sichern"
    override val exportHeader = "VeganMarket Einkaufsliste"
    override val exportFile = "veganmarket-liste.txt"
    override val sendToPhone = "An mein Handy senden"
    override val sendTitle = "An dein Handy senden"
    override val sendHint = "Öffne VeganMarket auf deinem Handy, gehe zur Einkaufsliste und wähle „Liste empfangen“. Gib dort diesen Code ein:"
    override val sendCreate = "Code erzeugen"
    override val sendNote = "Die Liste liegt 5 Minuten auf dem Server und kann einmal abgeholt werden. Kein Konto nötig."
    override val receiveList = "Liste empfangen"
    override val receiveTitle = "Liste empfangen"
    override val receiveHint = "Gib den 6-stelligen Code ein, der auf dem anderen Gerät steht."
    override val codeLabel = "6-stelliger Code"
    override val receiveButton = "Liste abholen"
    override val openProduct = "Produkt öffnen"
    override val clearDone = "Erledigte entfernen"
    override val shopGuestNote = "Nur auf diesem Gerät gespeichert. Mit Konto auf allen Geräten."
    override val openMark = "[ ]"
    override val doneMark = "[x]"
    override fun transferExpires(minutes: Int) = "Gültig für $minutes Minuten"
    override fun received(n: Int) = "$n Einträge zur Liste hinzugefügt"
    override fun doneCount(done: Int, total: Int) = "$done von $total erledigt"
    override fun storesCount(n: Int) = if (n == 0) "Händler" else "Händler · $n"
    override fun exportSavedTo(where: String) = "Gespeichert: $where"
    override fun listTotal(cents: Int) = "ca. ${money(cents)}"
    override val mfaTitle = "Zwei-Schritt-Anmeldung"
    override val mfaIntro = "Gib den 6-stelligen Code deiner Authenticator-App ein – oder einen deiner Wiederherstellungsschlüssel."
    override val mfaCodeLabel = "Code oder Wiederherstellungsschlüssel"
    override val mfaVerify = "Bestätigen"
    override val mfaBack = "Zurück"
    override val forgotLink = "Passwort vergessen?"
    override val forgotTitle = "Passwort zurücksetzen"
    override val forgotIntro = "Gib deine E-Mail-Adresse ein. Gibt es ein Konto, schicken wir einen Link und einen Code (30 Minuten gültig)."
    override val forgotSend = "Link senden"
    override val forgotSent = "Wenn es zu dieser Adresse ein Konto gibt, ist eine E-Mail unterwegs."
    override val haveCode = "Ich habe einen Code"
    override val resetTitle = "Neues Passwort wählen"
    override val resetCodeLabel = "Code aus der E-Mail"
    override val resetNewPassword = "Neues Passwort"
    override val resetDo = "Passwort setzen"
    override val resetDone = "Passwort geändert. Du kannst dich jetzt anmelden."
    override val settingsSecurity = "Sicherheit"
    override val twoFactorTitle = "Zwei-Schritt-Anmeldung (2FA)"
    override val twoFactorOffText = "Fügt deiner Anmeldung einen Code aus einer Authenticator-App hinzu."
    override val twoFactorRequiredAdmin = "Für Administrator-Konten Pflicht."
    override val twoFactorEnable = "Einschalten"
    override val twoFactorDisable = "Ausschalten"
    override val twoFactorNewKeys = "Neue Wiederherstellungsschlüssel"
    override val setupScan = "Scanne den QR-Code mit einer Authenticator-App (Aegis, 2FAS, Google Authenticator, Bitwarden …) oder gib den Schlüssel von Hand ein."
    override val setupKey = "Einrichtungsschlüssel"
    override val setupCode = "6-stelliger Code"
    override val setupActivate = "Aktivieren"
    override val recoveryTitle = "Deine Wiederherstellungsschlüssel"
    override val recoveryText = "Jeder Schlüssel gilt einmal – nutze einen, wenn du dein Gerät verlierst. Sie werden nur jetzt angezeigt, bewahre sie sicher auf (Passwortmanager, Ausdruck)."
    override val recoveryCopy = "Alle kopieren"
    override val recoveryCopied = "Kopiert"
    override val recoveryDone = "Ich habe sie sicher gespeichert"
    override val disableTitle = "2FA ausschalten?"
    override val disableText = "Gib dein Passwort und einen aktuellen Code oder Wiederherstellungsschlüssel ein."
    override val newKeysTitle = "Neue Wiederherstellungsschlüssel erzeugen"
    override val newKeysText = "Das ersetzt alle bisherigen Schlüssel. Gib dein Passwort und einen aktuellen Code ein."
    override fun twoFactorOnText(left: Int) = "Aktiv · noch $left Wiederherstellungsschlüssel"
    override val changePassword = "Passwort ändern"
    override val password = "Passwort"
    override val currentPassword = "Aktuelles Passwort"
    override val newPassword = "Neues Passwort (mind. 8 Zeichen)"
    override val logoutEverywhere = "Auf allen Geräten abmelden"
    override val logoutEverywhereHint = "Beendet jede Sitzung, auch diese."
    override val deleteAccount = "Konto löschen"
    override val deleteAccountWarning = "Löscht dein Konto, Favoriten, Einkaufsliste und Meldungen endgültig. Das lässt sich nicht rückgängig machen."
    override val deleteAccountConfirm = "Endgültig löschen"
    override val passwordChanged = "Passwort geändert. Andere Geräte wurden abgemeldet."
}
