package com.yojanes.vozplayer

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MediaStoreFolderTest {

    private fun tree(docId: String) =
        Uri.parse("content://com.android.externalstorage.documents/tree/" + Uri.encode(docId))

    @Test
    fun carpetaDeLaMemoriaInterna() {
        val loc = MediaStoreFolder.locate(tree("primary:Music/Pistas"))!!
        assertEquals("external_primary", loc.volume)
        assertEquals("Music/Pistas/", loc.relativePrefix)
    }

    @Test
    fun carpetaDeTarjetaSd() {
        val loc = MediaStoreFolder.locate(tree("1A2B-3C4D:Pistas boda"))!!
        assertEquals("1a2b-3c4d", loc.volume)
        assertEquals("Pistas boda/", loc.relativePrefix)
    }

    @Test
    fun raizDelAlmacenamiento() {
        assertEquals("", MediaStoreFolder.locate(tree("primary:"))!!.relativePrefix)
    }

    @Test
    fun otrosProveedoresUsanElMetodoLento() {
        assertNull(MediaStoreFolder.locate(Uri.parse("content://com.google.android.apps.docs.storage/tree/abc")))
    }

    @Test
    fun caracteresEspecialesEnLaRuta() {
        assertEquals("Music/Pistas\\_100\\%/%", MediaStoreFolder.likePattern("Music/Pistas_100%/"))
    }

    private fun e(name: String, uri: String, lyrics: String? = null) =
        MediaEntry(uri, name.substringBeforeLast('.'), "", "", name, 1000, false, lyrics, 1)

    @Test
    fun combinaIndiceConRecorrido() {
        val indexed = listOf(e("Amor indio.mp3", "content://media/1"), e("El rey.wav", "content://media/2"))
        val scanned = listOf(
            e("Amor indio.mp3", "content://doc/a", lyrics = "content://doc/a.lrc"), // letra encontrada en el recorrido
            e("El rey.wav", "content://doc/b"),
            e("Oculta.mp3", "content://doc/c"), // Android no la indexó (.nomedia)
        )
        val merged = MediaStoreFolder.mergeWithScan(indexed, scanned)
        assertEquals(3, merged.size)
        val amor = merged.first { it.displayName == "Amor indio.mp3" }
        assertEquals("content://media/1", amor.uri) // se abre por la vía rápida
        assertEquals("content://doc/a.lrc", amor.lyricsUri) // y conserva su letra
        assertEquals("content://doc/c", merged.first { it.displayName == "Oculta.mp3" }.uri)
    }
}
