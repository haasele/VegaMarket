# VeganMarket

Aggregiert Supermarkt-Prospekte (EDEKA, REWE, Kaufland, PENNY, Lidl, Netto, ALDI) und stuft jedes Angebot als
**vegan / vegetarisch / tierisch / unklar / Non-Food** ein. Gäste können browsen und Modi nutzen; mit Login werden
Einstellungen, Favoriten und Einkaufsliste gespeichert.

> Namenskonvention: Paket/Namespace `dev.haasele.veganmarket`, Datenbankdatei `veganmarket.db` (eine vorhandene `prospekt-kompass.db` wird beim
> Start automatisch umbenannt), Desktop-Einstellungen `veganmarket` (alte werden einmalig übernommen). Hinweis: Durch den neuen JWT-Aussteller
> müssen sich angemeldete Nutzer einmal neu anmelden.

## Module
- `shared`      – Kotlin Multiplatform: Datenmodelle, **DietClassifier**, **ModeFilter** (reines Kotlin, getestet)
- `server`      – Ktor + SQLite (Exposed), JWT-Login, Provider-Schnittstelle für Prospektdaten
- `composeApp`  – Compose Multiplatform UI (Web/wasmJs + Desktop)

## Starten
```bash
gradle wrapper                         # einmalig, erzeugt ./gradlew
./gradlew :shared:jvmTest :server:test # Tests
./gradlew :server:run                  # API auf :8081 (Demo-Daten)
./gradlew :composeApp:wasmJsBrowserDevelopmentRun   # Web-UI auf :8080
./gradlew :composeApp:run              # Desktop
```
Umgebungsvariablen Server: `PORT`, `DB_URL`, `JWT_SECRET` (in Produktion zwingend setzen), `CORS_ORIGINS`.

## Produktfotos (lokaler Open-Food-Facts-Katalog)
```bash
gradle :server:importOff                 # lädt den OFF-Dump (~1,5 GB), behält deutsche Produkte mit Foto -> off-catalog.db (~60 MB)
OFF_DB=off-catalog.db gradle :server:run # Server nutzt den lokalen Katalog (offline, kein Rate-Limit)
```
Ohne Katalog fällt der Server auf die Online-API von Open Food Facts zurück (langsam, gedrosselt, gelegentlich gesperrt);
`IMAGE_LOOKUP=off` schaltet die Bildsuche ab. Daten: Open Food Facts (ODbL), Fotos CC-BY-SA – die App nennt die Quelle.
Regelmäßig neu importieren (z. B. wöchentlich per Cron). Fotos werden weiterhin von images.openfoodfacts.org geladen.

## EAN-Zuordnung und Zutatenlisten
Liefert eine Quelle einen Barcode (`RawOffer.ean`; EAN-13/8, UPC-A, Prüfziffer wird kontrolliert), wird das Angebot **exakt**
dem Katalogprodukt zugeordnet: Foto, Zutatenliste und die Zutatenanalyse (vegan/vegetarisch) kommen dann von dort.
Ohne EAN bleibt es bei der Titelsuche (nur Foto, markiert als "kann abweichen"; nie Zutaten).

Regeln (`IngredientEvidence`, getestet): Negative Belege (enthält Tierisches) gelten immer; ein positives "vegan" nur bei als
vollständig markierter Zutatenliste (Open-Food-Facts-Status `ingredients-completed`); Widersprüche zwischen Titel und Zutaten
ergeben "unklar", nie "vegan". Grenzen: Open Food Facts ist Community-gepflegt (ohne Gewähr); nur ca. 30 % der deutschen
Produkte haben dort eine Zutatenliste; viele Listen sind englisch oder lückenhaft. Herstellerverifizierte Daten gibt es nur
über GS1/GDSN-Datenpools (kostenpflichtig, B2B) – nicht eingebunden.

