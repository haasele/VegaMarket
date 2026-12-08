package de.prospektkompass.server

import org.slf4j.LoggerFactory
import java.io.BufferedReader
import java.io.InputStream
import java.net.ProxySelector
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.Connection
import java.sql.DriverManager
import java.util.zip.GZIPInputStream

/** Ein Produkt aus dem lokalen Open-Food-Facts-Katalog. */
class CatalogProduct(
    val code: String, val name: String, val brands: String,
    /** leer, wenn kein Foto vorhanden */
    val imageUrl: String,
    /** rohes OFF-Feld ingredients_analysis_tags */
    val analysisTags: String,
    val ingredients: String,
    /** OFF-Status "ingredients-completed": Zutatenliste von der Community als vollständig geprüft */
    val ingredientsCompleted: Boolean,
    /** OFF labels_tags (Siegel/Angaben), kommagetrennt */
    val labels: String = "",
)

/** Zugriff auf Produktdaten per Barcode. */
interface ProductCatalog {
    fun byEan(ean: String): CatalogProduct?
}

/**
 * Lokale, durchsuchbare Kopie des Open-Food-Facts-Katalogs (nur Produkte mit Deutschland-Bezug und Foto).
 * SQLite + FTS5: keine Netzwerkzugriffe zur Laufzeit, keine Rate-Limits, Suche in Millisekunden.
 * Daten: Open Food Facts, ODbL; Fotos CC-BY-SA (Quellenangabe nötig).
 */
class OffCatalog(path: String) : AutoCloseable, ProductCatalog {
    private val conn: Connection = DriverManager.getConnection("jdbc:sqlite:$path").also { c ->
        c.createStatement().use {
            it.execute("PRAGMA journal_mode=WAL")
            // Schema-Version: bei Änderung Tabellen verwerfen (Katalog ist reproduzierbar per :server:importOff)
            val v = it.executeQuery("PRAGMA user_version").use { rs -> rs.next(); rs.getInt(1) }
            if (v != SCHEMA_VERSION) {
                it.execute("DROP TABLE IF EXISTS products_fts"); it.execute("DROP TABLE IF EXISTS products")
                it.execute("PRAGMA user_version=$SCHEMA_VERSION")
            }
            it.execute("CREATE TABLE IF NOT EXISTS products(id INTEGER PRIMARY KEY, code TEXT UNIQUE, name TEXT, brands TEXT, image_url TEXT, analysis TEXT, ingredients TEXT, completed INTEGER, labels TEXT)")
            it.execute("CREATE VIRTUAL TABLE IF NOT EXISTS products_fts USING fts5(name, brands, content='products', content_rowid='id', tokenize='unicode61 remove_diacritics 2')")
        }
    }

    private fun row(rs: java.sql.ResultSet) = CatalogProduct(
        rs.getString("code"), rs.getString("name"), rs.getString("brands"), rs.getString("image_url"),
        rs.getString("analysis"), rs.getString("ingredients"), rs.getInt("completed") == 1,
        rs.getString("labels").orEmpty(),
    )

    @Synchronized
    override fun byEan(ean: String): CatalogProduct? =
        conn.prepareStatement("SELECT * FROM products WHERE code=?").use { st ->
            st.setString(1, ean); st.executeQuery().use { if (it.next()) row(it) else null }
        }

    fun count(): Long = conn.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM products").use { it.next(); it.getLong(1) } }

    /** Volltextsuche; [match] ist eine FTS5-Anfrage, z. B. `brands:oatly AND name:hafer*`. Beste Treffer zuerst. */
    @Synchronized
    fun search(match: String, limit: Int = 25): List<CatalogProduct> =
        conn.prepareStatement(
            // nur Produkte mit Foto: die Suche dient der Bildzuordnung per Titel
            "SELECT p.* FROM products_fts f JOIN products p ON p.id=f.rowid WHERE products_fts MATCH ? AND p.image_url != '' ORDER BY bm25(products_fts) LIMIT ?",
        ).use { st ->
            st.setString(1, match); st.setInt(2, limit)
            st.executeQuery().use { rs -> buildList { while (rs.next()) add(row(rs)) } }
        }

