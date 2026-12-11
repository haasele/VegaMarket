# iOS-App (Gerüst, ungetestet)

Dieses Gerüst wurde auf einem Linux-Rechner vorbereitet und **nicht gebaut** (Kotlin/Native für iOS braucht einen Mac mit Xcode).
Es ist als Ausgangspunkt gedacht; beim ersten Bauen können Compiler-Fehler auftreten (vor allem in `composeApp/src/iosMain/.../Platform.ios.kt`, der Keychain-Anbindung).

## Bauen (auf dem Mac)
1. Xcode (aktuell) und JDK 17+ installieren, `brew install xcodegen`.
2. In `iosApp/project.yml` `API_BASE_URL` auf die echte **HTTPS**-Adresse setzen und ggf. das Team für die Signierung in Xcode wählen.
3. `cd iosApp && xcodegen && open VeganMarket.xcodeproj`, Ziel „VeganMarket“ auf Simulator oder Gerät starten.
   Ein Build-Schritt ruft `./gradlew :composeApp:embedAndSignAppleFrameworkForXcode` auf und bindet das Kotlin-Framework `ComposeApp` ein.
4. Gradle-Konfiguration zur Kontrolle auch ohne Mac: `./gradlew :composeApp:tasks -PenableIos=true` (iOS-Ziele werden dabei nur konfiguriert, nicht kompiliert).

## Sicherheit
- App Transport Security ist auf Standard (nur HTTPS), ohne Ausnahmen. Ohne gültige HTTPS-Adresse ist die App absichtlich unbenutzbar.
- Das Anmelde-Token liegt im Schlüsselbund (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`), alle anderen Einstellungen in UserDefaults.
- App-Store-Pflichten: Datenschutzerklärung, Konto-Löschung in der App (vorhanden: Einstellungen → Konto löschen).
