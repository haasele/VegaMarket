'use strict';
/*
 * VeganMarket Admin. Keine Frameworks, keine Inline-Skripte (strenge CSP).
 * Alle Inhalte werden per DOM-API (textContent) aufgebaut, nie als HTML – Nutzer-Freitext aus Meldungen kann so kein Script einschleusen.
 */

// ------------------------------------------------------------------ Texte (en/de)
const TX = {
  en: {
    title: 'Admin', signIn: 'Sign in', signOut: 'Sign out', email: 'Email', password: 'Password', notAdmin: 'This account is not an administrator.',
    products: 'Products', reports: 'Reports', audit: 'Audit log', search: 'Search name, brand, EAN…', fAll: 'All', fUnverified: 'Unverified', fDisputed: 'Disputed',
    fArchived: 'Archived', fReported: 'With open reports', newProduct: 'New product', name: 'Name', brand: 'Brand', ean: 'EAN', category: 'Category', diet: 'Classification',
    status: 'Status', reportsCol: 'Reports', total: 'total', prev: 'Previous', next: 'Next', page: 'Page', empty: 'Nothing here.', close: 'Close',
    archive: 'Archive', unarchive: 'Unarchive', del: 'Delete', delConfirm: 'Delete this product permanently? It will not be re-imported from flyers.',
    aiCheck: 'Run AI check', aiRunning: 'AI check running… this can take a minute', saved: 'Saved', save: 'Save', create: 'Create',
    basics: 'Basics', classification: 'Classification', reason: 'Reason (optional)', reasonHint: 'Leave empty for the default text',
    saveClass: 'Save classification (marks it as verified by you)', ingredients: 'Ingredients', ingredientsSave: 'Save ingredients (marks them as verified by you)',
    verifiedBy: 'Confirmed by', images: 'Images', addImage: 'Add image by URL (https)', makePrimary: 'Make primary', primary: 'Primary', verify: 'Verify',
    reject: 'Reject', remove: 'Remove', names: 'Names / similar names', addName: 'Add name', prices: 'Price history', retailer: 'Retailer', price: 'Price (€)',
    original: 'Was (€)', unit: 'Unit', from: 'From', to: 'To', locked: 'corrected', addPrice: 'Add price', evidence: 'AI evidence', runs: 'Check history',
    openReports: 'Open reports', applyDiet: 'Apply suggested classification', applyPrice: 'Apply suggested price to latest price', resolve: 'Resolve all',
    dismiss: 'Dismiss all', note: 'Note (optional)', allReports: 'Include products below the threshold', queueInfo: 'Products appear here when at least {n} different users reported them.',
    users: 'users', openProduct: 'Open product', when: 'When', admin: 'Admin', action: 'Action', product: 'Product', details: 'Details',
    verification: 'Verification', verified: 'Verified', unverified: 'Unverified', disputed: 'Disputed', rejected: 'Rejected', makeVerified: 'Verify', makeUnverified: 'Reset',
    uploadImage: 'Upload image', uploadHint: 'Drop an image here or choose a file (PNG, JPEG, WebP, GIF · max 3 MB)', uploadPrimary: 'Use as primary image', uploading: 'Uploading…', goToImages: 'Go to images', rejectCurrent: 'Reject current image', replaceImage: 'Replace image', e_invalid_image: 'Not a valid image (PNG, JPEG, WebP or GIF)', e_image_too_large: 'Image too large (max 3 MB)', e_payload_too_large: 'Request too large',
    security: 'Security', mfaTitle: 'Two-factor authentication', mfaCode: 'Code from your authenticator app, or a recovery key', mfaVerify: 'Verify', mfaBack: 'Back to sign-in',
    setupTitle: 'Set up two-factor authentication', setupIntro: 'Administrator accounts require a second factor. Scan the QR code with an authenticator app (Aegis, 2FAS, Google Authenticator, Bitwarden …) or enter the key manually, then type the 6-digit code.', setupKey: 'Setup key', setupConfirm: 'Activate',
    recoveryTitle: 'Your recovery keys', recoveryIntro: 'Each key works once: instead of a code if you lose your device, or to reset your password. They are shown only now – store them somewhere safe (password manager, printout).', recoveryCopy: 'Copy', recoveryDownload: 'Download', recoverySaved: 'I stored the keys safely', recoveryContinue: 'Continue',
    lostAccess: 'Lost your password or device? Use a recovery key', recoverTitle: 'Recover administrator access', recoverIntro: 'Enter your email, one recovery key and a new password. Afterwards sign in with your new password and a code or another recovery key.', recoverKey: 'Recovery key', newPassword: 'New password', recoverDo: 'Reset password', recovered: 'Password changed – sign in now',
    mfaOn: 'Two-factor authentication is on', keysLeft: '{n} recovery keys left', newKeys: 'Generate new recovery keys', newKeysInfo: 'Replaces all existing keys. Needs your password and a current code (or a recovery key).',
    e_invalid_code: 'Wrong code', e_invalid_recovery: 'Recovery key invalid', e_mfa_setup_required: 'Set up two-factor authentication first', e_mfa_required: 'Please sign in with your second factor', e_admin_session_expired: 'Please sign in again', e_invalid_mfa_token: 'Sign in again', e_mfa_required_for_admin: '2FA cannot be turned off for administrators', e_bad_credentials2: 'Wrong password or code', e_too_many_requests: 'Too many attempts – please wait a moment', e_password_short: 'Password must be at least 8 characters', e_password_long: 'Password is too long',
    quoteFound: 'quote found', quoteMissing: 'quote NOT found', priceHint: 'Corrected prices are locked: the flyer will not overwrite them.',
    isNonFood: 'Non-food', unknown: 'Unclear', vegan: 'Vegan', vegetarian: 'Vegetarian', animal: 'Animal-based',
    r_WRONG_NAME: 'Wrong name/description', r_WRONG_CATEGORY: 'Wrong classification', r_WRONG_PRICE: 'Wrong price', r_WRONG_IMAGE: 'Wrong image',
    r_WRONG_INGREDIENTS: 'Wrong ingredients', r_OTHER: 'Other', suggests: 'suggests', noPrice: 'no price',
    mergeTitle: 'Merge duplicates', mergeInfo: 'This product is the duplicate: all its data (names, images, prices, reports, EANs) moves into the product you pick, and this entry disappears. Offers with its name or EAN then show up under the picked product.', mergeCandidates: 'Possible duplicates', mergeSearch: 'Search the product to keep…', mergeInto: 'Merge into this', mergeConfirm: 'Merge “{a}” into “{b}”? This cannot be undone.', merged: 'Merged', otherEans: 'Other EANs', noCandidates: 'No similar products found.', e_merge_same: 'A product cannot be merged into itself',
    e_invalid_ean: 'Invalid EAN (check digit)', e_ean_taken: 'This EAN belongs to another product', e_invalid_name: 'Name is required (max. 255 characters)',
    e_invalid_image_url: 'Image URL must be https', e_invalid_price: 'Invalid price', e_invalid_date: 'Invalid date (YYYY-MM-DD)', e_price_conflict: 'A price for this retailer, date and amount already exists',
    e_forbidden: 'Administrator access required', e_unauthorized: 'Please sign in', e_ai_unavailable: 'AI verification is not configured on the server', e_not_found: 'Not found', e_bad_credentials: 'Wrong email or password',
  },
  de: {
    title: 'Admin', signIn: 'Anmelden', signOut: 'Abmelden', email: 'E-Mail', password: 'Passwort', notAdmin: 'Dieses Konto ist kein Administrator.',
    products: 'Produkte', reports: 'Meldungen', audit: 'Protokoll', search: 'Name, Marke, EAN suchen…', fAll: 'Alle', fUnverified: 'Ungeprüft', fDisputed: 'Strittig',
    fArchived: 'Archiviert', fReported: 'Mit offenen Meldungen', newProduct: 'Neues Produkt', name: 'Name', brand: 'Marke', ean: 'EAN', category: 'Kategorie', diet: 'Einstufung',
    status: 'Status', reportsCol: 'Meldungen', total: 'gesamt', prev: 'Zurück', next: 'Weiter', page: 'Seite', empty: 'Nichts vorhanden.', close: 'Schließen',
    archive: 'Archivieren', unarchive: 'Wiederherstellen', del: 'Löschen', delConfirm: 'Dieses Produkt endgültig löschen? Es wird aus Prospekten nicht neu importiert.',
    aiCheck: 'KI-Prüfung starten', aiRunning: 'KI-Prüfung läuft … das kann eine Minute dauern', saved: 'Gespeichert', save: 'Speichern', create: 'Anlegen',
    basics: 'Stammdaten', classification: 'Einstufung', reason: 'Begründung (optional)', reasonHint: 'Leer lassen für den Standardtext',
    saveClass: 'Einstufung speichern (gilt als von dir geprüft)', ingredients: 'Zutaten', ingredientsSave: 'Zutaten speichern (gelten als von dir geprüft)',
    verifiedBy: 'Bestätigt durch', images: 'Bilder', addImage: 'Bild per URL hinzufügen (https)', makePrimary: 'Als Hauptbild', primary: 'Hauptbild', verify: 'Prüfen',
    reject: 'Ablehnen', remove: 'Entfernen', names: 'Namen / ähnliche Namen', addName: 'Name hinzufügen', prices: 'Preisverlauf', retailer: 'Händler', price: 'Preis (€)',
    original: 'Vorher (€)', unit: 'Einheit', from: 'Von', to: 'Bis', locked: 'korrigiert', addPrice: 'Preis hinzufügen', evidence: 'KI-Belege', runs: 'Prüfverlauf',
    openReports: 'Offene Meldungen', applyDiet: 'Vorgeschlagene Einstufung übernehmen', applyPrice: 'Vorgeschlagenen Preis beim neuesten Preis übernehmen', resolve: 'Alle erledigen',
    dismiss: 'Alle ablehnen', note: 'Notiz (optional)', allReports: 'Auch Produkte unter der Schwelle zeigen', queueInfo: 'Produkte erscheinen hier, sobald mindestens {n} verschiedene Nutzer sie gemeldet haben.',
    users: 'Nutzer', openProduct: 'Produkt öffnen', when: 'Wann', admin: 'Admin', action: 'Aktion', product: 'Produkt', details: 'Details',
    verification: 'Prüfung', verified: 'Geprüft', unverified: 'Ungeprüft', disputed: 'Strittig', rejected: 'Abgelehnt', makeVerified: 'Prüfen', makeUnverified: 'Zurücksetzen',
    uploadImage: 'Bild hochladen', uploadHint: 'Bild hierher ziehen oder Datei wählen (PNG, JPEG, WebP, GIF · max. 3 MB)', uploadPrimary: 'Als Hauptbild verwenden', uploading: 'Lädt hoch…', goToImages: 'Zu den Bildern', rejectCurrent: 'Aktuelles Bild ablehnen', replaceImage: 'Bild ersetzen', e_invalid_image: 'Kein gültiges Bild (PNG, JPEG, WebP oder GIF)', e_image_too_large: 'Bild zu groß (max. 3 MB)', e_payload_too_large: 'Anfrage zu groß',
    security: 'Sicherheit', mfaTitle: 'Zwei-Faktor-Anmeldung', mfaCode: 'Code aus der Authenticator-App oder Wiederherstellungsschlüssel', mfaVerify: 'Bestätigen', mfaBack: 'Zurück zur Anmeldung',
    setupTitle: 'Zwei-Faktor-Anmeldung einrichten', setupIntro: 'Administrator-Konten brauchen einen zweiten Faktor. QR-Code mit einer Authenticator-App scannen (Aegis, 2FAS, Google Authenticator, Bitwarden …) oder den Schlüssel von Hand eingeben und dann den 6-stelligen Code tippen.', setupKey: 'Einrichtungsschlüssel', setupConfirm: 'Aktivieren',
    recoveryTitle: 'Deine Wiederherstellungsschlüssel', recoveryIntro: 'Jeder Schlüssel gilt einmal: statt eines Codes, wenn das Gerät verloren ist, oder um das Passwort zurückzusetzen. Sie werden nur jetzt angezeigt – sicher aufbewahren (Passwortmanager, Ausdruck).', recoveryCopy: 'Kopieren', recoveryDownload: 'Herunterladen', recoverySaved: 'Ich habe die Schlüssel sicher gespeichert', recoveryContinue: 'Weiter',
    lostAccess: 'Passwort oder Gerät verloren? Wiederherstellungsschlüssel nutzen', recoverTitle: 'Admin-Zugang wiederherstellen', recoverIntro: 'E-Mail, einen Wiederherstellungsschlüssel und ein neues Passwort eingeben. Danach mit dem neuen Passwort und einem Code oder einem weiteren Schlüssel anmelden.', recoverKey: 'Wiederherstellungsschlüssel', newPassword: 'Neues Passwort', recoverDo: 'Passwort zurücksetzen', recovered: 'Passwort geändert – jetzt anmelden',
    mfaOn: 'Zwei-Faktor-Anmeldung ist aktiv', keysLeft: 'Noch {n} Wiederherstellungsschlüssel', newKeys: 'Neue Wiederherstellungsschlüssel erzeugen', newKeysInfo: 'Ersetzt alle bisherigen Schlüssel. Braucht Passwort und einen aktuellen Code (oder einen Schlüssel).',
    e_invalid_code: 'Code falsch', e_invalid_recovery: 'Wiederherstellungsschlüssel ungültig', e_mfa_setup_required: 'Bitte zuerst die Zwei-Faktor-Anmeldung einrichten', e_mfa_required: 'Bitte mit zweitem Faktor anmelden', e_admin_session_expired: 'Bitte erneut anmelden', e_invalid_mfa_token: 'Bitte erneut anmelden', e_mfa_required_for_admin: 'Für Administratoren lässt sich 2FA nicht abschalten', e_too_many_requests: 'Zu viele Versuche – bitte kurz warten', e_password_short: 'Das Passwort muss mindestens 8 Zeichen lang sein', e_password_long: 'Das Passwort ist zu lang',
    quoteFound: 'Zitat gefunden', quoteMissing: 'Zitat NICHT gefunden', priceHint: 'Korrigierte Preise sind gesperrt: der Prospekt überschreibt sie nicht.',
    isNonFood: 'Non-Food', unknown: 'Unklar', vegan: 'Vegan', vegetarian: 'Vegetarisch', animal: 'Tierisch',
    r_WRONG_NAME: 'Name/Beschreibung falsch', r_WRONG_CATEGORY: 'Falsche Einstufung', r_WRONG_PRICE: 'Preis falsch', r_WRONG_IMAGE: 'Falsches Bild',
    r_WRONG_INGREDIENTS: 'Falsche Zutaten', r_OTHER: 'Sonstiges', suggests: 'schlägt vor', noPrice: 'kein Preis',
    mergeTitle: 'Duplikate zusammenführen', mergeInfo: 'Dieses Produkt ist das Duplikat: alle Daten (Namen, Bilder, Preise, Meldungen, EANs) wandern in das gewählte Produkt, dieser Eintrag verschwindet. Angebote mit seinem Namen oder seiner EAN erscheinen dann beim gewählten Produkt.', mergeCandidates: 'Mögliche Duplikate', mergeSearch: 'Produkt suchen, das bleiben soll…', mergeInto: 'In dieses zusammenführen', mergeConfirm: '„{a}“ in „{b}“ zusammenführen? Das lässt sich nicht rückgängig machen.', merged: 'Zusammengeführt', otherEans: 'Weitere EANs', noCandidates: 'Keine ähnlichen Produkte gefunden.', e_merge_same: 'Ein Produkt kann nicht mit sich selbst zusammengeführt werden',
    e_invalid_ean: 'Ungültige EAN (Prüfziffer)', e_ean_taken: 'Diese EAN gehört zu einem anderen Produkt', e_invalid_name: 'Name erforderlich (max. 255 Zeichen)',
    e_invalid_image_url: 'Bild-URL muss https sein', e_invalid_price: 'Ungültiger Preis', e_invalid_date: 'Ungültiges Datum (JJJJ-MM-TT)', e_price_conflict: 'Für diesen Händler, dieses Datum und diesen Betrag gibt es schon einen Preis',
    e_forbidden: 'Administratorrechte erforderlich', e_unauthorized: 'Bitte anmelden', e_ai_unavailable: 'KI-Prüfung ist auf dem Server nicht konfiguriert', e_not_found: 'Nicht gefunden', e_bad_credentials: 'E-Mail oder Passwort falsch',
  },
};
let lang = sessionStorage.getItem('adm.lang') || ((navigator.language || 'en').toLowerCase().startsWith('de') ? 'de' : 'en');
const t = (k, p) => { let s = (TX[lang][k] ?? TX.en[k] ?? k); if (p) for (const [a, b] of Object.entries(p)) s = s.replace('{' + a + '}', b); return s; };
const DIETS = ['UNKNOWN', 'VEGAN', 'VEGETARIAN', 'ANIMAL', 'NON_FOOD'];
const dietName = d => ({ UNKNOWN: t('unknown'), VEGAN: t('vegan'), VEGETARIAN: t('vegetarian'), ANIMAL: t('animal'), NON_FOOD: t('isNonFood') })[d] || d;
const RETAILERS = ['EDEKA', 'REWE', 'KAUFLAND', 'PENNY', 'LIDL', 'NETTO', 'ALDI_NORD', 'ALDI_SUED'];

