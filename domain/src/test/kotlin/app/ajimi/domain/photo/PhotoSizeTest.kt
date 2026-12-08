package app.ajimi.domain.photo

import kotlin.test.Test
import kotlin.test.assertEquals

class PhotoSizeTest {
    @Test
    fun `large photos are scaled down, small ones are kept`() {
        assertEquals(PhotoSize.Size(1600, 1200), PhotoSize.fit(4000, 3000))
        assertEquals(PhotoSize.Size(900, 1600), PhotoSize.fit(2250, 4000))
        assertEquals(PhotoSize.Size(800, 600), PhotoSize.fit(800, 600))
        assertEquals(PhotoSize.Size(1600, 1), PhotoSize.fit(10_000, 2))
    }

    @Test
    fun `thumbnails are sampled by powers of two`() {
        assertEquals(4, PhotoSize.sampleSize(1600, 1200, 256))
        assertEquals(1, PhotoSize.sampleSize(300, 300, 256))
    }
}
