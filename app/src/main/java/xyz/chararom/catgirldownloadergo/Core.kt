// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.chararom.catgirldownloadergo

import android.content.ContentValues
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import java.nio.ByteBuffer
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Preferences(val source: String = "catgirl", val mode: String = "Block NSFW", val auto: Boolean = false, val interval: Int = 5, val tags: String = "", val blacklist: String = "")
data class Picture(val bytes: ByteArray, val bitmap: Bitmap?, val filename: String, val mime: String, val artist: String, val link: String, val source: String, val drawable: Drawable? = null)
data class Metadata(val imageUrl: String, val filename: String, val artist: String, val link: String)

object Policy {
    const val MAX_VIDEO = 64 * 1024 * 1024
    const val MAX_IMAGE = 32 * 1024 * 1024
    const val MAX_METADATA = 2 * 1024 * 1024
    const val MAX_PIXELS = 40_000_000L
    val sources = listOf("catgirl", "waifu", "danbooru", "kitsune", "yandere")
    val modes = listOf("Block NSFW", "Only NSFW", "Show everything")
    private val hosts = setOf("nekos.moe", "waifu-api-031n.onrender.com", "waifu-cdn.waifu-api.workers.dev", "cdn.waifu.im", "danbooru.donmai.us", "cdn.donmai.us", "nekos.best", "yande.re", "files.yande.re")
    fun forbidden(tags: String): Boolean = tags.lowercase().split(Regex("\\s+")).any {
        val compact = it.replace(Regex("[^a-z0-9]"), "")
        compact.contains("loli") || compact.contains("shota")
    }
    fun parseTags(tags: String): String {
        require(tags.length <= 2048) { "Search tags are too long" }
        val parts = tags.lowercase().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        require(parts.all { validSearchTerm(it) && !forbidden(it) }) {
            "Use literal tags or order:, score:, user:, fav:; operators, rating overrides and moderated tags are blocked"
        }
        return parts.joinToString(" ")
    }
    // Keep query syntax separate from punctuation in literal tag names.
    private val literalTag = Regex("-?[a-z0-9_][a-z0-9_()'!.+/?@#$%&,;-]*")
    private val nameValue = Regex("[a-z0-9_][a-z0-9_()'!.+-]*")
    private val scoreValue = Regex("(?:>=?|<=?)?-?[0-9]+(?:\\.\\.-?[0-9]+)?")
    private fun validSearchTerm(term: String): Boolean {
        if (term.removePrefix("-") in setOf("or", "and", "not")) return false
        if (':' !in term) {
            var depth = 0
            for (char in term) {
                if (char == '(') depth++
                if (char == ')' && --depth < 0) return false
            }
            return depth == 0 && literalTag.matches(term)
        }
        val pieces = term.removePrefix("-").split(':')
        if (pieces.size != 2) return false
        val (name, value) = pieces
        return when (name) {
            "order", "user", "fav" -> nameValue.matches(value)
            "score" -> scoreValue.matches(value)
            else -> false
        }
    }
    fun danbooruTagLimitWarning(tags: String, mode: String): String? {
        val count = parseTags(tags).split(' ').count { it.isNotEmpty() } +
            if (mode == "Show everything") 0 else 1
        return if (count > 2)
            "This query has $count terms including the app's rating filter. Anonymous Danbooru searches are limited to 2 tags; some metatags may not count. If rejected, remove a tag."
        else null
    }
    fun danbooruSearchError(body: String): String {
        val message = runCatching {
            val obj = Json.parseToJsonElement(body) as? JsonObject
            (obj?.get("message") as? JsonPrimitive)?.takeIf { it.isString }?.content
        }.getOrNull()?.replace(Regex("[\\p{Cntrl}\\s]+"), " ")?.trim()?.take(240)
        return "Danbooru couldn't run this search. " +
            (message?.takeIf { it.isNotBlank() }
                ?: "Try fewer tags; anonymous searches are limited to 2 tags.")
    }
    fun blacklistTags(text: String): Set<String> {
        require(text.length <= 2048) { "Blacklist is too long" }
        val tags = text.lowercase().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        require(tags.all { it.matches(Regex("[a-z0-9_]+")) && it !in setOf("or", "and", "not") }) { "Use space-separated literal blacklist tags" }
        return tags.toSet()
    }
    fun conflicts(p: Preferences): Boolean = parseTags(p.tags).split(" ").any { it in blacklistTags(p.blacklist) }
    private fun blocked(tags: String, p: Preferences): Boolean = forbidden(tags) || tags.lowercase().split(Regex("\\s+")).any { it in blacklistTags(p.blacklist) }
    fun validate(p: Preferences): Preferences {
        require(p.source in sources) { "Unknown image source" }
        require(p.mode in modes) { "Unknown content mode" }
        return p.copy(interval = p.interval.coerceIn(1, 3600), tags = parseTags(p.tags), blacklist = blacklistTags(p.blacklist).joinToString(" "))
    }
    fun allowedMode(mode: String, nsfw: Boolean?): Boolean = nsfw != null && when(mode) {
        "Block NSFW" -> !nsfw
        "Only NSFW" -> nsfw
        "Show everything" -> true
        else -> false
    }
    fun safeLink(s: String): Boolean = runCatching {
        val u = URI(s)
        u.scheme == "https" && !u.host.isNullOrEmpty() && u.rawUserInfo == null && (u.port == -1 || u.port == 443) && u.rawFragment == null
    }.getOrDefault(false)
    fun validateUrl(s: String): HttpUrl {
        require(safeLink(s)) { "Source returned an unsafe URL" }
        val u = s.toHttpUrl()
        require(u.host in hosts && URI(s).host.lowercase() in hosts) { "Image host is not an approved provider" }
        return u
    }
    fun publicAddress(a: InetAddress): Boolean {
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return false
        val b = a.address.map { it.toInt() and 255 }
        if (b.size == 4) return !(b[0] == 0 || b[0] == 10 || b[0] == 127 || b[0] >= 224 ||
            (b[0] == 169 && b[1] == 254) || (b[0] == 172 && b[1] in 16..31) ||
            (b[0] == 192 && (b[1] == 168 || b[1] == 0 || b[1] == 2)) ||
            (b[0] == 100 && b[1] in 64..127) || (b[0] == 198 && b[1] in 18..19) ||
            (b[0] == 198 && b[1] == 51 && b[2] == 100) || (b[0] == 203 && b[1] == 0 && b[2] == 113))
        return b.size == 16 && (b[0] and 0xe0) == 0x20 && !(b[0] == 0x20 && b[1] == 1 && (b[2] < 2 || (b[2] == 0x0d && b[3] == 0xb8)))
    }
    fun videoMime(url: String): String? = when (URI(url).path.substringAfterLast('.').lowercase()) {
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        else -> null
    }
    fun mediaLimit(mime: String): Int = if (mime.startsWith("video/")) MAX_VIDEO else MAX_IMAGE
    fun dimensions(width: Int, height: Int) {
        require(width > 0 && height > 0 && width.toLong() * height <= MAX_PIXELS) { "Image dimensions exceed safe limits" }
    }
    private fun string(o: JsonObject, key: String, required: Boolean = true): String {
        val v = o[key] as? JsonPrimitive
        if (!required && (v == null || v == JsonNull)) return ""
        require(v != null && v.isString) { "Missing or invalid $key" }
        return v.content
    }
    private fun flag(o: JsonObject, key: String): Boolean? {
        val v = o[key] as? JsonPrimitive ?: return null
        return if (v.isString) null else v.booleanOrNull
    }
    private fun tags(o: JsonObject, objects: Boolean): String {
        val a = o["tags"] as? JsonArray ?: error("Missing moderation tags")
        return a.joinToString(" ") {
            if (it is JsonPrimitive && it.isString) it.content
            else if (objects && it is JsonObject) string(it, "name")
            else error("Invalid moderation tag")
        }
    }
    fun suggestionNames(json: JsonElement): List<String> = (json as? JsonArray ?: error("Invalid tag suggestions")).mapNotNull {
        val name = (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
        name?.takeIf { n -> n.matches(Regex("[a-z0-9_]+")) && !forbidden(n) && runCatching { parseTags(n) }.isSuccess }
    }.take(10)
    fun suggestionEndpoint(word: String): String {
        require(word.matches(Regex("[a-z0-9_]{1,80}")) && !forbidden(word))
        return "https://danbooru.donmai.us/tags.json".toHttpUrl().newBuilder()
            .addQueryParameter("search[name_matches]", "$word*").addQueryParameter("search[order]", "count").addQueryParameter("limit", "10").build().toString()
    }
    fun metadata(source: String, json: JsonElement, p: Preferences): Metadata {
        if (source in setOf("danbooru", "yandere") && json is JsonArray && json.size > 1) {
            for (item in json) {
                try { return metadata(source, JsonArray(listOf(item)), p) }
                catch (_: IllegalArgumentException) {} catch (_: IllegalStateException) {}
            }
            error("No displayable image passed moderation in this batch")
        }
        validate(p)
        require(source == p.source)
        val i = when(source) {
            "catgirl" -> ((json as? JsonObject)?.get("images") as? JsonArray)?.firstOrNull()
            "waifu" -> ((json as? JsonObject)?.get("items") as? JsonArray)?.firstOrNull()
            "danbooru", "yandere" -> (json as? JsonArray)?.firstOrNull()
            "kitsune" -> ((json as? JsonObject)?.get("results") as? JsonArray)?.firstOrNull()
            else -> null
        } as? JsonObject ?: error("No images found")
        var artist = ""
        var link = ""
        var url = ""
        var id = ""
        val prefix = when(source) {
            "catgirl" -> {
                require(allowedMode(p.mode, flag(i, "nsfw")) && !blocked(tags(i, false), p)) { "Image blocked by moderation" }
                id = string(i, "id")
                require(id.matches(Regex("[a-zA-Z0-9_-]+"))) { "Invalid image ID" }
                artist = string(i, "artist", false)
                url = "https://nekos.moe/image/$id"
                link = "https://nekos.moe/post/$id"
                "nekos.moe_"
            }
            "waifu" -> {
                require(allowedMode(p.mode, flag(i, "isNsfw")) && !blocked(tags(i, true), p)) { "Image blocked by moderation" }
                id = (i["id"] as? JsonPrimitive)?.takeIf { !it.isString && it.longOrNull != null }?.content ?: error("Invalid image ID")
                url = string(i, "url")
                link = string(i, "source", false)
                val artists = i["artists"] as? JsonArray
                artist = (artists?.firstOrNull() as? JsonObject)?.let { string(it, "name", false) } ?: ""
                "waifu.im_"
            }
            "danbooru", "yandere" -> {
                val t = string(i, if (source == "yandere") "tags" else "tag_string")
                val rawRating = string(i, "rating")
                // Yande.re safe=s; Danbooru safe/general=g (s there means sensitive).
                val r = if (source == "yandere" && rawRating == "s") "g" else rawRating
                require(source != "yandere" || rawRating in setOf("s", "q", "e")) { "Invalid rating" }
                require(t.isNotBlank() && !blocked(t, p) && r in setOf("g", "q", "s", "e") &&
                    (p.mode == "Show everything" || (p.mode == "Block NSFW" && r == "g") || (p.mode == "Only NSFW" && r == "e"))) { "Image blocked by moderation" }
                id = (i["id"] as? JsonPrimitive)?.takeIf { !it.isString && it.longOrNull != null }?.content ?: error("Invalid image ID")
                url = string(i, "file_url")
                link = if (source == "yandere") "https://yande.re/post/show/$id" else "https://danbooru.donmai.us/posts/$id"
                artist = string(i, "tag_string_artist", false).trim().split(Regex("\\s+")).firstOrNull() ?: ""
                if (source == "yandere") "yandere_" else "danbooru_"
            }
            "kitsune" -> {
                // nekos.best only serves SFW art, so "Only NSFW" has nothing to show.
                require(p.blacklist.isBlank()) { "Kitsune has no moderation tags to apply your blacklist" }
                require(p.mode != "Only NSFW") { "Kitsune only has SFW images" }
                url = string(i, "url")
                id = url.substringAfterLast('/').substringBeforeLast('.')
                require(id.matches(Regex("[a-zA-Z0-9_-]+"))) { "Invalid image ID" }
                artist = string(i, "artist_name", false)
                link = string(i, "source_url", false)
                "nekos.best_"
            }
            else -> error("Unknown source")
        }
        validateUrl(url)
        if (source in setOf("danbooru", "yandere")) require(URI(url).path.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "gif", "webp", "mp4", "webm")) { "Unsupported media format" }
        return Metadata(url, prefix + id.replace(Regex("[^a-zA-Z0-9_-]"), ""), artist, if (safeLink(link)) link else "")
    }
    fun endpoint(p: Preferences): String {
        val v = validate(p)
        if (v.source == "danbooru") require(v.tags.split(" ").count { it.isNotBlank() } + (if (v.mode == "Show everything") 0 else 1) <= 2) { "Danbooru allows 2 tags including the rating filter" }
        require(!conflicts(v)) { "Search tags conflict with the blacklist" }
        return when(v.source) {
            "catgirl" -> "https://nekos.moe/api/v1/random/image" + when(v.mode) { "Block NSFW" -> "?nsfw=false"; "Only NSFW" -> "?nsfw=true"; else -> "" }
            "waifu" -> "https://waifu-api-031n.onrender.com/images?IsNsfw=" + when(v.mode) { "Block NSFW" -> "False"; "Only NSFW" -> "True"; else -> "All" } + blacklistTags(v.blacklist).joinToString("") { "&ExcludedTags=" + it }
            "kitsune" -> "https://nekos.best/api/v2/kitsune"
            "yandere" -> "https://yande.re/post.json".toHttpUrl().newBuilder().addQueryParameter("limit", "20")
                .addQueryParameter("tags", (v.tags + " " + blacklistTags(v.blacklist).joinToString(" ") { "-$it" } + " order:random" + when(v.mode) { "Block NSFW" -> " rating:s"; "Only NSFW" -> " rating:e"; else -> "" }).trim().replace(Regex("\\s+"), " ")).build().toString()
            else -> "https://danbooru.donmai.us/posts.json".toHttpUrl().newBuilder().addQueryParameter("limit", "20").addQueryParameter("random", "true").addQueryParameter("tags", (v.tags + " " + blacklistTags(v.blacklist).take((2 - v.tags.split(" ").count { it.isNotBlank() } - if (v.mode == "Show everything") 0 else 1).coerceAtLeast(0)).joinToString(" ") { "-$it" } + when(v.mode) { "Block NSFW" -> " rating:general"; "Only NSFW" -> " rating:explicit"; else -> "" }).trim().replace(Regex("\\s+"), " ")).build().toString()
        }
    }
}

