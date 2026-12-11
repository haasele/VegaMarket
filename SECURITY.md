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
- **Rate-Limits**: Ohne `CACHE_URL` gelten sie je Server-Instanz. Mit einem Redis-kompatiblen Cache (DragonflyDB/Valkey/Redis) gelten sie über alle Instanzen. Fällt der Cache aus, rechnet jede Instanz lokal weiter (kein Ausfall, nur Limits je Instanz).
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


## Zweite Prüfung vor dem Internet-Betrieb (Cache, Upload, Handy-Übergabe, Deployment)

Geprüft wurden die seit der ersten Prüfung hinzugekommenen Teile sowie das Deployment; zusätzlich ein aktiver Test gegen den laufenden Server (Pfad-Traversal, gefälschte/„alg=none“-Tokens, fremde Einträge ändern, normaler Nutzer an der Admin-API, Injection-artige Eingaben, Übergröße, falsche Content-Types, CORS, Header, Login-Brute-Force, X-Forwarded-For-Fälschung). Ergebnis: keine ausnutzbare Lücke in den Kernpfaden; folgende Schwächen wurden gefunden und behoben.

| # | Befund | Schwere | Behebung |
|---|---|---|---|
| 17 | Admin-Rechte mit einem normalen 14-Tage-Token: ein gestohlenes Token hätte tagelang die Verwaltung geöffnet | hoch | Admin-API verlangt eine Anmeldung der letzten 12 Stunden (`iat`), sonst 401 und Neuanmeldung |
| 18 | Rate-Limits je IPv6-Adresse: Mit einem /64 (Standard-Anschluss) lässt sich jedes Limit durch Adresswechsel umgehen | hoch | Limit-Schlüssel nutzt bei IPv6 das /64-Präfix |
| 19 | Cache-Flutung: beliebige Suchbegriffe hätten den (geteilten) Cache füllen und dabei Rate-Limit-Zähler verdrängen können | mittel | Nur Abfragen ohne Freitext werden gecacht; alle Einträge haben ein Ablaufdatum und der Speicher ist begrenzt (MemoryCache 128 MB / `--maxmemory`) |
| 20 | Falscher `Content-Type` führte zu HTTP 500 (Stacktrace im Log) | niedrig | 415 mit Fehlercode |
| 21 | Server-Header verriet Framework und Version | niedrig | neutraler Wert (Caddy entfernt ihn zusätzlich) |
| 22 | `.env` und Schlüsseldateien nicht in `.gitignore` (Gefahr, Geheimnisse einzuchecken) | mittel | ergänzt (`.env`, `deploy/.env`, `*.jks`, `*.keystore`, `*.p12`) |
| 23 | Reverse-Proxy ohne Body-Limit/Timeouts, Verwaltung für alle Adressen erreichbar | mittel | `Caddyfile`: `max_size 4MB`, Timeouts, optional `ADMIN_ALLOW` (IP-Liste) für `/admin` und `/api/admin` |
| 24 | Cache ohne Passwort/unverschlüsselt im externen Netz wäre unbemerkt möglich | mittel | Startwarnung (`ConfigCheck`), Compose-Dienst mit Passwort, nicht veröffentlicht |
| 25 | Fehlgeschlagene Anmeldungen wurden nirgends protokolliert | niedrig | Sicherheits-Log (IP, maskiertes Konto) – für Fail2ban/Alarmierung auswertbar |

Geprüft und ohne Befund: Pfad-Traversal und Dotfiles (liefern nur die App-Startseite), SQL-Injection (alles parametrisiert), Zugriff auf fremde Listen/Favoriten (404, keine Änderung), „alg=none“/Fremd-Signatur (401), Admin-Registrierung (reserviert), Bild-Upload (nur Admin, Magic-Bytes, 3 MB, SVG abgelehnt, `nosniff` + Sandbox-CSP), Übergabecodes (6 Ziffern, 5 Minuten, einmalig, je IP und global gebremst: höchstens etwa 1500 Versuche pro Code-Lebensdauer bei 1 Mio. Möglichkeiten, Inhalt ist nur eine Einkaufsliste), CORS (fremde Origin wird abgelehnt), Netty 4.2.20 / Ktor 3.6.2 / Lettuce 6.5.5 (keine bekannten offenen Lücken zum Stand der Prüfung; **kein automatischer Abhängigkeitsscan möglich**).