    /** Liest die OFF-CSV (tab-getrennt, gzip) als Stream und füllt den Katalog. @return Anzahl importierter Produkte. */
    fun import(input: InputStream, onProgress: (read: Long, kept: Long) -> Unit = { _, _ -> }): Long {
        val log = LoggerFactory.getLogger(OffCatalog::class.java)
        val reader = GZIPInputStream(input, 1 shl 16).bufferedReader(Charsets.UTF_8)
        val header = reader.readLine().split('\t')
        fun col(n: String) = header.indexOf(n).also { require(it >= 0) { "Spalte $n fehlt in der CSV" } }
        val iCode = col("code"); val iName = col("product_name"); val iBrands = col("brands")
        val iCountries = col("countries_tags"); val iImg = col("image_small_url"); val iAna = col("ingredients_analysis_tags")
        val iIng = col("ingredients_text"); val iStates = col("states_tags"); val iLabels = col("labels_tags")
        val max = maxOf(iCode, iName, iBrands, iCountries, iImg, iAna, iIng, iStates, iLabels)

        conn.autoCommit = false
        val st = conn.prepareStatement("INSERT OR REPLACE INTO products(code,name,brands,image_url,analysis,ingredients,completed,labels) VALUES (?,?,?,?,?,?,?,?)")
        var read = 0L; var kept = 0L
        reader.lineSequence().forEach { line ->
            read++
            if ("en:germany" in line) { // schneller Vorfilter, bevor die 200 Spalten gesplittet werden
                val f = line.split('\t')
                if (f.size > max && "en:germany" in f[iCountries].split(',') && f[iName].isNotBlank() && f[iCode].isNotBlank()) {
                    st.setString(1, f[iCode]); st.setString(2, f[iName]); st.setString(3, f[iBrands])
                    // 200-px-Vorschau -> 400-px-Variante (existiert für alle Produktbilder); leer, wenn kein Foto
                    st.setString(4, if (f[iImg].startsWith("https://")) f[iImg].replace(Regex("\\.200\\.jpg$"), ".400.jpg") else "")
                    st.setString(5, f[iAna])
                    st.setString(6, f[iIng].take(4000))
                    st.setInt(7, if ("en:ingredients-completed" in f[iStates].split(',') && f[iIng].isNotBlank()) 1 else 0)
                    st.setString(8, f[iLabels])
                    st.addBatch(); kept++
                    if (kept % 5000 == 0L) { st.executeBatch(); conn.commit() }
                }
            }
            if (read % 250_000 == 0L) onProgress(read, kept)
        }
        st.executeBatch(); conn.commit()
        log.info("Index wird gebaut …")
        conn.createStatement().use { it.execute("INSERT INTO products_fts(products_fts) VALUES('rebuild')") }
        conn.commit(); conn.autoCommit = true
        return kept
    }

    override fun close() = conn.close()

    companion object { const val SCHEMA_VERSION = 3 }
}

/** Befehlszeile: `importOff [Quelle=URL|Datei] [DB-Datei]` – lädt/aktualisiert den lokalen Katalog. */
fun main(args: Array<String>) {
    val source = args.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "https://static.openfoodfacts.org/data/en.openfoodfacts.org.products.csv.gz"
    val db = args.getOrNull(1) ?: "off-catalog.db"
    println("Quelle: $source\nZiel:   $db")
    val stream: InputStream = if (source.startsWith("http")) {
        val http = HttpClient.newBuilder().proxy(ProxySelector.getDefault()).followRedirects(HttpClient.Redirect.ALWAYS).build()
        http.send(HttpRequest.newBuilder(URI.create(source)).header("User-Agent", "Prospekt-Kompass/0.1").build(), HttpResponse.BodyHandlers.ofInputStream()).body()
    } else java.io.File(source).inputStream()
    OffCatalog(db).use { c ->
        val n = c.import(stream) { read, kept -> println("  $read Zeilen gelesen, $kept deutsche Produkte") }
        println("Fertig: $n Produkte importiert, Katalog enthält ${c.count()}.")
    }
}