// ------------------------------------------------------------------ DOM-Helfer (nur textContent!)
function h(tag, attrs, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === false || v == null) continue;
    if (k === 'class') el.className = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'value') el.value = v;
    else if (k === 'checked' || k === 'disabled' || k === 'selected') el[k] = !!v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const kid of kids.flat()) if (kid != null && kid !== false) el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
  return el;
}
const safeSrc = u => (typeof u === 'string' && (u.startsWith('https://') || /^\/media\/[0-9a-f]{64}$/.test(u))) ? u : '';
const euro = c => c == null ? '' : (c / 100).toFixed(2).replace('.', ',');
function toCents(s) {
  const n = parseFloat(String(s).trim().replace(',', '.'));
  if (!isFinite(n) || n <= 0) return null;
  return Math.round(n * 100);
}
const fmtDate = s => { try { return new Date(s).toLocaleString(lang === 'de' ? 'de-DE' : 'en-GB'); } catch { return s; } };
function toast(msg, error) {
  const el = h('div', { class: 'toast' + (error ? ' error' : '') }, msg);
  document.body.append(el); setTimeout(() => el.remove(), error ? 5000 : 2200);
}

// ------------------------------------------------------------------ API
let token = sessionStorage.getItem('adm.token');
let me = null;
async function call(method, path, body, opts = {}) {
  const r = await fetch(path, {
    method, headers: { ...(token ? { Authorization: 'Bearer ' + token } : {}), ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  if (r.status === 401 && !opts.noLogout) { logout(); throw new Error(t('e_unauthorized')); }
  if (!r.ok) {
    let e = null; try { e = await r.json(); } catch { /* leer */ }
    const err = new Error((e && e.code && TX[lang]['e_' + e.code]) || (e && e.error) || ('HTTP ' + r.status)); err.code = e && e.code; throw err;
  }
  return r.status === 204 ? null : r.json();
}
const api = (method, path, body) => call(method, '/api/admin' + path, body);
/** Eigenes Bild hochladen (roher Body, nicht JSON). Größe/Typ prüft der Server noch einmal. */
async function uploadFile(productId, file, primary) {
  if (!file) return null;
  if (file.size > 3 * 1024 * 1024) throw new Error(t('e_image_too_large'));
  const r = await fetch(`/api/admin/products/${productId}/images/upload?lang=${lang}&primary=${primary ? 'true' : 'false'}`, {
    method: 'POST', headers: { Authorization: 'Bearer ' + token, 'Content-Type': file.type || 'application/octet-stream' }, body: file });
  if (r.status === 401) { logout(); throw new Error(t('e_unauthorized')); }
  if (!r.ok) { let e = null; try { e = await r.json(); } catch { /* leer */ } throw new Error((e && e.code && TX[lang]['e_' + e.code]) || (e && e.error) || ('HTTP ' + r.status)); }
  return r.json();
}
const withLang = p => p + (p.includes('?') ? '&' : '?') + 'lang=' + lang;
const guard = fn => async (...a) => { try { await fn(...a); } catch (e) { toast(e.message, true); } };

// ------------------------------------------------------------------ Zustand
const S = { view: 'products', q: '', filter: 'ALL', page: 0, allReports: false, drawer: null };
const app = document.getElementById('app');

function logout() { token = null; me = null; S.view = 'products'; sessionStorage.removeItem('adm.token'); renderLogin(); }

// ------------------------------------------------------------------ Login (Passwort → zweiter Faktor → ggf. Einrichtung)
function renderLogin(err) {
  const email = h('input', { type: 'email', autocomplete: 'username' });
  const pw = h('input', { type: 'password', autocomplete: 'current-password' });
  const msg = h('p', { class: 'error' }, err || '');
  const go = guard(async () => {
    msg.textContent = '';
    try {
      const r = await call('POST', '/api/auth/login', { email: email.value, password: pw.value }, { noLogout: true });
      if (r.mfaRequired) return renderMfa(r.mfaToken);
      token = r.token; sessionStorage.setItem('adm.token', token);
      await start();
    } catch (e) { token = null; msg.textContent = e.message; }
  });
  app.replaceChildren(h('div', { class: 'card login' },
    h('div', { class: 'logo big' }, icon('leaf', 26)), h('h1', {}, 'VeganMarket · ' + t('title')),
    field(t('email'), email), field(t('password'), pw), msg,
    btn('log-in', t('signIn'), { class: 'primary', onclick: go }),
    h('button', { class: 'linkbtn', onclick: () => renderRecover() }, icon('life-buoy', 14), t('lostAccess')),
    langSwitch()));
  pw.addEventListener('keydown', e => { if (e.key === 'Enter') go(); });
}

/** Zweiter Schritt: 6-stelliger Code aus der Authenticator-App oder ein Wiederherstellungsschlüssel. */
function renderMfa(mfaToken) {
  const code = h('input', { type: 'text', autocomplete: 'one-time-code', inputmode: 'text', autocapitalize: 'characters', maxlength: '24' });
  const msg = h('p', { class: 'error' });
  const go = guard(async () => {
    msg.textContent = '';
    try {
      const r = await call('POST', '/api/auth/mfa', { mfaToken, code: code.value }, { noLogout: true });
      token = r.token; sessionStorage.setItem('adm.token', token); await start();
    } catch (e) { msg.textContent = e.message; if (e.code === 'invalid_mfa_token') renderLogin(e.message); }
  });
  app.replaceChildren(h('div', { class: 'card login' }, h('div', { class: 'logo big' }, icon('smartphone', 26)), h('h1', {}, t('mfaTitle')),
    field(t('mfaCode'), code), msg, btn('shield-check', t('mfaVerify'), { class: 'primary', onclick: go }),
    h('button', { class: 'linkbtn', onclick: () => renderLogin() }, t('mfaBack')), langSwitch()));
  code.addEventListener('keydown', e => { if (e.key === 'Enter') go(); }); code.focus();
}

/** Admin ohne eigene Zugriffsmöglichkeit: Passwort mit einem Wiederherstellungsschlüssel zurücksetzen. */
function renderRecover() {
  const email = h('input', { type: 'email' }), key = h('input', { type: 'text', autocapitalize: 'characters', placeholder: 'ABCDE-12345' }), pw = h('input', { type: 'password', autocomplete: 'new-password' });
  const msg = h('p', { class: 'error' });
  const go = guard(async () => {
    msg.textContent = '';
    try { await call('POST', '/api/auth/admin-recover', { email: email.value, recoveryCode: key.value, password: pw.value }, { noLogout: true }); renderLogin(); toast(t('recovered')); }
    catch (e) { msg.textContent = e.message; }
  });
  app.replaceChildren(h('div', { class: 'card login' }, h('div', { class: 'logo big' }, icon('life-buoy', 26)), h('h1', {}, t('recoverTitle')), h('p', { class: 'muted' }, t('recoverIntro')),
    field(t('email'), email), field(t('recoverKey'), key), field(t('newPassword'), pw), msg,
    btn('key-round', t('recoverDo'), { class: 'primary', onclick: go }), h('button', { class: 'linkbtn', onclick: () => renderLogin() }, t('mfaBack')), langSwitch()));
}

/** QR-Code aus den vom Server gelieferten Modulen (Zeilen aus 0/1), per DOM gezeichnet (CSP-sicher, kein Bild-Upload an Dritte). */
function qrSvg(rows, px = 220) {
  const n = rows.length, q = 4, ns = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(ns, 'svg');
  for (const [k, v] of Object.entries({ viewBox: `0 0 ${n + 2 * q} ${n + 2 * q}`, width: px, height: px, 'shape-rendering': 'crispEdges', role: 'img', 'aria-label': 'QR' })) svg.setAttribute(k, v);
  const bg = document.createElementNS(ns, 'rect'); for (const [k, v] of Object.entries({ width: n + 2 * q, height: n + 2 * q, fill: '#fff' })) bg.setAttribute(k, v); svg.append(bg);
  const path = document.createElementNS(ns, 'path'); let d = '';
  rows.forEach((row, y) => { let x = 0; while (x < n) { if (row[x] === '1') { let w = 1; while (x + w < n && row[x + w] === '1') w++; d += `M${x + q} ${y + q}h${w}v1h-${w}z`; x += w; } else x++; } });
  path.setAttribute('d', d); path.setAttribute('fill', '#000'); svg.append(path);
  return svg;
}

/** Einrichtung der Zwei-Faktor-Anmeldung (für Admins Pflicht): QR/Schlüssel, Bestätigung, dann Wiederherstellungsschlüssel. */
async function renderSetup() {
  const msg = h('p', { class: 'error' }), code = h('input', { type: 'text', autocomplete: 'one-time-code', inputmode: 'numeric', maxlength: '8', placeholder: '123 456' });
  const box = h('div', { class: 'setupbox' }, '…');
  app.replaceChildren(h('div', { class: 'card login wide' }, h('div', { class: 'logo big' }, icon('qr-code', 26)), h('h1', {}, t('setupTitle')), h('p', { class: 'muted' }, t('setupIntro')), box, msg,
    h('button', { class: 'linkbtn', onclick: logout }, t('mfaBack')), langSwitch()));
  try {
    const s = await call('POST', '/api/me/2fa/setup', {}, { noLogout: true });
    const confirm = guard(async () => {
      msg.textContent = '';
      try {
        const r = await call('POST', '/api/me/2fa/enable', { code: code.value }, { noLogout: true });
        token = r.token; sessionStorage.setItem('adm.token', token);
        renderRecoveryKeys(r.recoveryCodes, start);
      } catch (e) { msg.textContent = e.message; }
    });
    box.replaceChildren(h('div', { class: 'qrrow' }, qrSvg(s.qr), h('div', { class: 'grow' }, field(t('setupKey'), h('code', { class: 'secret' }, s.secret.replace(/(.{4})/g, '$1 ').trim())), field(t('mfaCode').split(',')[0], code),
      btn('shield-check', t('setupConfirm'), { class: 'primary', onclick: confirm }))));
    code.addEventListener('keydown', e => { if (e.key === 'Enter') confirm(); });
  } catch (e) { msg.textContent = e.message; }
}

/** Wiederherstellungsschlüssel einmalig anzeigen; weiter erst nach Bestätigung. */
function renderRecoveryKeys(codes, next) {
  const ok = h('input', { type: 'checkbox' });
  const cont = btn('check', t('recoveryContinue'), { class: 'primary', disabled: true, onclick: () => next() });
  ok.addEventListener('change', () => { cont.disabled = !ok.checked; });
  const text = codes.join('\n');
  app.replaceChildren(h('div', { class: 'card login wide' }, h('div', { class: 'logo big' }, icon('key-round', 26)), h('h1', {}, t('recoveryTitle')), h('p', { class: 'muted' }, t('recoveryIntro')),
    h('div', { class: 'keygrid' }, codes.map(c => h('code', {}, c))),
    h('div', { class: 'actions' },
      btn('copy', t('recoveryCopy'), { onclick: () => navigator.clipboard?.writeText(text).then(() => toast(t('recoveryCopy') + ' ✓')) }),
      btn('download', t('recoveryDownload'), { onclick: () => { const a = h('a', { href: URL.createObjectURL(new Blob(['VeganMarket recovery keys\n\n' + text + '\n'], { type: 'text/plain' })), download: 'veganmarket-recovery-keys.txt' }); document.body.append(a); a.click(); a.remove(); } })),
    h('label', { class: 'check' }, ok, t('recoverySaved')), cont));
}

function langSwitch() {
  return h('select', { class: 'lang', onchange: e => { lang = e.target.value; sessionStorage.setItem('adm.lang', lang); me ? renderShell() : renderLogin(); } },
    h('option', { value: 'en', selected: lang === 'en' }, 'English'), h('option', { value: 'de', selected: lang === 'de' }, 'Deutsch'));
}

async function start() {
  try { me = await api('GET', '/me'); }
  catch (e) {
    if (e.code === 'mfa_setup_required') return renderSetup(); // Admin hat noch keine 2FA: einrichten (die Sitzung bleibt, bis es geschafft ist)
    const m = e.message; token = null; sessionStorage.removeItem('adm.token'); return renderLogin(m.includes('Administrator') || m.includes('Administratorrechte') ? t('notAdmin') : m);
  }
  renderShell();
}

// ------------------------------------------------------------------ Bausteine (Icons statt Textwüste)
const IC = {
  diet: { VEGAN: 'leaf', VEGETARIAN: 'sprout', ANIMAL: 'drumstick', UNKNOWN: 'circle-question-mark', NON_FOOD: 'package' },
  ver: { VERIFIED: 'shield-check', DISPUTED: 'shield-alert', REJECTED: 'shield-x', UNVERIFIED: 'shield-question-mark' },
  rep: { WRONG_NAME: 'pencil', WRONG_CATEGORY: 'leaf', WRONG_PRICE: 'euro', WRONG_IMAGE: 'image', WRONG_INGREDIENTS: 'scroll-text', OTHER: 'info' },
};
/** Knopf mit Icon; ohne Beschriftung wird daraus ein runder Icon-Knopf (mit Tooltip). */
function btn(ic, label, attrs = {}) {
  const cls = ['btn', attrs.class || '', label ? '' : 'icon'].join(' ').trim();
  return h('button', { ...attrs, class: cls, title: attrs.title || label || null, 'aria-label': label || attrs.title || null }, ic ? icon(ic, 16) : null, label ? h('span', {}, label) : null);
}
/** Karten-Überschrift mit Icon. */
const title = (ic, text, extra) => h('h3', { class: 'ctitle' }, icon(ic, 18), h('span', {}, text), extra || null);
/** Beschriftetes Formularfeld. */
const field = (label, input) => h('div', { class: 'field' }, h('label', {}, label), input);

function dietBadge(d) { return h('span', { class: 'badge ' + d.toLowerCase() }, icon(IC.diet[d] || 'circle-question-mark', 14), dietName(d)); }
function verBadge(v) { return h('span', { class: 'badge ' + v.toLowerCase() }, icon(IC.ver[v] || 'shield-question-mark', 14), t(v.toLowerCase())); }
const thumb = (url, cls = '') => safeSrc(url) ? h('img', { class: 'thumb ' + cls, src: safeSrc(url), alt: '', loading: 'lazy', referrerpolicy: 'no-referrer' }) : h('span', { class: 'thumb empty ' + cls }, icon('package', 20));

// ------------------------------------------------------------------ Gerüst
function renderShell() {
  const tabBtn = (v, ic, label) => h('button', { class: S.view === v ? 'active' : '', onclick: () => { S.view = v; renderShell(); } }, icon(ic, 17), h('span', {}, label));
  const content = h('main', {});
  app.replaceChildren(
    h('header', { class: 'top' }, h('div', { class: 'logo' }, icon('leaf', 20)), h('h1', {}, 'VeganMarket · ' + t('title')), h('span', { class: 'muted who' }, icon('user', 14), me.email),
      langSwitch(), btn('log-out', t('signOut'), { onclick: logout })),
    h('nav', { class: 'tabs' }, tabBtn('products', 'package', t('products')), tabBtn('reports', 'flag', t('reports')), tabBtn('audit', 'history', t('audit')), tabBtn('security', 'shield-check', t('security'))),
    content);
  if (S.view === 'products') renderProducts(content);
  else if (S.view === 'reports') renderReports(content);
  else if (S.view === 'security') renderSecurity(content);
  else renderAudit(content);
}

// ------------------------------------------------------------------ Produktliste
function renderProducts(root) {
  const search = h('input', { type: 'search', placeholder: t('search'), value: S.q });
  let timer; search.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(() => { S.q = search.value; S.page = 0; load(); }, 300); });
  const filters = [['ALL', 'fAll', 'layers'], ['UNVERIFIED', 'fUnverified', 'shield-question-mark'], ['DISPUTED', 'fDisputed', 'shield-alert'], ['ARCHIVED', 'fArchived', 'archive'], ['REPORTED', 'fReported', 'flag']];
  const seg = h('div', { class: 'seg' }, filters.map(([v, k, ic]) => h('button', { class: S.filter === v ? 'on' : '', title: t(k), onclick: () => { S.filter = v; S.page = 0; renderShell(); } }, icon(ic, 15), h('span', {}, t(k)))));
  const tableBox = h('div');
  root.append(h('div', { class: 'toolbar' }, h('div', { class: 'searchbox' }, icon('search', 17), search), seg, h('span', { class: 'shrink grow' }), btn('plus', t('newProduct'), { class: 'primary', onclick: () => openNew() })), tableBox);
  const load = guard(async () => {
    const r = await api('GET', `/products?q=${encodeURIComponent(S.q)}&filter=${S.filter}&page=${S.page}`);
    const rows = r.items.map(p => h('tr', { class: 'click', onclick: () => openProduct(p.id) },
      h('td', { class: 'tc' }, thumb(p.imageUrl)),
      h('td', {}, h('strong', {}, p.name), h('div', { class: 'muted' }, p.brand || '')),
      h('td', { class: 'ean' }, p.ean ? h('span', { class: 'muted nowrap' }, icon('scan-barcode', 14), p.ean) : ''),
      h('td', {}, h('div', { class: 'badges' }, dietBadge(p.diet), verBadge(p.dietVerification), p.archived ? h('span', { class: 'badge archived' }, icon('archive', 14), t('fArchived')) : null)),
      h('td', { class: 'tc' }, p.openReports ? h('span', { class: 'badge reports' }, icon('flag', 14), String(p.openReports)) : '')));
    const pages = Math.max(1, Math.ceil(r.total / r.pageSize));
    tableBox.replaceChildren(
      rows.length ? h('div', { class: 'tablewrap' }, h('table', {}, h('thead', {}, h('tr', {}, h('th'), h('th', {}, t('name')), h('th', {}, t('ean')), h('th', {}, t('status')), h('th', {}, icon('flag', 14)))), h('tbody', {}, rows))) : h('p', { class: 'muted' }, t('empty')),
      h('div', { class: 'toolbar pager' }, btn('chevron-left', '', { title: t('prev'), disabled: S.page === 0, onclick: () => { S.page--; load(); } }),
        h('span', { class: 'muted' }, `${t('page')} ${S.page + 1}/${pages} · ${r.total} ${t('total')}`),
        btn('chevron-right', '', { title: t('next'), disabled: S.page + 1 >= pages, onclick: () => { S.page++; load(); } })));
  });
  load();
  S.reload = load;
}

// ------------------------------------------------------------------ Drawer: Produkt bearbeiten
function closeDrawer() { document.querySelector('.drawer')?.remove(); document.querySelector('.scrim')?.remove(); S.drawer = null; S.reload?.(); }
function showDrawer(children) {
  document.querySelector('.drawer')?.remove(); document.querySelector('.scrim')?.remove();
  document.body.append(h('div', { class: 'scrim', onclick: closeDrawer }),
    h('div', { class: 'drawer' }, h('div', { class: 'bar' }, children.title, children.actions, btn('x', '', { title: t('close'), onclick: closeDrawer })), children.body));
}

const openProduct = guard(async id => { S.drawer = id; renderDrawer(await api('GET', withLang('/products/' + id))); });

function renderDrawer(d) {
  S.drawer = d.id;
  const reload = guard(async () => renderDrawer(await api('GET', withLang('/products/' + d.id))));
  const update = (method, path, body, okMsg) => guard(async () => { renderDrawer(await api(method, withLang(path), body)); toast(okMsg || t('saved')); });
  const primaryImg = (d.images.find(i => i.primary) || d.images[0] || {}).url;
  const hasImgReport = d.reports.some(r => r.type === 'WRONG_IMAGE');

  // Stammdaten
  const f = { name: h('input', { type: 'text', value: d.name }), brand: h('input', { type: 'text', value: d.brand || '' }), ean: h('input', { type: 'text', value: d.ean || '' }), category: h('input', { type: 'text', value: d.category || '' }) };
  const basics = h('section', { class: 'card' }, title('package', t('basics')),
    h('div', { class: 'row' }, field(t('name'), f.name), field(t('brand'), f.brand)),
    h('div', { class: 'row' }, field(t('ean'), f.ean), field(t('category'), f.category)),
    d.otherEans && d.otherEans.length ? h('p', { class: 'muted' }, t('otherEans') + ': ' + d.otherEans.join(', ')) : null,
    h('div', { class: 'actions' }, btn('save', t('save'), { class: 'primary', onclick: update('PUT', '/products/' + d.id, { name: f.name.value, brand: f.brand.value, ean: f.ean.value, category: f.category.value }) })));

  // Prüfstatus-Schalter (Icon-Segment statt drei Textknöpfen)
  const verifySeg = (field, current) => h('div', { class: 'seg' }, [['VERIFIED', 'makeVerified'], ['DISPUTED', 'disputed'], ['UNVERIFIED', 'makeUnverified']].map(([st, k]) =>
    h('button', { class: current === st ? 'on' : '', title: t(k), onclick: update('POST', `/products/${d.id}/verification`, { field, status: st }) }, icon(IC.ver[st], 15), h('span', {}, t(k)))));

  // Einstufung
  const dietSel = h('select', {}, DIETS.map(x => h('option', { value: x, selected: d.diet === x }, dietName(x))));
  const reason = h('input', { type: 'text', placeholder: d.dietReason || t('reasonHint') });
  const cls = h('section', { class: 'card' }, title('leaf', t('classification'), h('span', { class: 'badges end' }, dietBadge(d.diet), verBadge(d.dietVerification))),
    d.dietReason || d.dietVerifiedBy ? h('p', { class: 'muted' }, d.dietReason || '', d.dietVerifiedBy ? ' · ' + t('verifiedBy') + ': ' + d.dietVerifiedBy : '') : null,
    h('div', { class: 'row' }, field(t('diet'), dietSel), field(t('reason'), reason)),
    h('div', { class: 'actions' }, btn('save', t('saveClass'), { class: 'primary', onclick: update('PUT', '/products/' + d.id, { diet: dietSel.value, dietReason: reason.value }) }), h('span', { class: 'grow' }), verifySeg('diet', d.dietVerification)));

  // Zutaten
  const ing = h('textarea', {}, d.ingredients || ''); ing.value = d.ingredients || '';
  const ingCard = h('section', { class: 'card' }, title('scroll-text', t('ingredients'), h('span', { class: 'badges end' }, verBadge(d.ingredientsVerification))),
    d.ingredientsSource ? h('p', { class: 'muted' }, icon('info', 14), ' ' + d.ingredientsSource) : null, ing,
    h('div', { class: 'actions' }, btn('save', t('ingredientsSave'), { class: 'primary', onclick: update('PUT', '/products/' + d.id, { ingredients: ing.value }) }), h('span', { class: 'grow' }), verifySeg('ingredients', d.ingredientsVerification)));

  // Bilder
  const imgUrl = h('input', { type: 'text', placeholder: 'https://…' }); const imgPrimary = h('input', { type: 'checkbox' });
  const fileIn = h('input', { type: 'file', accept: 'image/png,image/jpeg,image/webp,image/gif', class: 'hidden' });
  const upPrimary = h('input', { type: 'checkbox', checked: !d.images.some(i => i.primary) });
  const doUpload = guard(async file => { toast(t('uploading')); renderDrawer(await uploadFile(d.id, file, upPrimary.checked)); toast(t('saved')); });
  fileIn.addEventListener('change', () => { const f = fileIn.files[0]; fileIn.value = ''; doUpload(f); });
  const drop = h('div', { class: 'dropzone', tabindex: '0', role: 'button', 'aria-label': t('uploadImage'), onclick: () => fileIn.click(),
    onkeydown: e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); fileIn.click(); } },
    ondragover: e => { e.preventDefault(); drop.classList.add('over'); }, ondragleave: () => drop.classList.remove('over'),
    ondrop: e => { e.preventDefault(); drop.classList.remove('over'); doUpload(e.dataTransfer.files[0]); } },
    icon('image-plus', 22), h('strong', {}, t('uploadImage')), h('span', { class: 'muted' }, t('uploadHint')), fileIn);
  const imgs = h('section', { class: 'card', id: 'img-card' }, title('images', t('images')),
    drop, h('label', { class: 'check' }, upPrimary, icon('star', 14), t('uploadPrimary')),
    d.images.length ? h('div', { class: 'imggrid' }, d.images.map(i => h('div', { class: 'imgcard' + (i.primary ? ' primary' : '') },
      thumb(i.url, 'big'),
      h('div', { class: 'badges' }, i.primary ? h('span', { class: 'badge verified' }, icon('star', 14), t('primary')) : null, verBadge(i.verification)),
      h('div', { class: 'muted small' }, i.source),
      h('div', { class: 'acts' },
        i.primary ? null : btn('star', '', { title: t('makePrimary'), onclick: update('POST', `/images/${i.id}/primary`, undefined) }),
        btn('shield-check', '', { title: t('verify'), onclick: update('POST', `/images/${i.id}/verification`, { status: 'VERIFIED' }) }),
        btn('shield-x', '', { title: t('reject'), onclick: update('POST', `/images/${i.id}/verification`, { status: 'REJECTED' }) }),
        btn('trash-2', '', { class: 'danger', title: t('remove'), onclick: update('DELETE', `/images/${i.id}`, undefined) }))))) : null,
    h('div', { class: 'row addrow' }, field(t('addImage'), imgUrl), h('label', { class: 'check shrink' }, imgPrimary, icon('star', 14), t('primary')),
      btn('image-plus', '', { title: t('addImage'), class: 'primary shrink', onclick: guard(async () => { await api('POST', `/products/${d.id}/images`, { url: imgUrl.value, primary: imgPrimary.checked, verification: 'VERIFIED' }); reload(); toast(t('saved')); }) })));

  // Namen
  const nameIn = h('input', { type: 'text', placeholder: t('names') });
  const namesCard = h('section', { class: 'card' }, title('languages', t('names')),
    h('div', { class: 'chips' }, d.names.map(n => h('span', { class: 'chip', title: n.source }, n.rawName,
      h('button', { title: t('remove'), 'aria-label': t('remove'), onclick: update('DELETE', `/products/${d.id}/names/${encodeURIComponent(n.normName)}`, undefined) }, icon('x', 13))))),
    h('div', { class: 'row addrow' }, nameIn, btn('plus', t('addName'), { class: 'shrink', onclick: guard(async () => { await api('POST', `/products/${d.id}/names`, { name: nameIn.value }); reload(); }) })));

  // Duplikate zusammenführen (dieses Produkt = Duplikat, wird in das gewählte Ziel überführt)
  const doMerge = target => guard(async () => {
    if (!confirm(t('mergeConfirm', { a: d.name, b: target.name }))) return;
    const merged = await api('POST', withLang(`/products/${d.id}/merge`), { targetId: target.id });
    toast(t('merged')); renderDrawer(merged);
  });
  const candLine = c => h('div', { class: 'item' }, thumb(c.imageUrl), h('div', { class: 'grow' }, h('strong', {}, c.name), h('div', { class: 'muted' }, [c.brand, c.ean].filter(Boolean).join(' · ')), h('div', { class: 'badges' }, dietBadge(c.diet), verBadge(c.dietVerification))),
    btn('git-merge', t('mergeInto'), { class: 'small shrink', onclick: doMerge(c) }));
  const candBox = h('div', { class: 'stack muted' }, '…'); const searchBox = h('div', { class: 'stack' });
  guard(async () => { const c = await api('GET', `/products/${d.id}/duplicates`); candBox.replaceChildren(...(c.length ? c.map(candLine) : [t('noCandidates')])); })();
  const mergeQ = h('input', { type: 'search', placeholder: t('mergeSearch') }); let mt;
  mergeQ.addEventListener('input', () => { clearTimeout(mt); mt = setTimeout(guard(async () => {
    const q = mergeQ.value.trim(); if (!q) return searchBox.replaceChildren();
    const r = await api('GET', `/products?q=${encodeURIComponent(q)}&filter=ALL&page=0`);
    searchBox.replaceChildren(...r.items.filter(x => x.id !== d.id).slice(0, 8).map(candLine)); }), 300); });
  const mergeCard = h('section', { class: 'card' }, title('git-merge', t('mergeTitle')), h('p', { class: 'muted' }, t('mergeInfo')),
    h('strong', {}, t('mergeCandidates')), candBox, h('div', { class: 'searchbox' }, icon('search', 17), mergeQ), searchBox);

  // Preise
  const priceRows = d.prices.map(p => {
    const pr = h('input', { type: 'text', value: euro(p.priceCents) }), po = h('input', { type: 'text', value: euro(p.originalPriceCents) }), pu = h('input', { type: 'text', value: p.unit || '' });
    const pf = h('input', { type: 'text', value: p.validFrom }), pt = h('input', { type: 'text', value: p.validTo });
    return h('tr', {}, h('td', {}, h('strong', {}, p.retailer), p.locked ? h('div', { class: 'badge verified' }, icon('shield-check', 13), t('locked')) : null), h('td', {}, pr), h('td', {}, po), h('td', {}, pu), h('td', {}, pf), h('td', {}, pt),
      h('td', { class: 'nowrap' }, btn('save', '', { title: t('save'), onclick: guard(async () => {
        const c = toCents(pr.value); if (c == null) return toast(t('e_invalid_price'), true);
        const o = po.value.trim() ? toCents(po.value) : 0;
        renderDrawer(await api('PUT', withLang('/prices/' + p.id), { priceCents: c, originalPriceCents: o, unit: pu.value, validFrom: pf.value, validTo: pt.value })); toast(t('saved')); }) }),
        btn('trash-2', '', { class: 'danger', title: t('remove'), onclick: update('DELETE', '/prices/' + p.id, undefined) })));
  });
  const nr = h('select', {}, RETAILERS.map(r => h('option', { value: r }, r))), np = h('input', { type: 'text', placeholder: '1,49' }), nu = h('input', { type: 'text', placeholder: '1 l' });
  const today = new Date().toISOString().slice(0, 10); const nf = h('input', { type: 'text', value: today }), nt = h('input', { type: 'text', value: today });
  const pricesCard = h('section', { class: 'card' }, title('euro', t('prices')), h('p', { class: 'muted' }, icon('info', 14), ' ' + t('priceHint')),
    priceRows.length ? h('div', { class: 'tablewrap' }, h('table', { class: 'compact' }, h('thead', {}, h('tr', {}, h('th', {}, t('retailer')), h('th', {}, t('price')), h('th', {}, t('original')), h('th', {}, t('unit')), h('th', {}, t('from')), h('th', {}, t('to')), h('th'))), h('tbody', {}, priceRows))) : null,
    h('div', { class: 'row addrow' }, field(t('retailer'), nr), field(t('price'), np), field(t('unit'), nu), field(t('from'), nf), field(t('to'), nt), btn('plus', t('addPrice'), { class: 'primary shrink', onclick: guard(async () => {
      const c = toCents(np.value); if (c == null) return toast(t('e_invalid_price'), true);
      await api('POST', `/products/${d.id}/prices`, { retailer: nr.value, priceCents: c, unit: nu.value, validFrom: nf.value, validTo: nt.value }); reload(); }) })));

  // KI-Belege + Verlauf
  const evid = (d.evidence.length || d.runs.length || d.verificationSummary) ? h('section', { class: 'card' }, title('sparkles', t('evidence')),
    d.verificationSummary ? h('p', { class: 'muted' }, d.verificationSummary) : null,
    d.evidence.map(e => h('div', { class: 'item col' }, h('a', { href: safeSrc(e.url) || '#', target: '_blank', rel: 'noopener noreferrer', class: 'nowrap' }, icon('external-link', 14), ' ' + e.url),
      h('div', {}, '„' + e.quote + '“ ', h('span', { class: 'badge ' + (e.quoteFound ? 'verified' : 'rejected') }, icon(e.quoteFound ? 'check' : 'x', 13), e.quoteFound ? t('quoteFound') : t('quoteMissing'))))),
    d.runs.length ? h('p', { class: 'muted' }, icon('history', 14), ' ' + t('runs') + ': ' + d.runs.map(r => `${fmtDate(r.at)} ${r.model} ${r.status}`).join(' · ')) : null) : null;

  // Offene Meldungen zu diesem Produkt
  const note = h('input', { type: 'text', placeholder: t('note') });
  const resolveBtn = status => btn(status === 'RESOLVED' ? 'check' : 'ban', status === 'RESOLVED' ? t('resolve') : t('dismiss'), { class: status === 'RESOLVED' ? 'primary' : '', onclick: guard(async () => {
    await api('POST', `/products/${d.id}/reports/resolve`, { status, note: note.value }); toast(t('saved')); reload(); }) });
  const reportsCard = d.reports.length ? h('section', { class: 'card attention' }, title('flag', t('openReports') + ' (' + d.reports.length + ')'),
    h('div', { class: 'reportlist' }, d.reports.map(r => reportLine(r, d))), h('div', { class: 'row addrow' }, note, h('span', { class: 'shrink actions inline' }, resolveBtn('RESOLVED'), resolveBtn('DISMISSED')))) : null;

  const actions = h('span', { class: 'chips' },
    d.archived ? btn('archive-restore', t('unarchive'), { onclick: update('POST', `/products/${d.id}/unarchive`, undefined) }) : btn('archive', t('archive'), { onclick: update('POST', `/products/${d.id}/archive`, undefined) }),
    btn('sparkles', t('aiCheck'), { onclick: guard(async () => { toast(t('aiRunning')); renderDrawer(await api('POST', withLang(`/products/${d.id}/ai-verify`))); toast(t('saved')); }) }),
    btn('trash-2', t('del'), { class: 'danger', onclick: guard(async () => { if (!confirm(t('delConfirm'))) return; await api('DELETE', '/products/' + d.id); toast(t('saved')); closeDrawer(); }) }));
  showDrawer({ title: h('div', { class: 'ptitle' }, thumb(primaryImg, 'big'), h('div', {}, h('h2', {}, d.name), h('div', { class: 'badges' }, dietBadge(d.diet), verBadge(d.dietVerification), d.archived ? h('span', { class: 'badge archived' }, icon('archive', 14), t('fArchived')) : null))), actions,
    body: h('div', { class: 'stackcards' }, reportsCard, hasImgReport ? imgs : null, basics, cls, ingCard, hasImgReport ? null : imgs, namesCard, pricesCard, evid, mergeCard) });
}