### Offene Punkte (bewusst nicht umgesetzt – bitte vor Livegang entscheiden)
- **Kein 2FA für das Admin-Konto.** Wer das Passwort kennt, ist Admin. Empfehlung: starkes Passwort + `ADMIN_ALLOW` auf eigene IPs/VPN beschränken; TOTP wäre der nächste Schritt.
- **Keine E-Mail-Bestätigung, kein Passwort-Reset.** Vergessenes Passwort = Konto verloren; Wegwerf-Konten sind möglich (nur durch Limits gebremst).
- **Konto-Sperre per Fremdeingabe**: Wer 8-mal ein falsches Passwort für eine fremde Adresse sendet, sperrt dieses Konto für 15 Minuten (Preis des Brute-Force-Schutzes).
- **Datenschutz bei Produktfotos**: Die Apps laden Bilder direkt von Open Food Facts bzw. von Admin-gesetzten Adressen – deren Betreiber sehen die IP der Nutzer. Ein Bild-Proxy über den eigenen Server würde das schließen (und erlaubte `connect-src 'self'`).
- **Cache bei Speicherdruck** (`--cache_mode`/`allkeys-lru`): Rate-Limit-Zähler können verdrängt werden. Bei hohem Risiko eine zweite, getrennte Instanz für Zähler verwenden. DragonflyDB ist source-available (BSL), Valkey BSD – für den eigenen Betrieb sind beide frei nutzbar.
- **Nicht getestet**: `deploy/` (kein Docker/Caddy hier), Verhalten gegen echte DragonflyDB/Valkey-Server (getestet gegen Redis 7 – gleiches RESP-Protokoll, GETDEL und EVAL werden von beiden unterstützt), iOS, Android auf Gerät.


## Dritte Runde: 2FA, Wiederherstellung, Passwort-Reset, zentraler Bildspeicher

| # | Thema | Umsetzung / Entscheidung |
|---|---|---|
| 26 | Admin nur mit Passwort | Admin-API verlangt eine mit TOTP (oder Wiederherstellungsschlüssel) bestätigte Sitzung (`mfa`-Claim) der letzten 12 h; ohne eingerichtete 2FA gibt es nur die Einrichtung |
| 27 | TOTP | RFC 6238 (getestet gegen die Testvektoren), Fenster ±1 Schritt, jeder Schritt nur einmal (atomar, auch bei gleichzeitigen Anfragen), Geheimnis AES-256-GCM verschlüsselt, Versuche je Konto/IP begrenzt (6 je 10 min) |
| 28 | Wiederherstellungsschlüssel | 10 Stück à 50 Bit, nur als HMAC gespeichert, je einmal einlösbar, bei Einrichtung einmalig angezeigt; ersetzen den Code beim Login und setzen das Admin-Passwort zurück (5 Fehlversuche/h je IP und Adresse) |
| 29 | Passwort zurücksetzen | nur normale Nutzer: 256-Bit-Token, nur der SHA-256 liegt in der Datenbank, 30 min, einmalig, ein offener Link je Konto; Antwort immer gleich und sofort (kein Konto-Raten, auch nicht über die Laufzeit: Versand läuft asynchron); Admin-Adressen erhalten nichts; beendet alle Sitzungen; **umgeht eine aktive 2FA nicht** |
| 30 | E-Mail-Versand | SMTP mit Pflicht-STARTTLS und Zertifikatsprüfung; Empfänger/Betreff gegen Header-Einschleusen abgesichert (Test) |
| 31 | Notfall ohne Schlüssel | `ADMIN_RESET_2FA` (nur wer den Server betreibt), wird laut protokolliert |
| 32 | Bildspeicher | Quelle wird nur vom Server, nur einmal je Bild und gedrosselt abgefragt (SSRF-Schutz, https/443, öffentliche IPs, ≤ 5 MB, nur PNG/JPEG/GIF/WebP an den Dateianfangs-Bytes erkannt); Nutzer erhalten ausschließlich Adressen des eigenen Speichers; Zugangsschlüssel der Anwendung ist auf den Bucket beschränkt; öffentlich lesbar ist nur der Ordner `img`; Caddy erlaubt nur GET/HEAD und setzt `nosniff` |

**Bewusste Grenzen:**
- Der Reset-Link steht in einer URL (Abfrageparameter). Die App entfernt ihn sofort aus der Adresszeile, `Referrer-Policy: no-referrer` ist gesetzt; falls dein Reverse-Proxy Zugriffslogs mit Query-Strings schreibt, steht der (30 Minuten gültige, einmalige) Token dort.
- Wer das E-Mail-Postfach **und** die Passwort-Reset-Funktion kontrolliert, übernimmt ein normales Konto ohne 2FA. Wer 2FA eingeschaltet hat, ist geschützt (der Reset ändert nur das Passwort).
- `JWT_SECRET` ändern macht alle gespeicherten TOTP-Geheimnisse unlesbar (Nutzer müssten 2FA neu einrichten; Admins nutzen `ADMIN_RESET_2FA`).
- Getestet: SigV4-Signatur gegen die veröffentlichten AWS-Beispiele und gegen einen signaturprüfenden S3-Server (moto mit IAM), SMTP gegen einen Test-Server. **Nicht getestet:** echtes MinIO (dessen Community-Binaries waren hier nicht erreichbar), echter Mailserver, `deploy/`-Stack, DragonflyDB/Valkey.
