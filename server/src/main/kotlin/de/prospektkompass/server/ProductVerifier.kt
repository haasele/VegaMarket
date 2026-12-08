package de.prospektkompass.server

import de.prospektkompass.shared.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Was die KI über ein Produkt behauptet. Alles hier ist unbelegt, bis [EvidenceChecker] die Zitate bestätigt hat. */
@Serializable
data class AiVerdict(
    val productIdentified: Boolean = false,
    /** vegan | vegetarian | animal | unknown */
    val diet: String = "unknown",
    val dietConfidence: Double = 0.0,
    val dietReasoning: String = "",
    val imageMatchesProduct: Boolean? = null,
    val ingredientsConfirmed: Boolean? = null,
    val officialIngredients: String? = null,
    val evidence: List<AiEvidence> = emptyList(),
    val alternativeNames: List<String> = emptyList(),
) {
    fun dietEnum(): Diet? = when (diet.lowercase()) {
        "vegan" -> Diet.VEGAN; "vegetarian" -> Diet.VEGETARIAN; "animal" -> Diet.ANIMAL; else -> null
    }
}

/** supports: "diet" | "ingredients" */
@Serializable
data class AiEvidence(val url: String = "", val quote: String = "", val supports: String = "diet")

class VerifierRefusedException(message: String) : Exception(message)

/** Ungültige Zugangsdaten / Zugriff verweigert: weitere Versuche sind zwecklos. */
class VerifierAuthException(message: String) : Exception(message)

interface ProductVerifier {
    val model: String
    /** @return die Aussage der KI und deren rohe JSON-Antwort (fürs Protokoll). */
    suspend fun verify(p: ProductToVerify): Pair<AiVerdict, String>
}

/** Prompt für die Prüfung; der Modell-Anbieter ist austauschbar. */
object VerifierPrompt {
    const val SYSTEM = """Du prüfst Lebensmitteldaten für eine App, die Supermarkt-Angebote nach vegan/vegetarisch/tierisch einstuft.
Falsche Angaben können Menschen schaden (Allergien, Ernährungsweise). Deshalb gilt:
- Du hast die Werkzeuge web_search (Websuche) und fetch_page (Seite lesen). Suche das Produkt, lies die relevanten Seiten mit fetch_page und stütze dich NUR auf deren Text, nicht auf Such-Schnipsel und nicht auf dein Vorwissen.
- Gib zu JEDER Behauptung ein wörtliches Zitat (höchstens 200 Zeichen, genau so wie in fetch_page geliefert) mit der URL der Seite an. Die Zitate werden automatisch auf den Seiten nachgeprüft; erfundene oder umformulierte Zitate zählen als Fehler.
- Bevorzuge Herstellerseiten, dann Händler-Shops, dann Datenbanken. Keine Foren, keine KI-generierten Seiten.
- Bei Zweifel: diet "unknown" und niedrige Sicherheit. Rate nie. "vegan" nur, wenn die Zutatenliste es stützt (Zusatzstoffe/Aromen/Gelatine/Labkäse/Honig/Karmin zählen; Spurenhinweise nicht).
- Halte dich kurz: höchstens 4 Suchen und 4 Seiten. Antworte am Ende ausschließlich mit einem JSON-Objekt, ohne Text davor oder danach."""

    fun user(p: ProductToVerify, hasImage: Boolean) = buildString {
        appendLine("Prüfe dieses Produkt (deutscher Markt).")
        appendLine("EAN: ${p.ean ?: "unbekannt"}")
        appendLine("Name im Prospekt: ${p.name}")
        appendLine("Marke: ${p.brand ?: "unbekannt"}")
        appendLine("Unsere bisherige Zutatenliste: ${p.ingredients ?: "keine"}")
        appendLine("Unsere bisherige Einstufung: ${p.diet}")
        if (hasImage) appendLine("Das Bild ist unser Produktfoto.")
        appendLine()
        appendLine("""Suche das Produkt (zuerst nach EAN, sonst nach Marke + Name) und antworte zuletzt mit diesem JSON:
{
  "productIdentified": true|false,            // du hast dieses konkrete Produkt gefunden
  "diet": "vegan"|"vegetarian"|"animal"|"unknown",
  "dietConfidence": 0.0-1.0,
  "dietReasoning": "kurze Begründung auf Deutsch",
  "imageMatchesProduct": true|false|null,     // zeigt unser Foto genau dieses Produkt? null, wenn du kein Foto siehst
  "ingredientsConfirmed": true|false|null,    // stimmt unsere bisherige Zutatenliste? null, wenn unklar
  "officialIngredients": "Zutatenliste im Wortlaut der Quelle" | null,
  "evidence": [{"url": "https://...", "quote": "wörtliches Zitat", "supports": "diet"|"ingredients"}],
  "alternativeNames": ["andere gängige Produktbezeichnungen"]
}""")
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Holt das JSON-Objekt aus einer Modellantwort (Modelle schreiben mitunter Text oder Codezäune drumherum). */
    fun parseVerdict(text: String): Pair<AiVerdict, String> {
        val start = text.indexOf('{'); val end = text.lastIndexOf('}')
        require(start >= 0 && end > start) { "Keine JSON-Antwort: ${text.take(200)}" }
        val raw = text.substring(start, end + 1)
        return json.decodeFromString<AiVerdict>(raw) to raw
    }
}
