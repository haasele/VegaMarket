# Sicherheit – Prüfung und Betrieb

Stand der Prüfung: gesamter Code (Server, Admin-Panel, Compose-App, Build). Die Maßnahmen sind durch Tests abgedeckt (`SecurityTest`, `SecurityApiTest`, `AdminApiTest`).

## Befunde und Behebung

| # | Befund | Schwere | Behebung |
|---|---|---|---|
| 1 | Standard-JWT-Schlüssel `dev-only-secret-change-me` war nutzbar (Tokens fälschbar, Admin-Übernahme) | kritisch | Start wird verweigert, wenn `JWT_SECRET` fehlt oder < 32 Zeichen ist; nur mit `DEV_MODE=true` erlaubt |
| 2 | Admin-Adresse konnte von Fremden zuerst registriert werden (E-Mails sind unbestätigt) | kritisch | Admin-Adressen sind öffentlich nicht registrierbar (gleiche Antwort wie „vergeben“); Konto entsteht per `ADMIN_INITIAL_PASSWORD` beim Start |
| 3 | Kein Schutz gegen Brute-Force und bcrypt-CPU-DoS | hoch | Limits: Fehlversuche je IP und je E-Mail (zählen nur Fehlversuche, Sperre ohne Aussperren durch Erfolge), Registrierungen je IP, Passwortwechsel, allgemein je IP; bcrypt-Parallelität begrenzt |
| 4 | SSRF über KI-gelieferte URLs (DNS-Rebinding, IPv6-ULA, CGNAT, IP-Literale in Sonderschreibweise) | hoch | `SsrfGuard`: nur https/443, keine Zugangsdaten; Verbindung nur an öffentliche IPs, geprüft an der tatsächlich verwendeten Adresse (OkHttp-`Dns`); Weiterleitungen einzeln geprüft |
| 5 | Tokens 30 Tage gültig und nicht widerrufbar | hoch | 14 Tage, Audience, Token-Version je Konto: Passwortwechsel, „überall abmelden“ und Löschen machen alle Tokens sofort ungültig |
| 6 | Kein Löschen des Kontos, kein Passwortwechsel (DSGVO, App-Store-Pflicht) | hoch | `DELETE /api/me`, `POST /api/me/password`, `POST /api/me/logout-all` + Oberfläche |
| 7 | Prompt-Injection über abgerufene Webseiten in die KI-Prüfung | mittel | Seiteninhalte als „untrusted“ markiert, Modell angewiesen Anweisungen zu ignorieren; Aussagen gelten nur mit auf der Seite wiedergefundenem Zitat; Policy lässt nie stillschweigend „vegan“ zu (Restrisiko unten) |
| 8 | Benutzer-Erkennung über Antwortzeit beim Login | mittel | bcrypt-Vergleich auch bei unbekannter Adresse; identische Antworten |
| 9 | Passwörter > 72 Bytes wurden von bcrypt still abgeschnitten | mittel | Obergrenze 72 Bytes (Fehlercode `password_long`) |
| 10 | Keine Sicherheits-Header, kein HSTS | mittel | `nosniff`, `X-Frame-Options`, `Referrer-Policy`, `COOP`, `Permissions-Policy`, HSTS; strenge CSP für Web-App und Admin-Panel; `no-store` für Konto/Admin |
| 11 | Unbegrenzte Request-Größe, Header, langsame Anfragen | mittel | Body-Limit 128 KB (413), Netty-Limits für Header/Lesezeit |
| 12 | Kaputtes JSON führte zu HTTP 500 | niedrig | 400 mit Fehlercode, keine internen Details |
| 13 | Unbegrenzte Favoriten/Einkaufsliste/ID-Längen | niedrig | Obergrenzen (1000/500/100 Zeichen) |
| 14 | Datenbankdatei weltlesbar | niedrig | Rechte `600` beim Start |
| 15 | Source-Maps der Web-App öffentlich | niedrig | werden nicht ausgeliefert |
| 16 | Veraltete Abhängigkeiten | mittel | Ktor 3.1.3 → 3.6.2, Logback 1.5.18 → 1.5.38; Gradle-Wrapper mit SHA-256 und Yarn-Lockfile eingecheckt |

Bereits vorher in Ordnung: SQL-Zugriffe sind parametrisiert (Exposed, FTS-Suchbegriffe aus normalisierten Wörtern), Zugriffe auf Favoriten/Liste sind je Nutzer geprüft, Admin nur per Konfiguration, Admin-Oberfläche baut Inhalte per `textContent` (kein HTML aus Nutzertext), Meldende sind im Panel maskiert.

