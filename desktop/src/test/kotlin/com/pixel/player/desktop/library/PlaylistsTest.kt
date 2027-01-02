package com.pixel.player.desktop.library

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.fakeTrack
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.moveTo
import kotlin.io.path.readLines
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class PlaylistsTest {
    @TempDir
    lateinit var temp: Path

    private lateinit var music: Path
    private lateinit var index: LibraryIndex
    private lateinit var playlists: PlaylistsImpl

    @BeforeEach
    fun open() = runBlocking {
        music = temp.toRealPath().resolve("music").createDirectories()
        index = LibraryIndex(temp.resolve("data/library.db"))
        index.addFolder(music.invariantSeparatorsPathString)
        playlists = PlaylistsImpl(index).apply { open() }
    }

    @AfterEach
    fun close() = index.close()

    private suspend fun scan() {
        LibraryScanner(index, FakeProbe(), onProgress = {}, onChange = {}).scan()
        playlists.refresh()
    }

    private suspend fun song(title: String): Track = index.tracks("", TrackSort(), TrackFilter.All).first { it.title == title }
    private suspend fun songs(vararg titles: String) = titles.map { song(it) }
    private suspend fun addSongs(vararg titles: String) {
        titles.forEachIndexed { place, title -> music.song("$title.flac", "title" to title, "artist" to "X", duration = 1000 + place) }
        scan()
    }

    private suspend fun titles(id: Long) = playlists.entries(id).map { it.track.title }
    private val only get() = playlists.state.value.all.single()

    @Test
    fun `adds a song once unless a copy is asked for`() = runBlocking<Unit> {
        addSongs("A", "B", "C")
        val id = playlists.create("Mix", songs("B"))
        assertThat(playlists.add(id, songs("A", "B", "A", "C"))).isEqualTo(2)
        assertThat(titles(id)).containsExactly("B", "A", "C").inOrder()
        assertThat(playlists.add(id, songs("B"), allowsCopies = true)).isEqualTo(1)
        assertThat(titles(id)).containsExactly("B", "A", "C", "B").inOrder()
        assertThat(playlists.entries(id).map { it.id }.toSet()).hasSize(4)
        assertThat(only.trackCount).isEqualTo(4)
        assertThat(only.durationMs).isEqualTo(1001 + 1000 + 1002 + 1001)
    }

    @Test
    fun `several songs move together and added ones land between others`() = runBlocking<Unit> {
        addSongs("A", "B", "C", "D", "E")
        val id = playlists.create("Mix", songs("A", "B", "C", "D"))
        val (a, b, c, d) = playlists.entries(id).map { it.id }
        playlists.move(id, setOf(d, b), before = a)
        assertThat(titles(id)).containsExactly("B", "D", "A", "C").inOrder()
        // In front of one of themselves: they come together where it is.
        playlists.move(id, setOf(b, a), before = a)
        assertThat(titles(id)).containsExactly("D", "B", "A", "C").inOrder()
        playlists.move(id, setOf(d), before = null)
        assertThat(titles(id)).containsExactly("B", "A", "C", "D").inOrder()
        playlists.add(id, songs("E"), before = c)
        assertThat(titles(id)).containsExactly("B", "A", "E", "C", "D").inOrder()
    }

    @Test
    fun `removed songs and a deleted playlist come back as they were`() = runBlocking<Unit> {
        addSongs("A", "B", "C", "D")
        val id = playlists.create("Mix", songs("A", "B", "C", "D"))
        val before = playlists.entries(id)
        val removed = playlists.remove(id, setOf(before[1].id, before[2].id))
        assertThat(titles(id)).containsExactly("A", "D").inOrder()
        playlists.putBack(removed)
        assertThat(playlists.entries(id)).isEqualTo(before)

        playlists.rename(id, "Other")
        playlists.delete(id)
        assertThat(playlists.state.value.all).isEmpty()
        playlists.restore(id)
        assertThat(only.name).isEqualTo("Other")
        assertThat(playlists.entries(id)).isEqualTo(before)

        playlists.delete(id)
        playlists.open()
        playlists.restore(id)
        assertThat(playlists.state.value.all).isEmpty()
    }

    @Test
    fun `songs keep their places while they are away and wherever they come back`() = runBlocking<Unit> {
        addSongs("A", "B", "C", "D")
        val id = playlists.create("Mix", songs("A", "B", "C", "D"))
        index.setFavorite(song("C").id, true)
        playlists.addPlay(song("C"))

        // A is renamed, B goes away for a while, C is moved and tagged by another app meanwhile.
        music.resolve("A.flac").moveTo(music.resolve("other").createDirectories().resolve("a.flac"))
        val b = music.resolve("B.flac").moveTo(temp.resolve("B.flac"))
        val c = music.resolve("C.flac").moveTo(temp.resolve("C.flac"))
        scan()
        assertThat(titles(id)).containsExactly("A", "D").inOrder()
        assertThat(only.awayCount).isEqualTo(2)
        b.moveTo(music.resolve("B.flac"))
        c.moveTo(music.resolve("other/c.flac"))
        music.resolve("other/c.flac").writeText("title=C\nartist=X\ngenre=Pop\nduration=1002")
        scan()
        assertThat(titles(id)).containsExactly("A", "B", "C", "D").inOrder()
        assertThat(only.awayCount).isEqualTo(0)
        assertThat(index.favorites()).containsExactly(song("C").id)
        assertThat(playlists.tracks(SmartList.MostPlayed)).containsExactly(song("C"))

        // Copied first and deleted later, as by a move to another drive.
        music.resolve("D.flac").copyTo(music.resolve("other/d.flac"), COPY_ATTRIBUTES)
        scan()
        music.resolve("D.flac").deleteExisting()
        scan()
        assertThat(titles(id)).containsExactly("A", "B", "C", "D").inOrder()
    }

    @Test
    fun `a folder that is offline or taken out and added again keeps the playlist`() = runBlocking<Unit> {
        addSongs("A", "B")
        val id = playlists.create("Mix", songs("B", "A"))
        music.moveTo(temp.resolve("unplugged"))
        scan()
        assertThat(titles(id)).containsExactly("B", "A").inOrder()
        temp.resolve("unplugged").moveTo(music)

        index.removeFolder(music.invariantSeparatorsPathString)
        scan()
        assertThat(titles(id)).isEmpty()
        playlists.open()
        index.addFolder(music.invariantSeparatorsPathString)
        scan()
        assertThat(titles(id)).containsExactly("B", "A").inOrder()
    }

    @Test
    fun `covers come from the first albums that have one`() = runBlocking<Unit> {
        for ((place, album) in listOf("1", "1", "2", "3", "4", "5").withIndex()) {
            music.song("$place.flac", "title" to "$place", "album" to album, "artist" to "X", *(if (album == "2") emptyArray() else arrayOf("cover" to "x")))
        }
        scan()
        playlists.create("Mix", songs("1", "0", "2", "3", "4", "5"))
        assertThat(only.coverTrackIds).isEqualTo(songs("1", "3", "4", "5").map { it.id })
    }

    @Test
    fun `plays make the smart lists`() = runBlocking<Unit> {
        addSongs("A", "B", "C")
        for (title in listOf("A", "B", "A", "C", "B", "A")) {
            playlists.addPlay(song(title))
            Thread.sleep(2)
        }
        assertThat(playlists.tracks(SmartList.RecentlyPlayed).map { it.title }).containsExactly("A", "B", "C").inOrder()
        assertThat(playlists.tracks(SmartList.MostPlayed).map { it.title }).containsExactly("A", "B", "C").inOrder()
        addSongs("D")
        assertThat(playlists.tracks(SmartList.RecentlyAdded).first().title).isEqualTo("D")
    }

    @Test
    fun `an exported file has paths beside the music and comes back the same`() = runBlocking<Unit> {
        music.song("Türkçe/Işık & #1 100%.flac", "title" to "Işık", "artist" to "Göksel;Sezen Aksu", duration = 61_400)
        music.song("#first.flac", "title" to "First", "artist" to "X")
        music.song("日本語.flac", "title" to "歌", "artist" to "Y")
        scan()
        val id = playlists.create("Gece şarkıları", songs("歌", "Işık", "First"))

        val inside = music.resolve("lists").createDirectories().resolve("gece.m3u8")
        playlists.exportTo(inside, id)
        assertThat(inside.readLines()).containsExactly(
            "#EXTM3U", "#PLAYLIST:Gece şarkıları",
            "#EXTINF:1,Y - 歌", "../日本語.flac",
            "#EXTINF:61,Göksel, Sezen Aksu - Işık", "../Türkçe/Işık & #1 100%.flac",
            "#EXTINF:1,X - First", "../#first.flac",
        ).inOrder()
        val besides = music.resolve("here.m3u8")
        playlists.exportTo(besides, id)
        assertThat(besides.readLines()).contains("./#first.flac")
        val outside = temp.resolve("there.m3u8")
        playlists.exportTo(outside, id)
        assertThat(outside.readLines()).contains(music.resolve("日本語.flac").toString())

        for (file in listOf(inside, besides, outside)) {
            val back = playlists.importFrom(file)
            assertThat(back.name).isEqualTo("Gece şarkıları")
            assertThat(back.missing).isEqualTo(0)
            assertThat(titles(back.id)).containsExactly("歌", "Işık", "First").inOrder()
        }
        assertThat(Files.list(music).use { files -> files.filter { ".playlist" in it.fileName.toString() }.count() }).isEqualTo(0)
    }

    @Test
    fun `an exported file also has the songs that are away`() = runBlocking<Unit> {
        addSongs("A", "B", "C")
        val id = playlists.create("Mix", songs("B", "A", "C"))
        val file = music.resolve("mix.m3u8")
        music.resolve("A.flac").deleteExisting()
        scan()
        playlists.exportTo(file, id)
        assertThat(file.readLines()).containsExactly(
            "#EXTM3U", "#PLAYLIST:Mix", "#EXTINF:1,X - B", "B.flac", "A.flac", "#EXTINF:1,X - C", "C.flac",
        ).inOrder()

        index.removeFolder(music.invariantSeparatorsPathString)
        scan()
        playlists.exportTo(file, id)
        assertThat(file.readLines()).containsExactly(
            "#EXTM3U", "#PLAYLIST:Mix", "${music.resolve("B.flac")}", "${music.resolve("A.flac")}", "${music.resolve("C.flac")}",
        ).inOrder()
    }

    @Test
    fun `finds songs by the absolute paths of every system`() {
        fun track(path: String) = fakeTrack(1).copy(path = path)
        fun find(folder: String, location: String, vararg paths: String) =
            SongFinder(folder, paths.map(::track)).find(PlaylistFile.Entry(location, "", 0))?.path

        val song = "C:/Users/Me/Music/Abba/01.flac"
        for (location in listOf("C:\\Users\\Me\\Music\\Abba\\01.flac", "c:/users/me/music/abba/01.flac", "file:///C:/Users/Me/Music/Abba/01.flac", "\\Users\\Me\\Music\\Abba\\01.flac", "..\\Music\\Abba\\01.flac")) {
            assertWithMessage(location).that(find("C:/Users/Me/Lists", location, "D:/Abba/01.flac", song)).isEqualTo(song)
        }
        val shared = "//server/music/Abba/01.flac"
        assertThat(find("C:/", "\\\\server\\music\\Abba\\01.flac", "/music/Abba/01.flac", shared)).isEqualTo(shared)
        // Where cases make two files of it, the one that is meant comes first.
        assertThat(find("/music", "abba.flac", "/music/Abba.flac", "/music/abba.flac")).isEqualTo("/music/abba.flac")
        assertThat(find("/music", "ABBA.flac", "/music/Abba.flac")).isEqualTo("/music/Abba.flac")
    }

    @Test
    fun `reads what other apps write`() = runBlocking<Unit> {
        music.song("Beyoncé/Lemonade/01.flac", "title" to "Pray You Catch Me", "artist" to "Beyoncé", duration = 196_000)
        music.song("Abba/Gold/01.flac", "title" to "Dancing Queen", "artist" to "ABBA", duration = 230_000)
        music.song("Abba/Live/01.flac", "title" to "Waterloo", "artist" to "ABBA", duration = 166_000)
        scan()
        val file = temp.resolve("Günlük.m3u")
        val decomposed = "Beyonce\u0301"
        file.writeText(
            """
            |#EXTM3U
            |C:\Music\$decomposed\Lemonade\01.flac
            |file://localhost${music.toUri().rawPath.trimEnd('/')}/Abba/Gold/01.flac
            |#EXTINF:170,ABBA - Waterloo
            |/storage/0000/whatever.mp3
            |#EXTINF:200,Nobody - Nothing
            |elsewhere/01.flac
            """.trimMargin().replace("\n", "\r\n"),
        )
        val result = playlists.importFrom(file)
        assertThat(titles(result.id)).containsExactly("Pray You Catch Me", "Dancing Queen", "Waterloo").inOrder()
        assertThat(result.name).isEqualTo("Günlük")
        assertThat(result.missing).isEqualTo(1)

        file.writeBytes("music/Beyoncé/Lemonade/01.flac".toByteArray(Charset.forName("windows-1252")))
        assertThat(playlists.importFrom(file).added).isEqualTo(1)
    }
}
