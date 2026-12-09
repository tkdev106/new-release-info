package app.otoshirase.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Apple の公開カタログ API (iTunes Search API)。キー不要。
 * 目安のレート制限は 20 リクエスト/分 程度なので、連続呼び出しは間隔を空ける。
 */
object AppleCatalog {

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class Resp(val resultCount: Int = 0, val results: List<Item> = emptyList())

    @Serializable
    data class Item(
        val wrapperType: String? = null,
        val collectionType: String? = null,
        val artistId: Long? = null,
        val collectionId: Long? = null,
        val artistName: String? = null,
        val collectionName: String? = null,
        val collectionViewUrl: String? = null,
        val artistLinkUrl: String? = null,
        val artworkUrl100: String? = null,
        val releaseDate: String? = null,
        val trackCount: Int? = null,
        val primaryGenreName: String? = null,
    )

    private suspend fun get(path: String, params: Map<String, String>, fresh: Boolean = false): Resp = withContext(Dispatchers.IO) {
        val url = "https://itunes.apple.com/$path".toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            val locale = Locale.getDefault()
            addQueryParameter("country", country(locale))
            addQueryParameter("lang", lang(locale))
            // Apple の配信網は同じ URL の結果を最大 24 時間使い回す（Cache-Control: max-age=86400）。
            // そのままだと発売された作品が丸 1 日見えず、発売日の通知を逃す。URL を毎回変えて新しい結果を取る
            if (fresh) addQueryParameter("t", (System.currentTimeMillis() / 60_000).toString())
        }.build()
        val req = Request.Builder().url(url).header("User-Agent", "Otoshirase/0.1 (Android)").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            json.decodeFromString(Resp.serializer(), r.body!!.string())
        }
    }

    /**
     * 日本ストアは海外のアーティスト名をカタカナで返す（Ride → ライド）。lang では変わらないので、
     * 日本語以外の端末では米国ストアを使い、アーティスト名もジャンル名も英字で揃える。
     * アーティスト ID と作品 ID はストアをまたいで同じなので、登録済みのデータはそのまま使える
     */
    fun country(locale: Locale): String = if (locale.language == "ja") "JP" else "US"

    fun lang(locale: Locale): String = if (locale.language == "ja") "ja_jp" else "en_us"

    suspend fun searchArtists(term: String): List<Item> =
        get("search", mapOf("term" to term, "entity" to "musicArtist", "limit" to "15"))
            .results.filter { it.wrapperType == "artist" && it.artistId != null }

    /** アーティスト自身の情報（ジャンルなど）と、アルバム/EP/シングル一覧（新しい順とは限らない） */
    data class Discography(val artist: Item?, val albums: List<Item>)

    suspend fun discography(artistId: Long): Discography =
        discographies(listOf(artistId))[artistId] ?: Discography(null, emptyList())

    /** 一度に問い合わせるアーティストの数。結果は 1 組あたり最大 200 件なので、応答が大きくなりすぎない数にする */
    const val BATCH = 10

    /**
     * 複数のアーティストをまとめて 1 回で引く。1 組ずつだと回数制限のために間を空ける必要があり、
     * 登録が多いと更新に何分もかかるため。カタログに無い ID は結果に含めない
     */
    suspend fun discographies(artistIds: List<Long>): Map<Long, Discography> {
        val results = get(
            "lookup",
            mapOf("id" to artistIds.joinToString(","), "entity" to "album", "limit" to "200"),
            fresh = true,
        ).results
        return groupByArtist(results)
    }

    /**
     * 結果はアーティストの行の後ろにその人の作品が続く並び。共演作は作品の artistId が別人のことがあるので、
     * artistId ではなく並び順で分ける
     */
    fun groupByArtist(results: List<Item>): Map<Long, Discography> {
        val out = LinkedHashMap<Long, Discography>()
        var current: Item? = null
        val albums = mutableListOf<Item>()
        fun flush() {
            val a = current ?: return
            a.artistId?.let { out[it] = Discography(a, albums.toList()) }
            albums.clear()
        }
        results.forEach { item ->
            when {
                item.wrapperType == "artist" -> { flush(); current = item }
                item.wrapperType == "collection" && item.collectionId != null && current != null -> albums += item
            }
        }
        flush()
        return out
    }

    suspend fun albums(artistId: Long): List<Item> = discography(artistId).albums

    /** "2026-09-18T07:00:00Z" → 端末のタイムゾーンでの日付 */
    private fun localDate(s: String): String = runCatching {
        java.time.Instant.parse(s).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
    }.getOrDefault(s.take(10))

    fun toRelease(artist: Artist, it: Item, notified: Boolean): Release {
        val raw = it.collectionName.orEmpty()
        val (title, kind) = when {
            raw.endsWith(" - Single") -> raw.removeSuffix(" - Single") to "シングル"
            raw.endsWith(" - EP") -> raw.removeSuffix(" - EP") to "EP"
            else -> raw to "アルバム"
        }
        return Release(
            id = it.collectionId!!,
            artistId = artist.id,
            artistName = it.artistName ?: artist.name,
            title = title,
            kind = kind,
            releaseDate = it.releaseDate?.let(::localDate),
            url = it.collectionViewUrl?.substringBefore("?uo="),
            artwork = it.artworkUrl100?.replace("100x100bb", "600x600bb"),
            trackCount = it.trackCount ?: 0,
            notified = notified,
        )
    }
}