## Android
Release-APK geprüft: nicht debuggbar, nur `INTERNET`-Berechtigung, `usesCleartextTraffic=false`, `allowBackup=false` (inkl. Ausschluss aus Cloud-Backup/Geräte-Transfer),
Server-Adresse fest per Build (nur HTTPS, sonst bricht der Release-Build ab), Token im Android Keystore (AES-256). Debug-Builds erlauben Klartext nur für `10.0.2.2`/`localhost`.
Nicht getestet: Laufzeitverhalten auf einem Gerät; kein Zertifikats-Pinning (bewusst, Zertifikate werden automatisch erneuert); R8/Obfuskation aus.

## Restrisiken und bewusste Entscheidungen
- **KI-Prüfung**: Eine gezielt präparierte Webseite kann ein Modell beeinflussen. Gegenmaßnahmen mindern das Risiko, schließen es nicht aus. Für sicherheitskritische Aussagen („nur vegan“) zusätzlich Siegel/Zutatenanalyse (Gegenprüfung ohne KI) und die Admin-Prüfung nutzen.
- **E-Mail-Adressen sind unbestätigt** (kein Mailversand). Konten sind Wegwerf-fähig; Missbrauch wird nur durch die Limits gebremst. Für öffentlichen Betrieb E-Mail-Bestätigung und Passwort-Reset ergänzen.
- **Token im Browser (localStorage)**: bei einer XSS-Lücke auslesbar. Die App ist ein Canvas ohne HTML-Einbettung von Nutzerinhalten, und die CSP verbietet Fremdskripte; ein HttpOnly-Cookie wäre die Alternative (erfordert CSRF-Schutz).
- **Rate-Limits im Speicher**: gelten je Server-Instanz. Bei mehreren Instanzen den Zähler teilen (z. B. Redis) oder am Proxy limitieren.
- **SQLite-JDBC bleibt bei 3.49.1.0**: neuere Versionen erzeugen mit Exposed 0.61 ungültiges SQL. Ein Upgrade auf Exposed 1.x ist der saubere Weg.
- **Abhängigkeitsscan**: nicht durchgeführt (keine Schwachstellen-Datenbank erreichbar). Regelmäßig `gradle dependencyUpdates`/OWASP Dependency-Check oder GitHub Dependabot laufen lassen.
- **Ausgehender Proxy**: Läuft der Server hinter einem HTTP-Proxy für ausgehende Verbindungen, löst der Proxy Namen auf; er muss dann selbst private Ziele sperren.

## Checkliste für den Betrieb im Internet
1. TLS über Reverse-Proxy (`deploy/Caddyfile` mit automatischem Zertifikat), `TRUST_PROXY=true`, nur der Proxy ist von außen erreichbar.
2. `JWT_SECRET` zufällig (`openssl rand -base64 48`), nie im Repo. `ADMIN_EMAILS` setzen, `ADMIN_INITIAL_PASSWORD` nach dem ersten Login entfernen und Passwort ändern.
3. `DEV_MODE` **nicht** setzen. `CORS_ORIGINS` nur setzen, wenn die Web-App von einer anderen Adresse kommt.
4. Regelmäßige Sicherung der SQLite-Datei (`/data/veganmarket.db`); Katalog wöchentlich neu importieren (`:server:importOff`).
5. Datenschutzerklärung und Impressum bereitstellen (Pflicht, vom Betreiber zu erstellen) und in den Store-Einträgen verlinken.
6. Logs und Abhängigkeiten regelmäßig prüfen; Sicherheitslücken bitte vertraulich melden.

## Bild-Upload (Admin)

- Nur Admins (`POST /api/admin/products/{id}/images/upload`), Rohdaten im Body, max. 3 MB (Content-Length-Prüfung + gedeckeltes Lesen, auch bei chunked).
- Das Format wird an den Dateianfangs-Bytes erkannt (PNG, JPEG, WebP, GIF); der vom Client gemeldete Typ zählt nicht. SVG wird bewusst abgelehnt (könnte Skripte enthalten).
- Gespeichert wird inhaltsadressiert (SHA-256) in der Datenbank und unter `/media/<hash>` ausgeliefert: `nosniff`, `Content-Security-Policy: default-src 'none'; sandbox`, unveränderlich gecacht. Beim Löschen des letzten Verweises wird die Datei entfernt.
