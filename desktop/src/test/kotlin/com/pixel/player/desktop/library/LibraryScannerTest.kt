package com.pixel.player.desktop.library

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.engine.MediaProbe
import com.pixel.player.desktop.engine.ProbeResult
import com.pixel.player.desktop.model.Track
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.deleteRecursively
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.moveTo
import kotlin.io.path.setLastModifiedTime
import kotlin.io.path.writeText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class LibraryScannerTest {
    @TempDir
    lateinit var temp: Path

    private val probe = FakeProbe()
    private lateinit var music: Path
    private lateinit var index: LibraryIndex

    @BeforeEach
    fun open() = runBlocking {
        music = temp.resolve("music").createDirectories()
        index = LibraryIndex(temp.resolve("data/library.db"))
        index.addFolder(music.invariantSeparatorsPathString)
    }

    @AfterEach
    fun close() = index.close()

    private suspend fun scan() {
        probe.probed.clear()
        LibraryScanner(index, probe, onProgress = {}, onChange = {}).scan()
    }

    private suspend fun tracks(query: String = "", sort: TrackSort = TrackSort(), filter: TrackFilter = TrackFilter.All) =
        index.tracks(query, sort, filter)

    private fun List<Track>.titles() = map { it.title }

    @Test
    fun `reads only what is new or changed`() = runBlocking<Unit> {
        music.song("a.flac", "title" to "A")
        music.song("b.flac", "title" to "B")
        scan()
        val before = tracks()
        index.setFavorite(before[0].id, true)

        scan()
        assertThat(probe.probed).isEmpty()

        music.song("a.flac", "title" to "A, retagged")
        music.song("c.flac", "title" to "C")
        scan()
        assertThat(probe.probed).containsExactly("a.flac", "c.flac")
        val after = tracks()
        assertThat(after.titles()).containsExactly("A, retagged", "B", "C").inOrder()
        assertThat(after.take(2).map { it.id }).isEqualTo(before.map { it.id })
        assertThat(after[0].addedAtMs).isEqualTo(before[0].addedAtMs)
        assertThat(index.favorites()).containsExactly(before[0].id)
    }

    @Test
    fun `skips hidden and broken files`() = runBlocking<Unit> {
        music.song("good.flac", "title" to "Good")
        music.song("._good.flac", "title" to "Resource fork")
        music.song(".trash/old.flac", "title" to "Hidden")
        val broken = music.resolve("broken.flac").apply { writeText("noise") }
        scan()
        assertThat(probe.probed).containsExactly("good.flac", "broken.flac")
        assertThat(tracks().titles()).containsExactly("Good")

        scan()
        assertThat(probe.probed).isEmpty()

        music.song(broken.fileName.toString(), "title" to "Repaired")
        scan()
        assertThat(tracks().titles()).containsExactly("Good", "Repaired")
    }

    @Test
    fun `forgets removed files but not those of a missing drive`() = runBlocking<Unit> {
        val drive = temp.resolve("drive").createDirectories()
        index.addFolder(drive.invariantSeparatorsPathString)
        drive.song("a.flac", "title" to "On the drive")
        val removed = music.song("b.flac", "title" to "Removed")
        scan()
        val favorite = tracks("removed").single().id
        index.setFavorite(favorite, true)

        removed.deleteExisting()
        drive.moveTo(temp.resolve("unplugged"))
        scan()
        assertThat(tracks().titles()).containsExactly("On the drive")
        assertThat(index.favorites()).isEmpty()

        music.song("b.flac", "title" to "Removed")
        index.removeFolder(drive.invariantSeparatorsPathString)
        scan()
        assertThat(tracks().titles()).containsExactly("Removed")
        assertThat(index.favorites()).containsExactly(tracks().single().id)
        assertThat(tracks().single().id).isNotEqualTo(favorite)
    }

    @Test
    fun `a drive that goes away while it is read is read again when it is back`() = runBlocking<Unit> {
        music.song("a.flac", "title" to "A")
        scan()
        val before = tracks()
        music.song("a.flac", "title" to "A, retagged")
        music.song("b.flac", "title" to "B")

        val unplugged = temp.resolve("unplugged")
        val leaving = object : MediaProbe by probe {
            @Synchronized
            override fun probe(path: String): ProbeResult? {
                if (Files.exists(music)) music.moveTo(unplugged)
                return null
            }
        }
        LibraryScanner(index, leaving, onProgress = {}, onChange = {}).scan()
        assertThat(tracks()).isEqualTo(before)

        unplugged.moveTo(music)
        scan()
        assertThat(tracks().titles()).containsExactly("A, retagged", "B").inOrder()
        assertThat(tracks().first().id).isEqualTo(before.single().id)
    }

    /** Windows knows no such permissions. */
    @DisabledOnOs(OS.WINDOWS)
    @Test
    fun `never opens hidden folders and the libraries of other apps`() {
        music.song("a.flac", "title" to "A")
        val closed = listOfNotNull("Music/Music Library.musiclibrary".takeIf { Host.isMac }, ".hidden").map { music.resolve(it) }
        closed.forEach { it.song("b.flac", "title" to "B") }
        val permissions = Files.getPosixFilePermissions(music)
        closed.forEach { Files.setPosixFilePermissions(it, emptySet()) }
        try {
            val found = findMusic(music.invariantSeparatorsPathString) {}
            assertThat(found.files.map { it.path }).containsExactly("${music.invariantSeparatorsPathString}/a.flac")
            assertThat(found.unreadable).isEmpty()
        } finally {
            closed.forEach { Files.setPosixFilePermissions(it, permissions) }
        }
    }

    @Test
    fun `leaves the folders at once when nobody waits any more`() {
        repeat(20) { music.song("$it/a.flac", "title" to "A") }
        var looks = 0
        assertThrows<CancellationException> {
            findMusic(music.invariantSeparatorsPathString) { if (++looks == 5) throw CancellationException() }
        }
        assertThat(looks).isEqualTo(5)
    }

    @Test
    fun `a moved file keeps its id and favorite`() = runBlocking<Unit> {
        val file = music.song("new/a.flac", "title" to "A")
        scan()
        val before = tracks().single()
        index.setFavorite(before.id, true)

        file.moveTo(music.resolve("sorted").createDirectories().resolve("01 a.flac"))
        scan()
        val after = tracks().single()
        assertThat(after.id).isEqualTo(before.id)
        assertThat(after.path).endsWith("sorted/01 a.flac")
        assertThat(after.addedAtMs).isEqualTo(before.addedAtMs)
        assertThat(index.favorites()).containsExactly(before.id)
    }

    @Test
    fun `a file that only looks moved is another song`() = runBlocking<Unit> {
        val time = FileTime.fromMillis(1_700_000_000_000)
        val old = music.song("old.flac", "title" to "One", duration = 1000).apply { setLastModifiedTime(time) }
        scan()
        val before = tracks().single()

        old.deleteExisting()
        music.song("new.flac", "title" to "Two", duration = 2000).setLastModifiedTime(time)
        scan()
        assertThat(tracks().titles()).containsExactly("Two")
        assertThat(tracks().single().id).isNotEqualTo(before.id)
    }

    @Test
    fun `follows the cover image of a folder`() = runBlocking<Unit> {
        music.song("album/a.flac", "title" to "A")
        scan()
        assertThat(tracks().single().hasCover).isFalse()

        val cover = music.resolve("album/Folder.JPG").apply { writeText("image") }
        scan()
        assertThat(probe.probed).isEmpty()
        assertThat(tracks().single().hasCover).isTrue()

        cover.deleteExisting()
        scan()
        assertThat(tracks().single().hasCover).isFalse()
    }

    @Test
    fun `a folder in another one counts once and can be taken out`() = runBlocking<Unit> {
        music.song("rock/a.flac", "title" to "A")
        index.addFolder(music.resolve("rock").invariantSeparatorsPathString)
        scan()
        assertThat(probe.probed).containsExactly("a.flac")

        index.removeFolder(music.resolve("rock").invariantSeparatorsPathString)
        scan()
        assertThat(tracks().titles()).containsExactly("A")
    }

    @Test
    fun `finds names without their accents`() = runBlocking<Unit> {
        music.song("1.flac", "title" to "Işık", "artist" to "Göksel", "album" to "Körebe", "genre" to "Türkçe Pop")
        music.song("2.flac", "title" to "Halo", "artist" to "Beyoncé", "album" to "I Am... 100%")
        scan()
        assertThat(tracks("isik").titles()).containsExactly("Işık")
        assertThat(tracks("IŞIK gok").titles()).containsExactly("Işık")
        assertThat(tracks("turkce korebe").titles()).containsExactly("Işık")
        assertThat(tracks("beyonce").titles()).containsExactly("Halo")
        assertThat(tracks("100%").titles()).containsExactly("Halo")
        assertThat(tracks("beyonce isik")).isEmpty()
        assertThat(index.artists("goks").map { it.name }).containsExactly("Göksel")
        assertThat(index.albums("korebe goksel").map { it.title }).containsExactly("Körebe")
    }

    @Test
    fun `sorts by every column with albums in order`() = runBlocking<Unit> {
        fun add(name: String, title: String, artist: String, album: String, track: Int, year: Int, duration: Int) =
            music.song(
                name, "title" to title, "artist" to artist, "album_artist" to artist, "album" to album,
                "track" to "$track", "date" to "$year", duration = duration,
            )
        add("1.flac", "élan", "Zed", "First", track = 2, year = 2001, duration = 3000)
        add("2.flac", "Zebra", "Zed", "First", track = 1, year = 2001, duration = 1000)
        add("3.flac", "apple", "Ábel", "Second", track = 1, year = 2010, duration = 2000)
        scan()

        suspend fun order(column: TrackColumn, descending: Boolean = false) = tracks(sort = TrackSort(column, descending)).titles()
        assertThat(order(TrackColumn.Title)).containsExactly("apple", "élan", "Zebra").inOrder()
        assertThat(order(TrackColumn.Title, descending = true)).containsExactly("Zebra", "élan", "apple").inOrder()
        assertThat(order(TrackColumn.Artist)).containsExactly("apple", "Zebra", "élan").inOrder()
        assertThat(order(TrackColumn.Artist, descending = true)).containsExactly("Zebra", "élan", "apple").inOrder()
        assertThat(order(TrackColumn.Album)).containsExactly("Zebra", "élan", "apple").inOrder()
        assertThat(order(TrackColumn.Year, descending = true)).containsExactly("apple", "Zebra", "élan").inOrder()
        assertThat(order(TrackColumn.Duration)).containsExactly("Zebra", "apple", "élan").inOrder()
        assertThat(order(TrackColumn.TrackNumber)).containsExactly("apple", "Zebra", "élan").inOrder()
    }

    @Test
    fun `lists albums and every artist of a credit`() = runBlocking<Unit> {
        music.song("hits/1.flac", "title" to "1", "artist" to "Queen & David Bowie", "album" to "Hits", "date" to "1981")
        music.song("hits/2.flac", "title" to "2", "artist" to "ABBA", "album" to "Hits", "date" to "1992", "cover" to "x")
        music.song("abba/1.flac", "title" to "3", "artist" to "abba", "album" to "Hits", "album_artist" to "ABBA")
        scan()

        val albums = index.albums("")
        assertThat(albums.map { it.artist }).containsExactly("ABBA", "Various Artists").inOrder()
        assertThat(albums.map { it.trackCount }).containsExactly(1, 2).inOrder()
        assertThat(albums[1].year).isEqualTo(1992)
        assertThat(albums[1].coverTrackId).isEqualTo(tracks("2").single().id)
        assertThat(tracks(filter = TrackFilter.OfAlbum(albums[1].id)).titles()).containsExactly("1", "2")

        val artists = index.artists("")
        assertThat(artists.map { it.name.lowercase() }).containsExactly("abba", "david bowie", "queen").inOrder()
        assertThat(artists[0].trackCount to artists[0].albumCount).isEqualTo(2 to 2)
        assertThat(tracks(filter = TrackFilter.OfArtist("David Bowie")).titles()).containsExactly("1")
    }

    /** Windows knows no such permissions. */
    @DisabledOnOs(OS.WINDOWS)
    @Test
    fun `a folder that can not be listed keeps its songs`() = runBlocking<Unit> {
        music.song("locked/a.flac", "title" to "A")
        scan()
        val locked = music.resolve("locked")
        val permissions = Files.getPosixFilePermissions(locked)
        Files.setPosixFilePermissions(locked, emptySet())
        try {
            scan()
        } finally {
            Files.setPosixFilePermissions(locked, permissions)
        }
        assertThat(tracks().titles()).containsExactly("A")
        @OptIn(kotlin.io.path.ExperimentalPathApi::class)
        locked.deleteRecursively()
        scan()
        assertThat(tracks()).isEmpty()
    }
}