## Produktdatenbank und Gegenprüfung
Jedes Angebot wird in einer eigenen Produktdatenbank (SQLite, Tabellen `product`, `product_name`, `product_image`, `product_price`,
`verification_run`) zusammengeführt: EAN bzw. normalisierter Name → ein Produkt; ähnliche Namen werden als Aliase gesammelt,
Preise je Händler/Woche als Historie, Foto/Zutaten/Einstufung mit Prüfstatus (`UNVERIFIED | VERIFIED | DISPUTED | REJECTED`).
`GET /api/products/{id}` liefert alles inkl. Belegen und Preisverlauf.

**Stufe 1 – Gegenprüfung ohne KI (kostenlos, offline):** Der Katalog enthält die Siegel-Angaben (`labels_tags`). "Vegan" gilt als
gegengeprüft, wenn ein unabhängiges **Vegan-Siegel** (V-Label/EVU, Vegan Society/Veganblume, EVE, Vegan-Society-Logo …) UND die
Analyse der als vollständig markierten Zutatenliste übereinstimmen (ca. 7.700 Produkte im deutschen Katalog). Die bloße
Herstellerangabe "vegan" zählt nicht als Beleg; widerspricht ein Siegel/eine Angabe den Zutaten, wird das Produkt "unklar".
Eigene Vegan-Datenbanken mit offener API gibt es kaum (V-Label/Veganblume: keine öffentliche Produkt-API; Barnivore: nur Alkohol,
keine offizielle API) – deshalb dienen die Siegel-Angaben aus Open Food Facts als Quelle.

**Stufe 2 – KI-Prüfung für den Rest (OpenAI-kompatibel):** Ein Modell mit Tool-Calling (z. B. DeepSeek) prüft Produkte im
Hintergrund. Websuche und Seitenabruf führt der Server als Werkzeuge selbst aus (`web_search`, `fetch_page`). Aussagen gelten erst
als geprüft, wenn die wörtlichen Zitate **automatisch auf den Seiten wiedergefunden** werden (`EvidenceChecker`, nur https, kein SSRF).
`VerificationPolicy` entscheidet deterministisch: Widerspruch ohne Beleg → "unklar" (nie vegan); Lockerung nur mit Beleg und
Sicherheit ≥ 0,9; geprüfte Daten werden nie von ungeprüften überschrieben. Jeder Lauf wird protokolliert.

```bash
export VERIFY_BASE_URL=https://api.deepseek.com   # jeder OpenAI-kompatible Endpunkt (…/chat/completions wird angehängt)
export VERIFY_API_KEY=sk-...                       # alternativ OPENAI_API_KEY / OPENAI_BASE_URL
export VERIFY_MODEL=<Modellname laut Anbieter>     # muss Function/Tool-Calling können
export SEARXNG_URL=http://localhost:8888           # eigene SearXNG-Instanz (JSON-Format aktivieren) – oder BRAVE_API_KEY=...
export VERIFY_PER_HOUR=60                          # Standard 20; VERIFY_VISION=on schickt das Foto mit (nur Vision-Modelle); VERIFY=off schaltet ab
```
Ohne vollständige Konfiguration läuft die KI-Stufe nicht (der Server meldet beim Start, was fehlt).

## Willkommens-Tour, Einstellungen, Sprachen
- **Tour (Erststart):** Seite 1 Anmelden/Registrieren oder als Gast fortfahren (mit Hinweis: Gast = nur auf diesem Gerät, Konto = auf allen Geräten
  synchronisiert); Seite 2 die Frage "Alles / Vegetarisch / Vegan" (bei Vegan optional "nur sicher Veganes" = strenger Modus).
  Wer sich mit einem bestehenden Konto anmeldet, sieht die Tour nicht erneut (`UserSettings.onboarded`).
- **Einstellungen** (Zahnrad in der Kopfzeile): Konto, Ernährungsweise (4 Modi), unklare Angebote, Händler, Sprache, Tour erneut zeigen.
  Gäste speichern lokal (localStorage/Preferences), Konten auf dem Server.
- **Sprachen:** Englisch ist Standard und Rückfall; Deutsch, wenn das Gerät Deutsch meldet (`de`, `de-AT` …) oder manuell gewählt.
  Alle Texte stehen in `Strings.kt` (der Compiler erzwingt Vollständigkeit je Sprache). Begründungen und Fehler kommen vom Server als
  sprachneutrale Schlüssel (`Reasons`, `ErrorResponse.code`) und werden erst in der App übersetzt; die KI schreibt Begründungen auf Englisch.

