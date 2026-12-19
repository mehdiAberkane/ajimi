package app.ajimi.ui.components

import androidx.compose.ui.graphics.ImageBitmap
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

/** Les vignettes décodées sont gardées par empreinte et par taille (AJI-50). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThumbnailCacheTest {
    @Test
    fun aThumbnailIsKeptPerPhotoAndSize() {
        val small = ImageBitmap(8, 8)
        val other = ImageBitmap(8, 8)
        val key = ThumbnailCache.key("a".repeat(64), 256)
        ThumbnailCache[key] = small
        ThumbnailCache[ThumbnailCache.key("b".repeat(64), 256)] = other

        assertSame(small, ThumbnailCache[key])
        assertNotSame(small, ThumbnailCache[ThumbnailCache.key("b".repeat(64), 256)])
        assertNull(ThumbnailCache[ThumbnailCache.key("a".repeat(64), 128)])
    }
}
