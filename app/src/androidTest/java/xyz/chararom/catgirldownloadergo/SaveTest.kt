package xyz.chararom.catgirldownloadergo
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import android.content.Context
import java.io.ByteArrayOutputStream
@RunWith(AndroidJUnit4::class)
class SaveTest {
    private fun picture(): Picture {
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        return Picture(output.toByteArray(), bitmap, "test.png", "image/png", "", "", "catgirl")
    }
    @Test fun rollbackAndExactBytes() {
        val p = picture()
        for(failure in listOf("none", "write", "publish")) {
            val events = mutableListOf<String>()
            var stored = byteArrayOf()
            val sink = object : SaveSink {
                override fun insert(filename: String, mime: String): Uri { events.add("insert"); assertEquals("test.png", filename); assertEquals("image/png", mime); return Uri.parse("content://test/1") }
                override fun write(uri: Uri, bytes: ByteArray) { events.add("write"); stored = bytes.copyOf(); if(failure == "write") error("write failed") }
                override fun publish(uri: Uri) { events.add("publish"); if(failure == "publish") error("publish failed") }
                override fun delete(uri: Uri) { events.add("delete") }
            }
            assertEquals(failure == "none", runCatching { saveWithSink(p, sink) }.isSuccess)
            assertArrayEquals(p.bytes, stored)
            assertEquals(if(failure == "none") "publish" else "delete", events.last())
        }
    }
    @Test fun mediaStoreRoundTrip() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val p = picture()
        val uri = savePicture(context, p)
        try { assertArrayEquals(p.bytes, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }) }
        finally { context.contentResolver.delete(uri, null, null) }
    }
    @Test fun settings() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("preferences", Context.MODE_PRIVATE).edit().clear().commit()
        val store = SettingsStore(context)
        assertEquals(Preferences(), store.read())
        assertEquals(1, store.write(Preferences(interval = 0)).interval)
        assertEquals(1, store.read().interval)
        assertTrue(runCatching { store.write(Preferences(tags = "rating:e")) }.isFailure)
        assertEquals(1, store.read().interval)
        context.getSharedPreferences("preferences", Context.MODE_PRIVATE).edit().putString("source", "unknown").commit()
        assertEquals(Preferences(), store.read())
    }
}