## Admin-Panel und Melde-System
**Admin-Panel** unter `/admin` (eigene Seite des Servers, Anmeldung mit dem normalen Konto). Admin ist nur, wessen E-Mail in
`ADMIN_EMAILS` steht (kommagetrennt) – nie per Datenbankfeld oder Anfrage; ohne die Variable ist das Panel gesperrt.
**Wichtig:** Das Konto muss vor dem Start der Öffentlichkeit registriert sein (E-Mail-Adressen werden nicht bestätigt, sonst könnte
jemand die Admin-Adresse zuerst registrieren). Das Panel kann: Produkte anlegen, bearbeiten (Name, Marke, EAN, Kategorie), archivieren
(ausgeblendet, Daten bleiben), löschen (endgültig; EAN/Namen werden gesperrt, damit der nächste Prospekt sie nicht neu anlegt),
Einstufung und Zutaten setzen und als geprüft markieren, Bilder hinzufügen/als Hauptbild setzen/ablehnen, Namen und ähnliche Namen
pflegen, Preise korrigieren (korrigierte Preise sind gesperrt und werden vom Prospekt nicht überschrieben), die KI-Prüfung starten
**Duplikate zusammenführen** (der geöffnete Eintrag ist das Duplikat und wird in ein gewähltes Produkt überführt; das Panel schlägt
ähnliche Produkte vor) und alles im Protokoll nachlesen. Ein vom Admin gesetzter Name ersetzt den Prospekt-Titel in der Anzeige.
Sicherheit: strenge CSP (nur eigene Skripte), Inhalte werden nur als Text gerendert (kein HTML aus Nutzer-Freitext), alle Änderungen
werden protokolliert (`admin_audit`).

**Zusammenführen:** Namen/Schreibweisen, Bilder, Preise, Meldungen, Prüfläufe und EANs wandern ins Ziel, das Duplikat wird gelöscht. Künftige
Prospekt-Angebote des Duplikats (Name oder EAN, auch eine zweite EAN) landen beim Ziel, es entsteht kein neues Duplikat. Das Ziel behält
seine Werte und füllt Lücken; bei Einstufung/Zutaten schlägt Geprüftes Ungeprüftes, bei ungeprüftem Widerspruch gewinnt die strengere
Einstufung und das Ergebnis gilt als strittig. Vorschläge ignorieren Produkte mit verschiedenen EANs (verschiedene Artikel).

**Melden:** In der Produktansicht der App gibt es "Problem melden" (nur angemeldet, damit jede Person einmal zählt). Vorlagen:
Name/Beschreibung falsch, Einstufung falsch (mit Vorschlag vegan/vegetarisch/tierisch), Preis falsch (richtiger Preis und/oder Text),
Bild falsch, Zutaten falsch, Sonstiges. Dieselbe Person kann denselben Typ nur einmal melden (erneutes Melden aktualisiert),
höchstens 30 Meldungen pro Tag. Ab `REPORT_THRESHOLD` (Standard 3) **verschiedenen** Personen mit offener Meldung erscheint das Produkt in der
Admin-Warteschlange (Reiter "Meldungen"), mit "Vorschlag übernehmen"-Knöpfen für Einstufung und Preis; "Alle erledigen/ablehnen"
schließt die Meldungen ab, danach zählen neue Meldungen von vorn. Meldende erscheinen im Panel nur maskiert (`a***@mail.de`).