// Eine Meldung mit Übernahme-Knöpfen
function reportLine(r, d) {
  const sug = [];
  if (r.suggestedDiet) sug.push(t('suggests') + ' ' + dietName(r.suggestedDiet));
  if (r.suggestedPriceCents != null) sug.push(t('suggests') + ' ' + euro(r.suggestedPriceCents) + ' €');
  const btns = [];
  if (d && r.suggestedDiet) btns.push(btn('leaf', t('applyDiet') + ': ' + dietName(r.suggestedDiet), { class: 'small', onclick: guard(async () => { renderDrawer(await api('PUT', withLang('/products/' + d.id), { diet: r.suggestedDiet })); toast(t('saved')); }) }));
  if (d && r.suggestedPriceCents != null && d.prices.length) btns.push(btn('euro', t('applyPrice') + ': ' + euro(r.suggestedPriceCents) + ' €', { class: 'small', onclick: guard(async () => { renderDrawer(await api('PUT', withLang('/prices/' + d.prices[0].id), { priceCents: r.suggestedPriceCents })); toast(t('saved')); }) }));
  if (d && r.type === 'WRONG_IMAGE') {
    const cur = d.images.find(i => i.primary && i.verification !== 'REJECTED') || d.images.find(i => i.verification !== 'REJECTED');
    btns.push(btn('images', t('goToImages'), { class: 'small', onclick: () => { const c = document.getElementById('img-card'); c?.scrollIntoView({ behavior: 'smooth', block: 'start' }); c?.classList.add('flash'); setTimeout(() => c?.classList.remove('flash'), 1600); } }));
    if (cur) btns.push(btn('shield-x', t('rejectCurrent'), { class: 'small', onclick: guard(async () => { renderDrawer(await api('POST', withLang(`/images/${cur.id}/verification`), { status: 'REJECTED' })); toast(t('saved')); }) }));
    btns.push(btn('image-plus', t('replaceImage'), { class: 'small primary', onclick: () => { document.getElementById('img-card')?.scrollIntoView({ behavior: 'smooth', block: 'start' }); document.querySelector('#img-card input[type=file]')?.click(); } }));
  }
  return h('div', { class: 'report' },
    h('div', { class: 'rhead' }, h('span', { class: 'ricon' }, icon(IC.rep[r.type] || 'info', 16)), h('strong', {}, t('r_' + r.type)), h('span', { class: 'muted grow' }, r.reporter + ' · ' + fmtDate(r.createdAt))),
    sug.length ? h('div', { class: 'rsug' }, sug.join(' · ')) : null,
    r.text ? h('blockquote', {}, r.text) : null,
    btns.length ? h('div', { class: 'chips' }, btns) : null);
}

