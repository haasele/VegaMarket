package de.prospektkompass.server

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.models.messages.*
import de.prospektkompass.shared.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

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

interface ProductVerifier {
    val model: String
    /** @return die Aussage der KI und deren rohe JSON-Antwort (fürs Protokoll). */
    suspend fun verify(p: ProductToVerify): Pair<AiVerdict, String>
}

/**
 * Prüft ein Produkt mit Claude und Websuche (Hersteller-/Händlerseiten, Zutatenliste) und, falls vorhanden, dem Foto.
 * Authentifizierung wie üblich über ANTHROPIC_API_KEY (oder `ant auth login`).
 */
class ClaudeProductVerifier(
    override val model: String = System.getenv("VERIFY_MODEL") ?: "claude-opus-5-5",
    private val client: AnthropicClient = AnthropicOkHttpClient.fromEnv(),
) : ProductVerifier {
    private val log = LoggerFactory.getLogger(ClaudeProductVerifier::class.java)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun verify(p: ProductToVerify): Pair<AiVerdict, String> = withContext(Dispatchers.IO) {
        try {
            run(p, withImage = true)
        } catch (e: com.anthropic.errors.BadRequestException) {
            // Bild-URL nicht abrufbar o. Ä.: ohne Bild wiederholen (Bildaussage bleibt dann offen)
            log.warn("Anfrage mit Bild abgelehnt ({}), versuche ohne Bild", e.message)
            run(p, withImage = false)
        }
    }

    private fun run(p: ProductToVerify, withImage: Boolean): Pair<AiVerdict, String> {
        val blocks = mutableListOf<ContentBlockParam>()
        val img = p.imageUrl?.takeIf { withImage }
        if (img != null) blocks += ContentBlockParam.ofImage(ImageBlockParam.builder().source(UrlImageSource.builder().url(img).build()).build())
        blocks += ContentBlockParam.ofText(TextBlockParam.builder().text(prompt(p, img != null)).build())

        val builder = MessageCreateParams.builder()
            .model(model).maxTokens(16000L)
            .system(SYSTEM)
            .addTool(WebSearchTool20260318.builder().maxUses(6L).build())
            .addUserMessageOfContentBlockParams(blocks)

        var response = client.messages().create(builder.build())
        var resumes = 0
        while (response.stopReason().orElse(null) == StopReason.PAUSE_TURN && resumes < 5) { // Server-Suchschleife fortsetzen
            builder.addMessage(response); resumes++
            response = client.messages().create(builder.build())
        }
        if (response.stopReason().orElse(null) == StopReason.REFUSAL) throw VerifierRefusedException("Modell hat die Prüfung abgelehnt")
        val text = response.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n")
        val start = text.indexOf('{'); val end = text.lastIndexOf('}')
        require(start >= 0 && end > start) { "Keine JSON-Antwort: ${text.take(200)}" }
        val raw = text.substring(start, end + 1)
        return json.decodeFromString<AiVerdict>(raw) to raw
    }

    companion object {
        private const val SYSTEM = """Du prüfst Lebensmitteldaten für eine App, die Supermarkt-Angebote nach vegan/vegetarisch/tierisch einstuft.
Falsche Angaben können Menschen schaden (Allergien, Ernährungsweise). Deshalb gilt:
- Behaupte nur, was du auf einer Webseite gelesen hast, und gib zu JEDER Behauptung ein wörtliches Zitat (höchstens 200 Zeichen, genau so wie auf der Seite geschrieben) mit der URL der Seite an. Die Zitate werden automatisch auf den Seiten nachgeprüft; erfundene oder umformulierte Zitate zählen als Fehler.
- Bevorzuge Herstellerseiten, dann Händler-Shops, dann Datenbanken. Keine Foren, keine KI-generierten Seiten.
- Bei Zweifel: diet "unknown" und niedrige Sicherheit. Rate nie. "vegan" nur, wenn die Zutatenliste (inkl. Spurenhinweise sind irrelevant, aber Zusatzstoffe/Aromen/Gelatine/Labkäse/Honig/Karmin zählen) das stützt.
Antworte am Ende ausschließlich mit einem JSON-Objekt, ohne Text davor oder danach."""

        fun prompt(p: ProductToVerify, hasImage: Boolean) = buildString {
            appendLine("Prüfe dieses Produkt (deutscher Markt).")
            appendLine("EAN: ${p.ean ?: "unbekannt"}")
            appendLine("Name im Prospekt: ${p.name}")
            appendLine("Marke: ${p.brand ?: "unbekannt"}")
            appendLine("Unsere bisherige Zutatenliste: ${p.ingredients ?: "keine"}")
            appendLine("Unsere bisherige Einstufung: ${p.diet}")
            if (hasImage) appendLine("Das Bild oben ist unser Produktfoto.")
            appendLine()
            appendLine("""Suche das Produkt (zuerst nach EAN, sonst nach Marke+Name) und antworte mit diesem JSON:
{
  "productIdentified": true|false,            // du hast dieses konkrete Produkt gefunden
  "diet": "vegan"|"vegetarian"|"animal"|"unknown",
  "dietConfidence": 0.0-1.0,
  "dietReasoning": "kurze Begründung auf Deutsch",
  "imageMatchesProduct": true|false|null,     // zeigt unser Foto genau dieses Produkt (Marke/Sorte/Packung)? null wenn kein Foto
  "ingredientsConfirmed": true|false|null,    // stimmt unsere bisherige Zutatenliste? null wenn unklar
  "officialIngredients": "Zutatenliste im Wortlaut der Quelle" | null,
  "evidence": [{"url": "https://...", "quote": "wörtliches Zitat", "supports": "diet"|"ingredients"}],
  "alternativeNames": ["andere gängige Produktbezeichnungen"]
}""")
        }
    }
}
