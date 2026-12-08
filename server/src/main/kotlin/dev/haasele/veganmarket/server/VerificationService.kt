package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.Reasons
import dev.haasele.veganmarket.shared.Verification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.time.Instant

/**
 * Hintergrunddienst: nimmt ungeprüfte Produkte der Reihe nach, lässt die KI prüfen, kontrolliert deren Quellen
 * automatisch, entscheidet per [VerificationPolicy] und schreibt Ergebnis samt Protokoll in die Produktdatenbank.
 * Kosten: ein Produkt pro [intervalMs] (Standard 3 Minuten = 20/Stunde); `VERIFY_PER_HOUR` ändert das.
 */
class VerificationService(
    private val store: ProductStore,
    private val verifier: ProductVerifier,
    private val checker: EvidenceChecker,
    private val onUpdated: () -> Unit,
    private val intervalMs: Long = 180_000,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val log = LoggerFactory.getLogger(VerificationService::class.java)
    private val retryAfter = HashMap<Long, Instant>() // Backoff nach Fehlern

    @Volatile private var stopped = false

    fun start() {
        scope.launch {
            while (!stopped) {
                val next = store.pendingVerification(20).firstOrNull { (retryAfter[it.id] ?: Instant.EPOCH).isBefore(Instant.now()) }
                if (next != null) verifyOne(next)
                delay(intervalMs)
            }
        }
    }

    /** @return true, wenn die Prüfung durchlief (unabhängig vom Ergebnis). */
    suspend fun verifyOne(p: ProductToVerify): Boolean {
        return try {
            val (ai, raw) = verifier.verify(p)
            val claims = ai.evidence.filter { it.url.startsWith("https://") && it.quote.isNotBlank() }
                .map { EvidenceChecker.Claim(it.url, it.quote, it.supports) }
            val results = checker.check(claims)
            val ev = VerificationPolicy.Evidence(
                dietQuotesFound = results.count { it.second },
                ingredientsTextFound = results.any { it.second && it.first.supports == "ingredients" },
            )
            val d = store.detail(p.id) ?: return false
            val outcome = VerificationPolicy.decide(
                VerificationPolicy.Stored(d.diet, d.dietConfidence, d.dietVerification, d.ingredients, d.ingredientsVerification, p.imageUrl),
                VerificationPolicy.Ai(
                    if (ai.productIdentified) ai.dietEnum() else null, ai.dietConfidence,
                    if (ai.productIdentified) ai.imageMatchesProduct else null,
                    ai.ingredientsConfirmed, ai.officialIngredients, ai.alternativeNames,
                ),
                ev,
            )
            val summary = (if (ai.productIdentified) ai.dietReasoning else "Product could not be identified unambiguously") +
                " [sources verified: ${ev.dietQuotesFound}/${claims.size}]"
            val newlyVerified = outcome.dietVerification == Verification.VERIFIED && d.dietVerification != Verification.VERIFIED
            store.applyOutcome(p.id, verifier.model, outcome, summary, checker.toInfo(results), if (newlyVerified) Reasons.key("by_ai", verifier.model) else null)
            store.logRun(p.id, verifier.model, "OK", summary, raw)
            log.info("Produkt {} ({}): Diät {} → {} ({}), Belege {}/{}", p.id, p.name, d.diet, outcome.diet, outcome.dietVerification, ev.dietQuotesFound, claims.size)
            onUpdated()
            true
        } catch (e: VerifierAuthException) {
            // Ohne gültige Zugangsdaten bringt jeder weitere Versuch nichts: Dienst anhalten statt Protokoll zu füllen
            stopped = true
            log.error("KI-Prüfung gestoppt: {}", e.message)
            false
        } catch (e: VerifierRefusedException) {
            store.logRun(p.id, verifier.model, "REFUSED", e.message, null); retryAfter[p.id] = Instant.now().plusSeconds(86400); false
        } catch (e: Exception) {
            log.warn("Prüfung von Produkt {} fehlgeschlagen: {}", p.id, e.message)
            store.logRun(p.id, verifier.model, "FAILED", e.message?.take(500), null); retryAfter[p.id] = Instant.now().plusSeconds(3600); false
        }
    }
}