## Betrieb im Internet
Details und Sicherheitsbefunde: [SECURITY.md](SECURITY.md). Kurzfassung:
```bash
./gradlew :server:installDist :composeApp:wasmJsBrowserDistribution     # Server + Web-App bauen (Gradle-Wrapper mit SHA-256)
export JWT_SECRET=$(openssl rand -base64 48) TRUST_PROXY=true ADMIN_EMAILS=du@example.com ADMIN_INITIAL_PASSWORD='…'
export WEB_DIR=composeApp/build/dist/wasmJs/productionExecutable        # Web-App wird von derselben Adresse wie die API ausgeliefert
server/build/install/server/bin/server                                   # lauscht auf :8081, TLS über Reverse-Proxy (deploy/Caddyfile)
```
Der Server startet im Produktionsmodus **nur** mit sicherem `JWT_SECRET` (≥ 32 Zeichen); `DEV_MODE=true` erlaubt lokale Entwicklung.
Mit Docker: `deploy/` (Dockerfile, docker-compose mit Caddy, `.env.example`) – nicht getestet. Konfigurationsvariablen:
`PORT, HOST, DB_URL, JWT_SECRET, ADMIN_EMAILS, ADMIN_INITIAL_PASSWORD, ADMIN_RESET_2FA, REPORT_THRESHOLD, CORS_ORIGINS, TRUST_PROXY, HSTS, WEB_DIR, DEV_MODE, PUBLIC_URL, SMTP_*, CACHE_URL, CACHE_PASSWORD, S3_*, MEDIA_PUBLIC_URL,
OFF_DB, IMAGE_LOOKUP, VERIFY_*`. Plattformen: **Web** (fertig), **Desktop** (kompiliert), **Android** und **iOS**: siehe unten.

## Anmeldung: 2FA, Passwort vergessen, Wiederherstellung

- **2FA (TOTP)** kann jedes Konto in den Einstellungen einschalten (QR-Code oder Schlüssel in Aegis/2FAS/Google Authenticator/Bitwarden …). Bei der Einrichtung gibt es **10 Wiederherstellungsschlüssel** (einmalig sichtbar, je einmal gültig).
- **Admin-Konten müssen 2FA haben:** Die Admin-API (und das Panel) funktioniert nur mit einer mit 2. Faktor bestätigten Anmeldung der letzten 12 Stunden. Beim ersten Login führt das Panel durch die Einrichtung.
- **Normale Nutzer:** „Passwort vergessen?“ schickt einen Link (30 Minuten, einmalig) per E-Mail; dafür `SMTP_HOST`, `SMTP_FROM` (+ `SMTP_PORT`, `SMTP_SECURITY=starttls|ssl|none`, `SMTP_USER`, `SMTP_PASSWORD`) und `PUBLIC_URL` setzen. Ohne SMTP ist die Funktion aus. Die E-Mail allein umgeht eine eingeschaltete 2FA nicht.
- **Admins** setzen ihr Passwort **nicht** per E-Mail zurück, sondern im Panel mit „Wiederherstellungsschlüssel nutzen“ (je Schlüssel einmal; danach mit Passwort + Code oder einem weiteren Schlüssel anmelden). Auch ein verlorenes Gerät lässt sich mit einem Schlüssel überbrücken.
- **Notfall (alle Schlüssel weg):** Wer den Server betreibt, startet ihn einmal mit `ADMIN_RESET_2FA=admin@…`, meldet sich an, richtet 2FA neu ein und entfernt die Variable.
- Das TOTP-Geheimnis liegt verschlüsselt in der Datenbank; der Schlüssel wird aus `JWT_SECRET` abgeleitet – **`JWT_SECRET` zu ändern macht alle 2FA-Einrichtungen unbrauchbar**.

## Zentraler Bildspeicher (MinIO/S3)

Mit `S3_ENDPOINT`, `S3_BUCKET`, `S3_ACCESS_KEY`, `S3_SECRET_KEY` und `MEDIA_PUBLIC_URL` kopiert der Server jedes Produktfoto **einmal** (gedrosselt, SSRF-geschützt, nur echte Rasterbilder bis 5 MB) von der Quelle in den eigenen Speicher und liefert Nutzern **nur noch die Adresse dieses Speichers** aus – Open Food Facts wird weder von den Nutzern noch mehrfach angefragt. Noch nicht kopierte Fotos erscheinen erst nach dem Spiegeln (Sekunden bis Minuten). Admin-Uploads landen ebenfalls dort. Im `deploy/`-Stack liefert Caddy `/files/…` direkt aus MinIO (nur Lesen). Jeder S3-kompatible Speicher funktioniert (der Client ist ein eigener, gegen die AWS-Testwerte geprüfter SigV4-Client).

