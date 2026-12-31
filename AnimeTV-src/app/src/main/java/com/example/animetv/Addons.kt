package com.example.animetv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class Addon(
    val name: String, val manifestUrl: String, val id: String,
    val types: List<String>, val catalogs: List<Catalog>, val resources: List<String>
)
data class Catalog(val addonId: String, val addonName: String, val type: String, val id: String, val name: String)
data class MediaItem(
    val id: String, val type: String, val name: String, val poster: String?,
    val background: String?, val description: String?, val addonBase: String
)
data class StreamItem(val name: String, val title: String, val description: String?, val url: String?, val externalUrl: String?, val infoHash: String? = null)
data class Episode(val id: String, val title: String, val season: Int?, val number: Int?, val released: String?, val thumbnail: String?)
data class MetaDetails(
    val item: MediaItem,
    val episodes: List<Episode>,
    val year: String? = null,
    val runtime: String? = null,
    val imdbRating: String? = null
)

object AddonRepository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
    private val metaCache = java.util.concurrent.ConcurrentHashMap<String, MetaDetails>()
    private val catalogCache = java.util.concurrent.ConcurrentHashMap<String, List<MediaItem>>()

    private fun normalizeManifestUrl(raw: String): String {
        val value = raw.trim()
        require(value.startsWith("https://") || value.startsWith("http://")) { "أدخل رابط http أو https صالحاً" }
        return if (value.endsWith("/manifest.json")) value else value.trimEnd('/') + "/manifest.json"
    }

    private fun get(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", "ANIME-TV/0.3").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("فشل الاتصال: HTTP ${response.code}")
            return response.body?.string() ?: error("استجابة فارغة من الإضافة")
        }
    }

    suspend fun install(rawUrl: String): Addon = withContext(Dispatchers.IO) {
        val manifestUrl = normalizeManifestUrl(rawUrl)
        val json = JSONObject(get(manifestUrl))
        val id = json.optString("id").ifBlank { manifestUrl }
        val name = json.optString("name").ifBlank { "إضافة بدون اسم" }
        val types = json.optJSONArray("types").strings()
        val resources = parseResources(json.optJSONArray("resources"))
        val catalogs = mutableListOf<Catalog>()
        val cats = json.optJSONArray("catalogs") ?: JSONArray()
        for (i in 0 until cats.length()) {
            val c = cats.optJSONObject(i) ?: continue
            val type = c.optString("type")
            val catalogId = c.optString("id")
            if (type.isNotBlank() && catalogId.isNotBlank())
                catalogs += Catalog(id, name, type, catalogId, c.optString("name").ifBlank { catalogId })
        }
        Addon(name, manifestUrl, id, types, catalogs, resources)
    }

    suspend fun loadCatalog(catalog: Catalog, skip: Int = 0): List<MediaItem> = withContext(Dispatchers.IO) {
        val cacheKey = "${catalog.addonId}|${catalog.type}|${catalog.id}|${skip.coerceAtLeast(0)}"
        catalogCache[cacheKey]?.let { return@withContext it }
        val addon = AddonStore.findById(catalog.addonId) ?: error("الإضافة غير موجودة")
        val base = addon.manifestUrl.substringBeforeLast("/")
        val url = "$base/catalog/${catalog.type}/${catalog.id}.json?skip=${skip.coerceAtLeast(0)}"
        val metas = JSONObject(get(url)).optJSONArray("metas") ?: JSONArray()
        buildList {
            for (i in 0 until metas.length()) {
                val m = metas.optJSONObject(i) ?: continue
                val id = m.optString("id")
                if (id.isBlank()) continue
                add(MediaItem(id, m.optString("type", catalog.type), m.optString("name").ifBlank { "بدون عنوان" },
                    m.optString("poster").httpOrNull(), m.optString("background").httpOrNull(),
                    m.optString("description").takeIf { it.isNotBlank() }, base))
            }
        }.also { catalogCache[cacheKey] = it }
    }

    suspend fun loadMeta(item: MediaItem): MetaDetails = withContext(Dispatchers.IO) {
        val cacheKey = "${item.type}|${item.id}"
        metaCache[cacheKey]?.let { return@withContext it }
        val candidates = (AddonStore.all().map { it.manifestUrl.substringBeforeLast("/") } + item.addonBase).distinct()
        var parsed: JSONObject? = null
        var lastError: Throwable? = null
        for (base in candidates) {
            try {
                val response = JSONObject(get("$base/meta/${item.type}/${item.id}.json"))
                val candidate = response.optJSONObject("meta")
                if (candidate != null) { parsed = candidate; break }
            } catch (t: Throwable) { lastError = t }
        }
        val meta = parsed ?: throw (lastError ?: IllegalStateException("لم تُرجع أي إضافة تفاصيل هذا العمل"))
        val full = item.copy(
            name = meta.optString("name").ifBlank { item.name },
            poster = meta.optString("poster").httpOrNull() ?: item.poster,
            background = meta.optString("background").httpOrNull() ?: item.background,
            description = meta.optString("description").takeIf { it.isNotBlank() } ?: item.description
        )
        val videos = meta.optJSONArray("videos") ?: JSONArray()
        val episodes = buildList {
            for (i in 0 until videos.length()) {
                val v = videos.optJSONObject(i) ?: continue
                val id = v.optString("id")
                if (id.isBlank()) continue
                add(Episode(id, v.optString("title").ifBlank { "الحلقة ${i + 1}" },
                    v.optInt("season").takeIf { v.has("season") }, v.optInt("number").takeIf { v.has("number") },
                    v.optString("released").takeIf { it.isNotBlank() }, v.optString("thumbnail").httpOrNull()))
            }
        }.sortedWith(compareBy<Episode> { it.season ?: 0 }.thenBy { it.number ?: 0 })
        val release = meta.optString("releaseInfo").ifBlank { meta.optString("released") }.ifBlank { meta.optString("year") }
        val year = Regex("\\d{4}").find(release)?.value
        val runtime = meta.optString("runtime").takeIf { it.isNotBlank() && it != "null" }
        val rating = meta.optString("imdbRating").takeIf { it.isNotBlank() && it != "null" }
        MetaDetails(full, episodes, year, runtime, rating).also { metaCache[cacheKey] = it }
    }

    suspend fun loadStreams(item: MediaItem, episodeId: String? = null): List<StreamItem> = withContext(Dispatchers.IO) {
        val id = episodeId ?: item.id
        val installed = AddonStore.all().filter { addon ->
            (addon.resources.isEmpty() || addon.resources.any { it.equals("stream", ignoreCase = true) }) &&
                (addon.types.isEmpty() || addon.types.any { it.equals(item.type, ignoreCase = true) })
        }.map { it.manifestUrl.substringBeforeLast("/") }
        val bases = (installed + item.addonBase).distinct()
        val results = mutableListOf<StreamItem>()
        for (base in bases) {
            try {
                val array = JSONObject(get("$base/stream/${item.type}/$id.json")).optJSONArray("streams") ?: JSONArray()
                for (i in 0 until array.length()) {
                    val stream = array.optJSONObject(i) ?: continue
                    val direct = stream.optString("url").httpOrNull()
                    val external = stream.optString("externalUrl").httpOrNull()
                    val name = stream.optString("name").ifBlank { "مصدر ${i + 1}" }
                    val title = stream.optString("title")
                    val description = stream.optString("description").takeIf { it.isNotBlank() }
                    val infoHash = stream.optString("infoHash").takeIf { it.isNotBlank() }
                    if (direct != null || external != null || infoHash != null || title.isNotBlank() || description != null) {
                        results += StreamItem(name, title, description, direct, external, infoHash)
                    }
                }
            } catch (_: Throwable) { }
        }
        results
    }

    private fun String?.httpOrNull(): String? = this?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    private fun JSONArray?.strings(): List<String> = this?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) } } ?: emptyList()
    private fun parseResources(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            when (val v = array.opt(i)) {
                is String -> v
                is JSONObject -> v.optString("name").takeIf { it.isNotBlank() }
                else -> null
            }
        }
    }
}