// ------------------------------------------------------------------ Neues Produkt
function openNew() {
  const n = { name: h('input', { type: 'text' }), brand: h('input', { type: 'text' }), ean: h('input', { type: 'text' }), cat: h('input', { type: 'text' }), img: h('input', { type: 'text', placeholder: 'https://…' }), ing: h('textarea') };
  const diet = h('select', {}, DIETS.map(x => h('option', { value: x }, dietName(x))));
  showDrawer({ title: h('h2', {}, t('newProduct')), actions: h('span'), body: h('section', { class: 'card' },
    h('div', { class: 'row' }, field(t('name'), n.name), field(t('brand'), n.brand)),
    h('div', { class: 'row' }, field(t('ean'), n.ean), field(t('category'), n.cat), field(t('diet'), diet)),
    field(t('ingredients'), n.ing), field(t('images'), n.img),
    h('div', { class: 'actions' }, btn('plus', t('create'), { class: 'primary', onclick: guard(async () => {
      const r = await api('POST', '/products', { name: n.name.value, brand: n.brand.value, ean: n.ean.value, category: n.cat.value, diet: diet.value, ingredients: n.ing.value, imageUrl: n.img.value });
      toast(t('saved')); openProduct(r.id); }) }))) });
}

// ------------------------------------------------------------------ Meldungen (Warteschlange)
function renderReports(root) {
  const box = h('div', { class: 'stackcards' });
  const all = h('input', { type: 'checkbox', checked: S.allReports, onchange: e => { S.allReports = e.target.checked; load(); } });
  root.append(h('div', { class: 'toolbar' }, h('span', { class: 'muted info' }, icon('info', 15), t('queueInfo', { n: me.reportThreshold })), h('span', { class: 'grow' }), h('label', { class: 'check' }, all, t('allReports'))), box);
  const load = guard(async () => {
    const list = await api('GET', '/reports' + (S.allReports ? '?all=true' : ''));
    box.replaceChildren(...(list.length ? list.map(p => reportedCard(p, load)) : [h('p', { class: 'muted empty' }, icon('check-check', 18), t('empty'))]));
  });
  load();
}