## Android
Android wird automatisch mitgebaut, sobald ein Android-SDK gefunden wird (`ANDROID_HOME`/`ANDROID_SDK_ROOT` oder `sdk.dir` in `local.properties`);
ohne SDK (z. B. im Docker-Build) wird Android übersprungen. SDK-Pakete: `platforms;android-35`, `build-tools;35.0.0`. `NO_ANDROID=1` schaltet es ab.
```bash
./gradlew :composeApp:assembleDebug        # Debug-APK; spricht den Server auf dem Entwicklungsrechner an (Emulator: http://10.0.2.2:8081)
./gradlew :composeApp:assembleRelease -PapiBaseUrl=https://veganmarket.example.com   # Store-Build; bricht ohne HTTPS-Adresse ab
# Signieren (Schlüssel nie im Repo): VM_KEYSTORE=/pfad/release.jks VM_KEYSTORE_PASSWORD=… VM_KEY_ALIAS=… VM_KEY_PASSWORD=…  (Play: besser `bundleRelease`)
```
`minSdk 26`, `targetSdk 35`, Paket `dev.haasele.veganmarket`. Das Anmelde-Token liegt verschlüsselt im Android Keystore, Backup/Geräte-Transfer sind aus,
Klartext-HTTP ist nur in Debug-Builds und nur zu `10.0.2.2`/`localhost` erlaubt. Für den Play Store fehlen noch: eigener Signaturschlüssel, Store-Eintrag mit
Datenschutzerklärung, ggf. R8-Verkleinerung (derzeit aus). **Nicht getestet:** Start auf einem Gerät/Emulator (hier steht kein Emulator zur Verfügung); gebaut,
statisch geprüft (Manifest, Berechtigungen, Signatur) und mit Web/Desktop zusammen kompiliert wurde es.

## iOS
Gerüst in `iosApp/` (XcodeGen-Spezifikation, SwiftUI-Einstieg) und `composeApp/src/iosMain/` (Compose-Einstieg, Keychain-Token); die iOS-Ziele sind in Gradle
nur auf einem Mac aktiv. **Nicht gebaut/getestet** (Kotlin/Native-iOS braucht Xcode) – Anleitung und Hinweise: [iosApp/README.md](iosApp/README.md).
In-App-Kontolöschung (App-Store-Pflicht) ist vorhanden (Einstellungen → Konto löschen).

## Die Modi
| Modus | Zeigt | Besonderheit |
|---|---|---|
| Alle | alles mit Kennzeichnung | – |
| Vegetarisch | vegan + vegetarisch (Sicherheit ≥ 0,7) | Hinweis „N ausgeblendet“, optional „unklar“ |
| Vegan | vegan (Sicherheit ≥ 0,7) | Hinweis „N ausgeblendet“, optional „unklar“ |
| Nur vegan | nur sicher vegan (≥ 0,85) | Nicht-Veganes verlässt den Server nie; keine Zähler, keine Hinweise |

## Einstufung – ehrlich gesagt
Aus Prospekttiteln ist keine 100-%-Aussage möglich („Joghurt 500 g“). Jede Einstufung hat deshalb `confidence` und
`reason`; im Zweifel gilt „unklar“ bzw. „tierisch“, nie „vegan“. Nächster Schritt für echte Sicherheit:
EAN/Produktname -> Zutatenliste (z. B. Open Food Facts) und LLM-Fallback für Grenzfälle.

## Offene Punkte
- **Echte Datenquellen**: `DemoProvider` ersetzen (Aggregator + Händler-Scraper, siehe `OfferProvider`).
  Vorher AGB/robots.txt der Quellen prüfen.
- Prospekte sind regional (PLZ/Markt) – aktuell bundesweit.
- Bilder (Coil 3), Android/iOS-Targets, Postgres statt SQLite, Passwort-Reset/E-Mail-Bestätigung.