class SettingsStore(context: Context) {
    private val store = context.applicationContext.getSharedPreferences("preferences", Context.MODE_PRIVATE)
    @Synchronized fun read(): Preferences = runCatching {
        Policy.validate(Preferences(store.getString("source", "catgirl") ?: "catgirl", store.getString("mode", "Block NSFW") ?: "Block NSFW", store.getBoolean("auto", false), store.getInt("interval", 5), store.getString("tags", "") ?: "", store.getString("blacklist", "") ?: ""))
    }.getOrElse { Preferences() }
    @Synchronized fun write(p: Preferences): Preferences {
        val v = Policy.validate(p)
        check(store.edit().putString("source", v.source).putString("mode", v.mode).putBoolean("auto", v.auto).putInt("interval", v.interval).putString("tags", v.tags).putString("blacklist", v.blacklist).commit()) { "Could not save preferences" }
        return v
    }
}

class ImageRepository {
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val addresses = Dns.SYSTEM.lookup(hostname)
                if (addresses.isEmpty() || addresses.any { !Policy.publicAddress(it) }) throw IOException("Private network image URLs are blocked")
                return addresses
            }
        }).build()
    private suspend fun response(request: Request): Response = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (!continuation.isCancelled) continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response) { _, value, _ -> value.close() }
            }
        })
    }
    private suspend fun get(s: String, limit: Int): ByteArray {
        var url = Policy.validateUrl(s)
        for (hop in 0..5) {
            // nekos.best's Cloudflare 403s custom UAs but allows OkHttp's default one.
            val rb = Request.Builder().url(url)
            if (url.host != "nekos.best") rb.header("User-Agent", "CatgirlDownloaderGo/0.2")
            val r = response(rb.build())
            r.use {
                if (it.code in setOf(301, 302, 303, 307, 308)) {
                    check(hop < 5) { "Too many redirects" }
                    val next = url.resolve(it.header("Location") ?: error("Missing redirect location")) ?: error("Invalid redirect")
                    url = Policy.validateUrl(next.toString())
                } else {
                    if (it.code == 422 && url.host == "danbooru.donmai.us" && url.encodedPath == "/posts.json") {
                        // Bound even error bodies before parsing; never display HTML error pages.
                        val errorBody = it.body?.source()?.let { source ->
                            source.request(4096)
                            source.readUtf8(minOf(source.buffer.size, 4096L))
                        }.orEmpty()
                        throw IOException(Policy.danbooruSearchError(errorBody))
                    }
                    check(it.code == 200) { "Source returned HTTP "+it.code }
                    val body = it.body ?: error("Empty response")
                    check(body.contentLength() <= limit) { "Response exceeds size limit" }
                    return withContext(Dispatchers.IO) {
                        val output = ByteArrayOutputStream()
                        body.byteStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                check(output.size().toLong() + n <= limit) { "Response exceeds size limit" }
                                output.write(buffer, 0, n)
                            }
                        }
                        output.toByteArray()
                    }
                }
            }
        }
        error("Too many redirects")
    }
    suspend fun suggestions(word: String): List<String> = withContext(Dispatchers.IO) {
        Policy.suggestionNames(Json.parseToJsonElement(get(Policy.suggestionEndpoint(word), Policy.MAX_METADATA).toString(Charsets.UTF_8)))
    }
    suspend fun load(p: Preferences): Picture = withContext(Dispatchers.IO) {
        withTimeout(70_000) {
            val v = Policy.validate(p)
            val meta = withTimeout(40_000) {
                var result: Metadata? = null
                repeat(if (v.source in setOf("danbooru", "yandere")) 1 else 4) {
                    if (result == null) {
                        val json = Json.parseToJsonElement(get(Policy.endpoint(v), Policy.MAX_METADATA).toString(Charsets.UTF_8))
                        try { result = Policy.metadata(v.source, json, v) } catch (e: IllegalArgumentException) { if (it == 3) throw e }
                    }
                }
                result ?: error("No suitable image found")
            }
            val videoMime = Policy.videoMime(meta.imageUrl)
            val bytes = get(meta.imageUrl, if (videoMime != null) Policy.MAX_VIDEO else Policy.MAX_IMAGE)
            if (videoMime != null) {
                // Validate local container dimensions before constructing any player. Never stream remote URLs.
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(object : MediaDataSource() {
                        override fun getSize(): Long = bytes.size.toLong()
                        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                            if (position < 0 || position >= bytes.size) return -1
                            val count = minOf(size, bytes.size - position.toInt())
                            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                            return count
                        }
                        override fun close() {}
                    })
                    Policy.dimensions(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0,
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0)
                    val actualMime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                    require(actualMime == videoMime || videoMime == "video/webm" && actualMime == "video/x-matroska") { "Unsupported video container" }
                } finally { retriever.release() }
                return@withTimeout Picture(bytes, null, meta.filename + if (videoMime == "video/mp4") ".mp4" else ".webm", videoMime, meta.artist, meta.link, v.source)
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            Policy.dimensions(bounds.outWidth, bounds.outHeight)
            val mime = bounds.outMimeType ?: error("Unsupported image")
            val ext = when(mime) { "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/gif" -> "gif"; "image/webp" -> "webp"; else -> error("Unsupported image") }
            var sample = 1
            while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) sample *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("Could not decode image")
            val drawable = if (mime == "image/gif" || mime == "image/webp") {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                    Policy.dimensions(info.size.width, info.size.height)
                    val ratio = minOf(1.0, 2048.0 / maxOf(info.size.width, info.size.height))
                    decoder.setTargetSize(maxOf(1, (info.size.width * ratio).toInt()), maxOf(1, (info.size.height * ratio).toInt()))
                }
            } else null
            Picture(bytes, bitmap, meta.filename + "." + ext, mime, meta.artist, meta.link, v.source, drawable)
        }
    }
}