function reportedCard(p, reload) {
  const note = h('input', { type: 'text', placeholder: t('note') });
  const res = status => btn(status === 'RESOLVED' ? 'check' : 'ban', status === 'RESOLVED' ? t('resolve') : t('dismiss'), { class: status === 'RESOLVED' ? 'primary' : '', onclick: guard(async () => {
    await api('POST', `/products/${p.productId}/reports/resolve`, { status, note: note.value }); toast(t('saved')); reload(); }) });
  return h('section', { class: 'card rcard' },
    h('div', { class: 'rcardhead' },
      thumb(p.imageUrl, 'big'),
      h('div', { class: 'grow' }, h('strong', { class: 'pname' }, p.name),
        h('div', { class: 'muted' }, [p.brand, p.ean, p.currentPriceCents != null ? euro(p.currentPriceCents) + ' €' : t('noPrice')].filter(Boolean).join(' · ')),
        h('div', { class: 'badges' }, dietBadge(p.currentDiet))),
      h('div', { class: 'badges end' }, h('span', { class: 'badge ' + (p.thresholdReached ? 'reports' : '') }, icon('user', 14), p.distinctUsers + ' ' + t('users')),
        Object.entries(p.byType).map(([k, v]) => h('span', { class: 'badge' }, icon(IC.rep[k] || 'info', 14), t('r_' + k) + ' ×' + v)))),
    h('div', { class: 'reportlist' }, p.reports.map(r => reportLine(r, null))),
    h('div', { class: 'rfoot' }, note, h('span', { class: 'actions inline' }, btn('external-link', t('openProduct'), { onclick: () => openProduct(p.productId) }), res('RESOLVED'), res('DISMISSED'))));
}

