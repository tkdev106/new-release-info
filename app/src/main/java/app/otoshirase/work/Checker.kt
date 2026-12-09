package app.otoshirase.work

import android.content.Context
import app.otoshirase.data.AppleCatalog
import app.otoshirase.data.Artist
import app.otoshirase.data.ArtistImages
import app.otoshirase.data.Release
import app.otoshirase.data.ReleaseDay
import app.otoshirase.data.ReleaseRules
import app.otoshirase.data.Store
import app.otoshirase.notify.Notifier
import app.otoshirase.widget.ReleaseWidget
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.delay
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

object Checker {
    /** 登録時に取り込む「最近のリリース」の範囲 */
    private const val BASELINE_DAYS = 45L
    /** 新しく見つかったものでも、これより古いものは過去作の追加登録とみなして一覧に入れない */
    private const val NEW_DAYS = 60L
    private const val GAP_MS = 3_200L

    suspend fun checkAll(ctx: Context): List<Release> {
        val fresh = mutableListOf<Release>()
        val artists = Store.state.value.artists
        var failures = 0
        artists.chunked(AppleCatalog.BATCH).forEachIndexed { i, batch ->
            if (i > 0) delay(GAP_MS)
            val found = runCatching { AppleCatalog.discographies(batch.map { it.id }) }
                .getOrElse { failures += batch.size; return@forEachIndexed }
            batch.forEach { a ->
                // カタログから消えたアーティストは、以前の 1 組ずつの問い合わせと同じく「作品なし」として扱う
                val disco = found[a.id] ?: AppleCatalog.Discography(null, emptyList())
                runCatching { fresh += checkArtist(a, disco) }.onFailure { failures++ }
            }
        }
        // 1 組も確かめられなかったのに「確認しました」と見せないため、確認日時を進めずに失敗として返す
        val allFailed = artists.isNotEmpty() && failures == artists.size
        var released = emptyList<Release>()
        Store.update { s ->
            released = ReleaseDay.due(s.releases, LocalDate.now(), ZoneId.systemDefault())
            val ids = released.map { it.id }.toSet()
            s.copy(
                lastCheck = if (allFailed) s.lastCheck else System.currentTimeMillis(),
                releases = s.releases.map { if (it.id in ids) it.copy(releaseDayNotified = true) else it },
            )
        }
        Notifier.notifyReleases(ctx, fresh + released)
        runCatching { ReleaseWidget().updateAll(ctx) }
        if (allFailed) throw IOException("どのアーティストの新譜も取得できませんでした")
        return fresh
    }

    /** @return 新着として通知すべきリリース */
    suspend fun checkArtist(a: Artist): List<Release> = checkArtist(a, AppleCatalog.discography(a.id))

    private suspend fun checkArtist(a: Artist, disco: AppleCatalog.Discography): List<Release> {
        refreshImage(a)
        val items = disco.albums
        val today = LocalDate.now()
        var fresh = emptyList<Release>()
        Store.update { s ->
            val current = s.artists.firstOrNull { it.id == a.id } ?: return@update s
            val seenBefore = s.seen[a.id]
            val baseline = seenBefore == null
            val seenSet = seenBefore?.toSet() ?: emptySet()
            val cutoff = today.minusDays(if (baseline) BASELINE_DAYS else NEW_DAYS)
            val known = s.releases.filter { it.artistId == a.id }.map { key(it) }.toMutableSet()

            val currentNames = items.mapNotNull { i -> i.artistName?.let { i.collectionId!! to it } }.toMap()
            val added = items.asSequence()
                .filter { it.collectionId !in seenSet }
                .map { AppleCatalog.toRelease(current, it, notified = false) }
                .map { r -> if (!baseline && ReleaseRules.notifyOnFind(r.date, today)) r.copy(notified = true) else r }
                .filter { r -> r.date?.let { !it.isBefore(cutoff) } ?: true }
                .filter { known.add(key(it)) } // 通常版/クリーン版などの重複を除く
                .toList()
            fresh = added.filter { it.notified }

            // Apple のカタログ上の表記（例: Hitsujibungaku → 羊文学）を表示名に使う
            val localName = items.mapNotNull { it.artistName }
                .filterNot { it.contains(" & ") || it.contains(", ") }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            val renamed = if (localName != null && localName != current.name)
                current.copy(name = localName, aliases = (current.aliases + current.name).distinct())
            else current
            // 登録時と端末の言語が変わっていても、ジャンル名を今の言語に揃える
            val updatedArtist = renamed.copy(genre = disco.artist?.primaryGenreName ?: renamed.genre)

            s.copy(
                artists = s.artists.map { if (it.id == a.id) updatedArtist else it },
                seen = s.seen + (a.id to (seenSet + items.mapNotNull { it.collectionId }).toList()),
                // 端末の言語を変えてストアが変わったときも、保存済みの作品のアーティスト名（連名を含む）を今のストアの表記に揃える
                releases = (s.releases.map { r -> if (r.artistId == a.id) r.copy(artistName = currentNames[r.id] ?: r.artistName) else r } + added)
                    .sortedWith(compareByDescending<Release> { it.releaseDate ?: "" }.thenByDescending { it.foundAt })
                    .take(400),
            )
        }
        return fresh
    }

    /** 画像がまだ無ければ取りに行く。取れなかった場合は一定期間おいてから再挑戦する */
    private suspend fun refreshImage(a: Artist) {
        val now = System.currentTimeMillis()
        if (a.image != null || now - a.imageCheckedAt < IMAGE_RETRY_MS) return
        val url = ArtistImages.fetch(a.id)
        Store.update { s ->
            s.copy(artists = s.artists.map { if (it.id == a.id) it.copy(image = url ?: it.image, imageCheckedAt = now) else it })
        }
    }

    private const val IMAGE_RETRY_MS = 7L * 24 * 60 * 60 * 1000

    private fun key(r: Release) = "${r.artistId}:${r.title.trim().lowercase()}"
}
