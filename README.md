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
