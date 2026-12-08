package dev.haasele.veganmarket.server
import kotlinx.serialization.builtins.serializer

import com.sun.net.httpserver.HttpServer
import dev.haasele.veganmarket.shared.Diet
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.net.InetSocketAddress
import kotlin.test.*

class OpenAiVerifierTest {
    private class Fake(responses: List<Pair<Int, String>>) {
        val requests = mutableListOf<JsonObject>()
        val auth = mutableListOf<String?>()
        private val queue = ArrayDeque(responses)
        val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/v1/chat/completions") { ex ->
                requests += Json.parseToJsonElement(ex.requestBody.readBytes().decodeToString()).jsonObject
                auth += ex.requestHeaders.getFirst("Authorization")
                val (code, body) = queue.removeFirstOrNull() ?: (500 to "{}")
                val bytes = body.toByteArray(); ex.sendResponseHeaders(code, bytes.size.toLong()); ex.responseBody.use { it.write(bytes) }
            }
            start()
        }
        val baseUrl get() = "http://127.0.0.1:${server.address.port}/v1"
        fun stop() = server.stop(0)
    }

    private fun toolCall(id: String, name: String, args: String) = """{"choices":[{"message":{"role":"assistant","content":null,"reasoning_content":"denke","tool_calls":[{"id":"$id","type":"function","function":{"name":"$name","arguments":${Json.encodeToString(String.serializer(), args)}}}]}}]}"""
    private fun answer(content: String) = """{"choices":[{"message":{"role":"assistant","content":${Json.encodeToString(String.serializer(), content)}}}]}"""

    private val product = ProductToVerify(1, "7394376616228", "Haferdrink Barista", "Oatly", "Wasser, Hafer", Diet.VEGAN, "https://img/a.jpg")
    private val page = "<html><body>Zutaten: Wasser, Hafer (10 %), Rapsöl. Vegan.</body></html>"
    private val search = object : WebSearchProvider {
        override val name = "fake"
        val queries = mutableListOf<String>()
        override suspend fun search(query: String, limit: Int) = listOf(SearchHit("Oatly", "https://oatly.example/p", "Barista")).also { queries += query }
    }
    private val fetcher = PageFetcher { if (it == "https://oatly.example/p") page else null }

    private val finalJson = """```json
{"productIdentified":true,"diet":"vegan","dietConfidence":0.95,"dietReasoning":"pflanzlich","imageMatchesProduct":null,"ingredientsConfirmed":true,
 "officialIngredients":null,"evidence":[{"url":"https://oatly.example/p","quote":"Zutaten: Wasser, Hafer (10 %), Rapsöl","supports":"ingredients"}],"alternativeNames":["Oatly Barista Edition"]}
```"""

    @Test
    fun runsToolLoopThenParsesVerdictAndSendsKeyAndToolResults() = runBlocking {
        val f = Fake(listOf(
            200 to toolCall("c1", "web_search", """{"query":"7394376616228"}"""),
            200 to toolCall("c2", "fetch_page", """{"url":"https://oatly.example/p"}"""),
            200 to answer(finalJson),
        ))
        try {
            val v = OpenAiCompatibleVerifier(f.baseUrl, "sk-test", "deepseek-x", search, fetcher, retryDelayMs = 1)
            val (ai, _) = v.verify(product)
            assertEquals("vegan", ai.diet); assertTrue(ai.productIdentified); assertEquals("Oatly Barista Edition", ai.alternativeNames.single())
            assertEquals(listOf("7394376616228"), search.queries)
            assertTrue(f.auth.all { it == "Bearer sk-test" })
            // Der 3. Request muss beide Werkzeugergebnisse enthalten – ohne reasoning_content im Verlauf
            val msgs = f.requests[2]["messages"]!!.jsonArray.map { it.jsonObject }
            val toolMsgs = msgs.filter { it["role"]?.jsonPrimitive?.content == "tool" }
            assertEquals(2, toolMsgs.size)
            assertTrue(toolMsgs[0]["content"]!!.jsonPrimitive.content.contains("oatly.example/p"))
            assertTrue(toolMsgs[1]["content"]!!.jsonPrimitive.content.contains("Wasser, Hafer (10 %)"))
            assertTrue(msgs.none { it.containsKey("reasoning_content") })
            assertEquals("deepseek-x", f.requests[0]["model"]!!.jsonPrimitive.content)
            assertEquals(2, f.requests[0]["tools"]!!.jsonArray.size)
        } finally { f.stop() }
    }

    @Test
    fun unauthorizedStopsWithAuthException() = runBlocking {
        val f = Fake(listOf(401 to """{"error":"bad key"}"""))
        try {
            assertFailsWith<VerifierAuthException> { OpenAiCompatibleVerifier(f.baseUrl, "x", "m", search, fetcher, retryDelayMs = 1).verify(product) }
            assertEquals(1, f.requests.size) // kein Wiederholen bei 401
        } finally { f.stop() }
    }

    @Test
    fun retriesOnRateLimit() = runBlocking {
        val f = Fake(listOf(429 to "{}", 503 to "{}", 200 to answer(finalJson)))
        try {
            val (ai, _) = OpenAiCompatibleVerifier(f.baseUrl, "k", "m", search, fetcher, retryDelayMs = 1).verify(product)
            assertEquals("vegan", ai.diet); assertEquals(3, f.requests.size)
        } finally { f.stop() }
    }

    @Test
    fun toolErrorsGoBackToTheModelInsteadOfCrashing() = runBlocking {
        val f = Fake(listOf(
            200 to toolCall("c1", "fetch_page", """{"url":"https://gesperrt.example/x"}"""),
            200 to toolCall("c2", "no_such_tool", "{kaputt"),
            200 to answer(finalJson),
        ))
        try {
            OpenAiCompatibleVerifier(f.baseUrl, "k", "m", search, fetcher, retryDelayMs = 1).verify(product)
            val tools = f.requests[2]["messages"]!!.jsonArray.map { it.jsonObject }.filter { it["role"]?.jsonPrimitive?.content == "tool" }
            assertTrue(tools[0]["content"]!!.jsonPrimitive.content.contains("nicht abrufbar"))
            assertTrue(tools[1]["content"]!!.jsonPrimitive.content.contains("fehler", ignoreCase = true))
        } finally { f.stop() }
    }

    @Test
    fun stepLimitForcesFinalAnswerWithoutTools() = runBlocking {
        val calls = (1..2).map { 200 to toolCall("c$it", "web_search", """{"query":"x"}""") }
        val f = Fake(calls + (200 to answer(finalJson)))
        try {
            OpenAiCompatibleVerifier(f.baseUrl, "k", "m", search, fetcher, maxSteps = 2, retryDelayMs = 1).verify(product)
            assertFalse(f.requests.last().containsKey("tools"))
        } finally { f.stop() }
    }

    @Test
    fun visionSendsImageOnlyWhenEnabled() = runBlocking {
        val f = Fake(listOf(200 to answer(finalJson), 200 to answer(finalJson)))
        try {
            OpenAiCompatibleVerifier(f.baseUrl, "k", "m", search, fetcher, vision = false).verify(product)
            OpenAiCompatibleVerifier(f.baseUrl, "k", "m", search, fetcher, vision = true).verify(product)
            fun userContent(i: Int) = f.requests[i]["messages"]!!.jsonArray[1].jsonObject["content"]!!
            assertTrue(userContent(0) is JsonPrimitive)
            assertTrue(userContent(1).jsonArray.any { it.jsonObject["type"]?.jsonPrimitive?.content == "image_url" })
        } finally { f.stop() }
    }

    @Test
    fun excerptKeepsIngredientPassagesOfLongPages() {
        val filler = "Lorem ipsum ".repeat(3000)
        val text = filler + " Zutaten: Wasser, Hafer, Gelatine " + filler
        val ex = PageExcerpt.extract(text, 4000)
        assertTrue(ex.length <= 4000); assertTrue(ex.contains("Gelatine"))
    }

    @Test
    fun cachingFetcherFetchesOnceAndCachesMisses() = runBlocking {
        var n = 0
        val c = CachingPageFetcher { n++; null }
        c.fetch("https://a"); c.fetch("https://a")
        assertEquals(1, n)
    }
}
