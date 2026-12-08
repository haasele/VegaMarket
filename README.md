# Prospekt-Kompass

Aggregiert Supermarkt-Prospekte (EDEKA, REWE, Kaufland, PENNY, Lidl, Netto, ALDI) und stuft jedes Angebot als
**vegan / vegetarisch / tierisch / unklar / Non-Food** ein. Gäste können browsen und Modi nutzen; mit Login werden
Einstellungen, Favoriten und Einkaufsliste gespeichert.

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

## Produktdatenbank und KI-Prüfung
Jedes Angebot wird in einer eigenen Produktdatenbank (SQLite, Tabellen `product`, `product_name`, `product_image`, `product_price`,
`verification_run`) zusammengeführt: EAN bzw. normalisierter Name → ein Produkt; ähnliche Namen werden als Aliase gesammelt,
Preise je Händler/Woche als Historie, Foto/Zutaten/Einstufung mit Prüfstatus (`UNVERIFIED | VERIFIED | DISPUTED | REJECTED`).
`GET /api/products/{id}` liefert alles inkl. Belegen und Preisverlauf.

Eine KI (Claude + Websuche, `ClaudeProductVerifier`) prüft Produkte im Hintergrund (Standard 20/Stunde, `VERIFY_PER_HOUR`):
Hersteller-/Händlerseiten, Zutatenliste, Foto (Bildvergleich). Die Aussagen der KI gelten erst als geprüft, wenn ihre
wörtlichen Zitate **automatisch auf den genannten Seiten wiedergefunden** werden (`EvidenceChecker`, nur https, kein SSRF).
`VerificationPolicy` entscheidet deterministisch: Widerspruch ohne Beleg → "unklar" (nie vegan); Lockerung nur mit Beleg und
Sicherheit ≥ 0,9; geprüfte Daten werden nie von ungeprüften überschrieben. Jeder Lauf wird protokolliert.
Voraussetzung: `ANTHROPIC_API_KEY` (oder `ant auth login`); `VERIFY=off` schaltet ab, `VERIFY_MODEL` wählt das Modell.
**Kosten:** je Produkt ein Modellaufruf mit Websuche – bei 20/h sind das 480 Produkte/Tag; Rate vorher bewusst wählen.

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