// Small transaction abstraction permits rollback tests without modifying shared media.
internal interface SaveSink {
    fun insert(filename: String, mime: String): Uri
    fun write(uri: Uri, bytes: ByteArray)
    fun publish(uri: Uri)
    fun delete(uri: Uri)
}
internal fun saveWithSink(picture: Picture, sink: SaveSink): Uri {
    require(picture.bytes.isNotEmpty() && picture.bytes.size <= Policy.mediaLimit(picture.mime))
    require(picture.filename.matches(Regex("[a-zA-Z0-9_.-]+")))
    require(picture.mime in setOf("image/png", "image/jpeg", "image/gif", "image/webp", "video/mp4", "video/webm"))
    val uri = sink.insert(picture.filename, picture.mime)
    try {
        sink.write(uri, picture.bytes)
        sink.publish(uri)
        return uri
    } catch (e: Throwable) {
        try { sink.delete(uri) } catch (rollback: Throwable) { e.addSuppressed(rollback) }
        throw e
    }
}
fun savePicture(context: Context, picture: Picture): Uri = saveWithSink(picture, object : SaveSink {
    private val resolver = context.contentResolver
    override fun insert(filename: String, mime: String): Uri = resolver.insert(if (mime.startsWith("video/")) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, filename)
        put(MediaStore.Images.Media.MIME_TYPE, mime)
        put(MediaStore.Images.Media.RELATIVE_PATH, (if (mime.startsWith("video/")) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/CatgirlDownloaderGo")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }) ?: error("Could not create image")
    override fun write(uri: Uri, bytes: ByteArray) {
        (resolver.openOutputStream(uri, "w") ?: error("Could not open image")).use { it.write(bytes); it.flush() }
    }
    override fun publish(uri: Uri) {
        check(resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1) { "Could not publish image" }
    }
    override fun delete(uri: Uri) { check(resolver.delete(uri, null, null) == 1) { "Could not roll back image" } }
})
