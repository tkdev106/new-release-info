package app.otoshirase.data

import app.otoshirase.data.AppleCatalog.Item
import org.junit.Assert.assertEquals
import org.junit.Test

class AppleCatalogGroupTest {
    private fun artist(id: Long) = Item(wrapperType = "artist", artistId = id)
    private fun album(artistId: Long, id: Long) = Item(wrapperType = "collection", artistId = artistId, collectionId = id)

    @Test
    fun `まとめて引いた結果をアーティストごとに分ける`() {
        val got = AppleCatalog.groupByArtist(
            listOf(artist(1), album(1, 10), album(1, 11), artist(2), album(2, 20)),
        )
        assertEquals(listOf(10L, 11L), got.getValue(1).albums.map { it.collectionId })
        assertEquals(listOf(20L), got.getValue(2).albums.map { it.collectionId })
    }

    @Test
    fun `共演作は作品の artistId が別人でも直前のアーティストの作品にする`() {
        val got = AppleCatalog.groupByArtist(listOf(artist(1), album(99, 10), artist(2), album(2, 20)))
        assertEquals(listOf(10L), got.getValue(1).albums.map { it.collectionId })
    }

    @Test
    fun `作品が無いアーティストも作品なしとして含める`() {
        val got = AppleCatalog.groupByArtist(listOf(artist(1), artist(2), album(2, 20)))
        assertEquals(emptyList<Item>(), got.getValue(1).albums)
    }
}
