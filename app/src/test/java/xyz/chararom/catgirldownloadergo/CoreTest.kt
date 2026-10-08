package xyz.chararom.catgirldownloadergo
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
class CoreTest {
    private fun reject(block: () -> Unit) = assertTrue("Accepted unsafe input", runCatching(block).isFailure)
    @Test fun tags() {
        for (t in listOf("{solo}", "solo OR 1girl", "rating:explicit", "-rating:general", "~solo", "solo | nude", "(solo)", "lo_li", "-shota", "LOLICON", "loli*", "loli%20", "solo\nOR\n1girl", "source:https://evil.test", "solo,shota", "\\loli")) reject { Policy.parseTags(t) }
        for (t in listOf("cat_ears solo", "-male 1girl", "", "long_hair")) assertEquals(t, Policy.parseTags(t))
        reject { Policy.parseTags("x".repeat(2049)) }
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
        val url = Policy.validateUrl(Policy.endpoint(Preferences(source = "danbooru", tags = "cat_ears -male")))
        assertEquals("cat_ears -male rating:general", url.queryParameter("tags"))
    }
}
