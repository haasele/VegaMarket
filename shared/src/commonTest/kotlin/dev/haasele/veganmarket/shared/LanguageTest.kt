package dev.haasele.veganmarket.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class LanguageTest {
    private fun sys(device: String?) = resolveLang(LanguagePref.SYSTEM, device)

    @Test fun germanDevicesGetGerman() { listOf("de", "DE", "de-DE", "de-AT", "de_CH", " de ").forEach { assertEquals(Lang.DE, sys(it), it) } }
    @Test fun everythingElseFallsBackToEnglish() { listOf("en", "en-US", "fr", "es-ES", "nl", "dev", "deu", "", "xx", null).forEach { assertEquals(Lang.EN, sys(it), it.toString()) } }
    @Test fun explicitChoiceWinsOverDevice() {
        assertEquals(Lang.EN, resolveLang(LanguagePref.EN, "de"))
        assertEquals(Lang.DE, resolveLang(LanguagePref.DE, "fr"))
    }
}
