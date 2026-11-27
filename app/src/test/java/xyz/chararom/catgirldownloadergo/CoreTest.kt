package xyz.chararom.catgirldownloadergo
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
class CoreTest {
    private fun reject(block: () -> Unit) = assertTrue("Accepted unsafe input", runCatching(block).isFailure)
    @Test fun blacklist() {
        assertEquals(setOf("maid", "loli"), Policy.blacklistTags("MAID loli maid"))
        reject { Policy.blacklistTags("rating:general") }
        assertTrue(Policy.conflicts(Preferences(tags = "solo", blacklist = "solo")))
        assertFalse(Policy.conflicts(Preferences(tags = "-solo", blacklist = "solo")))
        reject { Policy.metadata("waifu", entry("waifu", JsonPrimitive(false), JsonArray(listOf(JsonPrimitive("maid")))), Preferences(source = "waifu", blacklist = "maid")) }
        assertTrue(Policy.endpoint(Preferences(source = "waifu", blacklist = "maid")).contains("ExcludedTags=maid"))
    }
    @Test fun danbooruBatchAndSuggestions() {
        val json = Json.parseToJsonElement("""[{"id":1,"file_url":"https://cdn.donmai.us/a.zip","tag_string":"solo","rating":"g"},{"id":2,"file_url":"https://cdn.donmai.us/b.png","tag_string":"solo","rating":"g"}]""")
        assertEquals("danbooru_2", Policy.metadata("danbooru", json, Preferences(source = "danbooru")).filename)
        assertEquals("20", Policy.validateUrl(Policy.endpoint(Preferences(source = "danbooru"))).queryParameter("limit"))
        assertNotNull(Policy.danbooruTagLimitWarning("solo cat_ears", "Block NSFW"))
        assertEquals("solo cat_ears rating:general", Policy.validateUrl(Policy.endpoint(Preferences(source = "danbooru", tags = "solo cat_ears"))).queryParameter("tags"))
        assertEquals(listOf("solo"), Policy.suggestionNames(Json.parseToJsonElement("""[{"name":"solo"},{"name":"shota"},{"name":"rating:explicit"}]""")))
        assertTrue(Policy.suggestionEndpoint("solo").contains("count"))
    }
    @Test fun yandereRatingsAndHosts() {
        for (mode in Policy.modes) for (rating in listOf("s", "q", "e", "g", "unknown")) for (tag in listOf("solo", "shota", "maid")) {
            val json = Json.parseToJsonElement("""[{"id":1,"rating":"$rating","tags":"$tag","file_url":"https://files.yande.re/a.jpg"}]""")
            val want = tag == "solo" && rating in setOf("s", "q", "e") && (mode == "Show everything" || mode == "Block NSFW" && rating == "s" || mode == "Only NSFW" && rating == "e")
            assertEquals(want, runCatching { Policy.metadata("yandere", json, Preferences(source = "yandere", mode = mode, blacklist = "maid")) }.isSuccess)
        }
        assertEquals("files.yande.re", Policy.validateUrl("https://files.yande.re/a.jpg").host)
        reject { Policy.validateUrl("https://other.yande.re/a.jpg") }
        assertTrue(Policy.validateUrl(Policy.endpoint(Preferences(source = "yandere"))).queryParameter("tags")!!.contains("rating:s"))
    }
    @Test fun mediaPolicies() {
        assertEquals("video/mp4", Policy.videoMime("https://cdn.donmai.us/a.MP4?x=1"))
        assertEquals("video/webm", Policy.videoMime("https://files.yande.re/a.webm"))
        assertNull(Policy.videoMime("https://files.yande.re/a.png"))
        assertEquals(64 * 1024 * 1024, Policy.mediaLimit("video/webm"))
        assertEquals(32 * 1024 * 1024, Policy.mediaLimit("image/gif"))
        for (tag in listOf("shota", "maid")) reject {
            Policy.metadata("danbooru", Json.parseToJsonElement("""[{"id":1,"rating":"g","tag_string":"$tag","file_url":"https://cdn.donmai.us/a.mp4"}]"""), Preferences(source = "danbooru", blacklist = "maid"))
        }
    }
    @Test fun tags() {
        for (t in listOf("{solo}", "solo OR 1girl", "rating:explicit", "-rating:general", "~solo", "solo | nude", "(solo)", "lo_li", "-shota", "LOLICON", "loli*", "loli%20", "solo\nOR\n1girl", "source:https://evil.test", "status:active", "is:sfw", "age:1", "rating:g", "-status:deleted", "foo:bar", "order:score:rating", "user:", "score:rating", "-or", "and", "not", "solo)", "(solo", "solo,shota", "\\loli")) reject { Policy.parseTags(t) }
        for (t in listOf("cat_ears solo", "-male 1girl", "", "long_hair", "chara_(undertale)", "-chara_(undertale)", "k-on!", "artist.name", "girl's", "order:score", "score:>=10", "score:-5..10", "user:example_user", "fav:example_user", "-fav:example_user")) assertEquals(t, Policy.parseTags(t))
        reject { Policy.parseTags("x".repeat(2049)) }
    }
    @Test fun danbooruWarningsAndErrors() {
        assertNull(Policy.danbooruTagLimitWarning("chara_(undertale)", "Block NSFW"))
        assertNotNull(Policy.danbooruTagLimitWarning("cat_ears solo", "Block NSFW"))
        assertNotNull(Policy.danbooruTagLimitWarning("cat_ears solo", "Only NSFW"))
        assertNull(Policy.danbooruTagLimitWarning("cat_ears solo", "Show everything"))
        assertNotNull(Policy.danbooruTagLimitWarning("cat_ears solo smile", "Show everything"))
        assertTrue(Policy.danbooruSearchError("""{"message":"Too many tags"}""").contains("Too many tags"))
        assertTrue(Policy.danbooruSearchError("<html>bad gateway</html>").contains("Try fewer tags"))
        assertTrue(Policy.danbooruSearchError("""{"message":123}""").contains("Try fewer tags"))
        assertTrue(Policy.danbooruSearchError("""{"message":"""" + "x".repeat(400) + """"}""").length <= 300)
        val query = Policy.validateUrl(Policy.endpoint(Preferences(source = "danbooru", tags = "chara_(undertale) order:score"))).queryParameter("tags")
        assertEquals("chara_(undertale) order:score rating:general", query)
    }
    private fun entry(source: String, flag: JsonElement?, tags: JsonElement?): JsonElement {
        val item = buildJsonObject {
            if(source == "catgirl") put("id", "safe") else { put("id", 1); put("url", "https://cdn.waifu.im/a.png") }
            if(flag != null) put(if(source == "catgirl") "nsfw" else "isNsfw", flag)
            if(tags != null) put("tags", tags)
        }
        return buildJsonObject { put(if(source == "catgirl") "images" else "items", JsonArray(listOf(item))) }
    }
    @Test fun flagsAllModes() {
        for(source in listOf("catgirl", "waifu")) for(mode in Policy.modes) for(flag in listOf(null, JsonNull, JsonPrimitive(false), JsonPrimitive(true), JsonPrimitive("false"), JsonPrimitive(0))) {
            val value = (flag as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
            assertEquals(source + mode + flag, Policy.allowedMode(mode, value), runCatching { Policy.metadata(source, entry(source, flag, JsonArray(emptyList())), Preferences(source = source, mode = mode)) }.isSuccess)
        }
    }
    @Test fun moderationTags() {
        for(source in listOf("catgirl", "waifu")) for(tags in listOf(null, JsonNull, JsonObject(emptyMap()), JsonArray(listOf(JsonNull)), JsonArray(listOf(JsonPrimitive(1))), JsonArray(listOf(JsonPrimitive("LO_LI"))), JsonArray(listOf(JsonPrimitive("Shota"))), JsonArray(listOf(buildJsonObject { put("id", 1) })))) reject {
            Policy.metadata(source, entry(source, JsonPrimitive(false), tags), Preferences(source = source))
        }
        assertEquals("waifu.im_1", Policy.metadata("waifu", entry("waifu", JsonPrimitive(false), JsonArray(listOf(buildJsonObject { put("name", "cat_ears") }))), Preferences(source = "waifu")).filename)
    }
    @Test fun ratingsAllModes() {
        for(mode in Policy.modes) for(r in listOf("g", "q", "s", "e", "", "unknown")) for(t in listOf("solo", "", "shota")) {
            val item = buildJsonObject { put("id", 1); put("file_url", "https://cdn.donmai.us/a.png"); put("tag_string", t); put("rating", r) }
            val want = t == "solo" && r in setOf("g", "q", "s", "e") && (mode == "Show everything" || (mode == "Block NSFW" && r == "g") || (mode == "Only NSFW" && r == "e"))
            assertEquals(mode + r + t, want, runCatching { Policy.metadata("danbooru", JsonArray(listOf(item)), Preferences(source = "danbooru", mode = mode)) }.isSuccess)
        }
        for(body in listOf("[]", "null", "[{}]", "[ {\"id\":1,\"rating\":\"g\"} ]")) reject { Policy.metadata("danbooru", Json.parseToJsonElement(body), Preferences(source = "danbooru")) }
    }
    @Test fun hostsAndRedirects() {
        for(s in listOf("https://127.0.0.1/a", "https://example.com/a", "https://cdn.waifu.im.evil.test/a", "https://cdn.waifu.im./a", "http://cdn.waifu.im/a", "https://cdn.waifu.im:8080/a", "https://user@cdn.waifu.im/a")) reject { Policy.validateUrl(s) }
        val url = Policy.validateUrl("https://cdn.waifu.im/a")
        reject { Policy.validateUrl(url.resolve("https://evil.test/b")!!.toString()) }
        assertEquals("https://cdn.waifu.im/b", Policy.validateUrl(url.resolve("/b")!!.toString()).toString())
    }
    @Test fun dns() {
        for(ip in listOf("127.0.0.1", "0.0.0.0", "10.1.1.1", "192.168.1.1", "172.16.1.1", "169.254.169.254", "100.64.0.1", "224.0.0.1", "198.18.0.1", "::1", "fc00::1", "fe80::1", "2001:db8::1")) assertFalse(ip, Policy.publicAddress(InetAddress.getByName(ip)))
        for(ip in listOf("8.8.8.8", "1.1.1.1", "2606:4700:4700::1111")) assertTrue(ip, Policy.publicAddress(InetAddress.getByName(ip)))
    }
    @Test fun prefsLimitsQueries() {
        assertEquals(Preferences("catgirl", "Block NSFW", false, 5, ""), Preferences())
        assertEquals(1, Policy.validate(Preferences(interval = -1)).interval)
        assertEquals(3600, Policy.validate(Preferences(interval = Int.MAX_VALUE)).interval)
        reject { Policy.validate(Preferences(source = "other")) }
        reject { Policy.validate(Preferences(mode = "other")) }
        Policy.dimensions(8000, 5000)
        reject { Policy.dimensions(8001, 5000) }; reject { Policy.dimensions(Int.MAX_VALUE, Int.MAX_VALUE) }; reject { Policy.dimensions(0, 1) }
        assertEquals(32 * 1024 * 1024, Policy.MAX_IMAGE); assertEquals(2 * 1024 * 1024, Policy.MAX_METADATA)
        assertEquals("https://nekos.moe/api/v1/random/image?nsfw=false", Policy.endpoint(Preferences()))
        val url = Policy.validateUrl(Policy.endpoint(Preferences(source = "danbooru", tags = "cat_ears")))
        assertEquals("cat_ears rating:general", url.queryParameter("tags"))
    }
}
