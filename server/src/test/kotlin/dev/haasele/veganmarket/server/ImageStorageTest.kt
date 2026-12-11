package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.server.providers.DemoProvider
import dev.haasele.veganmarket.shared.*
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.*
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class ImageStorageTest {
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 0x49, 0x48, 0x44, 0x52, 0, 0, 0, 1, 0, 0, 0, 1)

    // Veröffentlichte Testwerte aus der AWS-Dokumentation (Signature Version 4, Beispiel-Schlüssel – keine echten Zugangsdaten)
    @Test fun sigV4MatchesPublishedAwsExamples() {
        val v4 = SigV4("AKIAIOSFODNN7EXAMPLE", "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY", "us-east-1")
        val empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val get = v4.signature("GET", "/test.txt", "", mapOf("Host" to "examplebucket.s3.amazonaws.com", "Range" to "bytes=0-9", "x-amz-content-sha256" to empty, "x-amz-date" to "20130524T000000Z"), empty, "20130524T000000Z")
        assertEquals("f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41", get.first)
        assertEquals("host;range;x-amz-content-sha256;x-amz-date", get.second)
        val body = SigV4.sha256Hex("Welcome to Amazon S3.".toByteArray())
        val put = v4.signature("PUT", "/" + SigV4.encode("test\$file.text"), "", mapOf("Date" to "Fri, 24 May 2013 00:00:00 GMT", "Host" to "examplebucket.s3.amazonaws.com",
            "x-amz-content-sha256" to body, "x-amz-date" to "20130524T000000Z", "x-amz-storage-class" to "REDUCED_REDUNDANCY"), body, "20130524T000000Z")
        assertEquals("98ad721746da40c64f1a55b78f14c238d841ea1380cd77a1b5971af0ece108bd", put.first)
    }

    private fun fresh(mirror: Boolean, objects: ObjectStore? = null): Triple<ProductStore, ProductAdmin, OfferRepository> {
        newTestDb("img")
        val store = ProductStore().also { it.mirrorOnly = mirror }
        val repo = OfferRepository(listOf(DemoProvider()), store = store, imageDelayMs = 0).also { runBlocking { it.refresh() } }
        return Triple(store, ProductAdmin(store, 3, objects), repo)
    }

    @Test fun usersOnlySeeMirroredUrlsAndSourceIsFetchedOnce() = runBlocking {
        val (store, _, repo) = fresh(mirror = true)
        // Ein Angebot mit externem Foto einschleusen
        val src = "https://images.openfoodfacts.org/images/products/1/front.jpg"
        val o = repo.offers.first().copy(id = "x1", title = "Spiegel-Test", imageUrl = src, dataSource = "Open Food Facts")
        assertNull(store.ingest(o, null)!!.imageUrl, "vor dem Spiegeln wird nie die Quelladresse ausgeliefert")
        val objects = MemoryObjectStore(); var fetches = 0
        val mirror = ImageMirror(store, objects, { url -> fetches++; assertEquals(src, url); PNG to "image/png" }, onChange = {}, delayBetweenMs = 0)
        assertEquals(1, mirror.runOnce())
        val served = store.ingest(o, null)!!.imageUrl
        assertTrue(served!!.startsWith("https://media.test/img/") && served.endsWith(".png"), served)
        assertEquals(0, mirror.runOnce()); assertEquals(1, fetches, "die Quelle wird je Bild nur einmal angefragt")
        assertTrue(objects.objects.keys.single().startsWith("img/"))
    }

    @Test fun failedFetchesBackOffAndNeverExposeTheSource() = runBlocking {
        val (store, _, repo) = fresh(mirror = true)
        val o = repo.offers.first().copy(id = "x2", title = "Fehl-Test", imageUrl = "https://images.openfoodfacts.org/x/y.jpg")
        store.ingest(o, null)
        var fetches = 0
        val mirror = ImageMirror(store, MemoryObjectStore(), { fetches++; null }, onChange = {}, delayBetweenMs = 0)
        mirror.runOnce(); mirror.runOnce(); mirror.runOnce()
        assertEquals(1, fetches, "nach einem Fehlschlag wartet die Wiederholung (kein Hämmern auf die Quelle)")
        assertNull(store.ingest(o, null)!!.imageUrl)
    }

    @Test fun nonImageResponsesAreNotMirrored() {
        assertNull(ProductAdmin.sniffImageType("<html>".toByteArray())); assertNull(ProductAdmin.sniffImageType("<svg/>".toByteArray()))
    }

    @Test fun adminUploadGoesToObjectStoreAndIsServedFromThere() = testApplication {
        val objects = MemoryObjectStore("https://media.example.org/files")
        val db = newTestDb("imgapi")
        val store = ProductStore().also { it.mirrorOnly = true }; val admin = ProductAdmin(store, 3, objects)
        val repo = OfferRepository(listOf(DemoProvider()), store = store, imageDelayMs = 0).also { runBlocking { it.refresh() } }
        application { module(ServerConfig(jwtSecret = "test-secret-test-secret-test-secret!", adminEmails = setOf("admin@shop.de")), repo, db, store, admin) }
        val c = createClient { install(ContentNegotiation) { json() } }
        val token = adminTokenFor(db, "admin@shop.de", "test-secret-test-secret-test-secret!")
        val pid = c.get("/api/admin/products?q=Haferdrink") { bearerAuth(token) }.body<AdminProductList>().items.single().id
        val d = c.post("/api/admin/products/$pid/images/upload?primary=true") { bearerAuth(token); contentType(ContentType.Image.PNG); setBody(PNG) }.body<AdminProductDetail>()
        val img = d.images.single { it.primary }
        assertTrue(img.url.startsWith("https://media.example.org/files/img/") && img.url.endsWith(".png"), img.url)
        assertEquals(1, objects.objects.size)
        assertTrue(c.get("/api/offers").body<OffersResponse>().offers.any { it.imageUrl == img.url })
    }

    /** Echter S3-kompatibler Server mit Signaturprüfung (z. B. moto mit IAM): nur wenn S3_TEST_ENDPOINT usw. gesetzt sind. */
    @Test fun s3ClientAgainstRealServer() = runBlocking {
        val ep = System.getenv("S3_TEST_ENDPOINT") ?: return@runBlocking
        val c = S3Client(ep, "vm-test", System.getenv("S3_TEST_KEY"), System.getenv("S3_TEST_SECRET"))
        c.ensureBucket(publicRead = true)
        val key = "img/" + SigV4.sha256Hex(PNG) + ".png"
        assertFalse(c.headObject(key)); c.putObject(key, PNG, "image/png"); assertTrue(c.headObject(key))
        val bad = S3Client(ep, "vm-test", System.getenv("S3_TEST_KEY"), "falsches-geheimnis")
        assertFailsWith<IllegalStateException> { bad.putObject(key + "x", PNG, "image/png") }
    }
}
