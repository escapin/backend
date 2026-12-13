package features.media

import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Tests for image validation and processing: formats, size limits, resizing and transparency */

class ImageProcessorTest {
    private val processor = ImageProcessor()

    private fun image(width: Int, height: Int, type: Int = BufferedImage.TYPE_INT_RGB, format: String = "png"): ByteArray {
        val img = BufferedImage(width, height, type)
        val out = ByteArrayOutputStream()
        ImageIO.write(img, format, out)
        return out.toByteArray()
    }

    private fun decode(bytes: ByteArray): BufferedImage = ImageIO.read(ByteArrayInputStream(bytes))

    @Test
    fun `big png is resized to 2048 and turned into jpeg`() = runBlocking {
        val result = processor.process(image(3000, 1500))
        assertEquals(2048, result.width)
        assertEquals(1024, result.height)
        assertEquals("image/jpeg", result.mimeType)
        assertEquals(result.fullBytes.size, result.sizeBytes)
        assertTrue(result.fullBytes.take(3) == listOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
    }

    @Test
    fun `thumbnail fits in 400 pixels`() = runBlocking {
        val result = processor.process(image(3000, 1500))
        val thumb = decode(result.thumbBytes)
        assertEquals(400, maxOf(thumb.width, thumb.height))
    }

    @Test
    fun `small image is not enlarged`() = runBlocking {
        val result = processor.process(image(100, 50))
        assertEquals(100, result.width)
        assertEquals(50, result.height)
    }

    @Test
    fun `jpeg input is accepted`() = runBlocking {
        val result = processor.process(image(200, 100, format = "jpg"))
        assertEquals(200, result.width)
    }

    @Test
    fun `transparent png is drawn on a white background`() = runBlocking {
        val result = processor.process(image(20, 20, type = BufferedImage.TYPE_INT_ARGB))
        val pixel = decode(result.fullBytes).getRGB(10, 10)
        val red = (pixel shr 16) and 0xFF
        val green = (pixel shr 8) and 0xFF
        val blue = pixel and 0xFF
        assertTrue(red > 245 && green > 245 && blue > 245, "pixel was $red,$green,$blue")
    }

    @Test
    fun `text file is refused`() {
        assertFailsWith<UnsupportedImageException> { runBlocking { processor.process("hello world, not an image".toByteArray()) } }
    }

    @Test
    fun `empty file is refused`() {
        assertFailsWith<UnsupportedImageException> { runBlocking { processor.process(ByteArray(0)) } }
    }

    @Test
    fun `gif is refused even with a valid image inside`() {
        assertFailsWith<UnsupportedImageException> { runBlocking { processor.process(image(10, 10, format = "gif")) } }
    }

    @Test
    fun `png signature followed by garbage is refused`() {
        val fake = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4, 5, 6, 7, 8)
        assertFailsWith<UnsupportedImageException> { runBlocking { processor.process(fake) } }
    }

    @Test
    fun `truncated png is refused`() {
        val truncated = image(100, 100).copyOf(40)
        assertFailsWith<UnsupportedImageException> { runBlocking { processor.process(truncated) } }
    }

    @Test
    fun `one side above 12000 pixels is refused`() {
        assertFailsWith<ImageTooLargeException> { runBlocking { processor.process(image(12_001, 1)) } }
    }

    @Test
    fun `too many pixels is refused`() {
        val small = ImageProcessor(maxPixels = 100)
        assertFailsWith<ImageTooLargeException> { runBlocking { small.process(image(20, 20)) } }
    }
}