// ------------------------------------------------------------------ Protokoll
function renderAudit(root) {
  const box = h('div'); root.append(box);
  guard(async () => {
    const list = await api('GET', '/audit');
    box.replaceChildren(list.length ? h('div', { class: 'tablewrap' }, h('table', {}, h('thead', {}, h('tr', {}, h('th', {}, icon('clock', 14), ' ' + t('when')), h('th', {}, icon('user', 14), ' ' + t('admin')), h('th', {}, t('action')), h('th', {}, icon('package', 14), ' ' + t('product')), h('th', {}, t('details')))),
      h('tbody', {}, list.map(a => h('tr', {}, h('td', { class: 'nowrap' }, fmtDate(a.at)), h('td', {}, a.admin), h('td', {}, h('span', { class: 'badge' }, a.action)), h('td', {}, a.productId != null ? String(a.productId) : ''), h('td', {}, a.details || '')))))) : h('p', { class: 'muted' }, t('empty')));
  })();
}

// ------------------------------------------------------------------ Sicherheit (2FA-Status, neue Wiederherstellungsschlüssel)
function renderSecurity(root) {
  const box = h('div', { class: 'stackcards' }); root.append(box);
  guard(async () => {
    const st = await call('GET', '/api/me/2fa');
    const pw = h('input', { type: 'password', autocomplete: 'current-password' }), code = h('input', { type: 'text', autocomplete: 'one-time-code', maxlength: '24' });
    box.replaceChildren(h('section', { class: 'card' }, title('shield-check', t('mfaTitle'), h('span', { class: 'badges end' }, h('span', { class: 'badge verified' }, icon('check', 14), t('mfaOn')))),
      h('p', { class: 'muted' }, t('keysLeft', { n: st.recoveryCodesLeft })),
      h('h3', { class: 'ctitle' }, icon('key-round', 18), h('span', {}, t('newKeys'))), h('p', { class: 'muted' }, t('newKeysInfo')),
      h('div', { class: 'row' }, field(t('password'), pw), field(t('mfaCode'), code)),
      h('div', { class: 'actions' }, btn('key-round', t('newKeys'), { class: 'primary', onclick: guard(async () => {
        const r = await call('POST', '/api/me/2fa/recovery', { password: pw.value, code: code.value });
        token = r.token; sessionStorage.setItem('adm.token', token); renderRecoveryKeys(r.recoveryCodes, () => renderShell());
      }) }))));
  })();
}

// ------------------------------------------------------------------ Start
if (token) start(); else renderLogin();
