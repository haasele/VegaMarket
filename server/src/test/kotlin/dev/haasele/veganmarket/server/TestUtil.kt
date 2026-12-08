package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.Offer

/** Für Tests: ingest, das nicht archiviert/gelöscht sein darf. */
fun ProductStore.must(o: Offer): Offer = ingest(o) ?: error("Angebot wurde nicht ausgeliefert (archiviert/gelöscht?)")

fun newTestDb(prefix: String = "tdb"): Db =
    Db("jdbc:sqlite:" + java.io.File.createTempFile(prefix.padEnd(3, 'x'), ".db").also { it.deleteOnExit() }.absolutePath)
