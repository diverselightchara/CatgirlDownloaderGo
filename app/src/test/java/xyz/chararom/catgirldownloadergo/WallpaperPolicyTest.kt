package xyz.chararom.catgirldownloadergo
import org.junit.Assert.*
import org.junit.Test
class WallpaperPolicyTest {
    @Test fun staticAndFirstFrameOnly() {
        for (mime in listOf("image/png", "image/jpeg", "image/gif", "image/webp")) assertTrue(wallpaperEligible(mime))
        for (mime in listOf("video/mp4", "video/webm", "text/html")) assertFalse(wallpaperEligible(mime))
    }
    @Test fun explicitTargets() {
        assertEquals(1, wallpaperFlags("Home"))
        assertEquals(2, wallpaperFlags("Lock screen"))
        assertEquals(3, wallpaperFlags("Both"))
        assertTrue(runCatching { wallpaperFlags("unknown") }.isFailure)
    }
}
