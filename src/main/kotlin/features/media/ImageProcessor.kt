package features.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import net.coobird.thumbnailator.Thumbnails
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.max

/** Validates, resizes and re-encodes images as JPEG without metadata */

class ProcessedImage(
    val fullBytes: ByteArray,
    val thumbBytes: ByteArray,
    val width: Int,
    val height: Int,
    val mimeType: String,
) {
    val sizeBytes: Int get() = fullBytes.size
}

class ImageProcessor(
    private val maxFullSide: Int = 2048,
    private val thumbSide: Int = 400,
    private val maxPixels: Long = 30_000_000,
    private val maxSide: Int = 12_000,
    private val jpegQuality: Float = 0.85f,
    concurrency: Int = 2,
) {
    private val permits = Semaphore(concurrency)

    init {
        ImageIO.setUseCache(false)
        System.setProperty("java.awt.headless", "true")
    }

    suspend fun process(raw: ByteArray): ProcessedImage {
        return permits.withPermit {
            withContext(Dispatchers.Default) {
                processBlocking(raw)
            }
        }
    }

    private fun processBlocking(raw: ByteArray): ProcessedImage {
        if (!isJpeg(raw) && !isPng(raw)) throw UnsupportedImageException()

        val (srcWidth, srcHeight) = readDimensions(raw)
        if (srcWidth <= 0 || srcHeight <= 0) throw UnsupportedImageException()
        if (srcWidth > maxSide || srcHeight > maxSide || srcWidth.toLong() * srcHeight > maxPixels) {
            throw ImageTooLargeException()
        }

        val decoded = try {
            val builder = Thumbnails.of(ByteArrayInputStream(raw))
            if (max(srcWidth, srcHeight) > maxFullSide) builder.size(maxFullSide, maxFullSide) else builder.scale(1.0)
            builder.asBufferedImage()

        } catch (_: IOException) {
            throw UnsupportedImageException()

        } catch (_: RuntimeException) {
            throw UnsupportedImageException()
        }

        val full = flattenToRgb(decoded)
        val thumb = flattenToRgb(fit(full, thumbSide))

        return ProcessedImage(
            fullBytes = encodeJpeg(full),
            thumbBytes = encodeJpeg(thumb),
            width = full.width,
            height = full.height,
            mimeType = "image/jpeg",
        )
    }

    private fun readDimensions(raw: ByteArray): Pair<Int, Int> {
        val stream = ImageIO.createImageInputStream(ByteArrayInputStream(raw)) ?: throw UnsupportedImageException()
        stream.use { iis ->
            val reader = ImageIO.getImageReaders(iis).asSequence().firstOrNull() ?: throw UnsupportedImageException()
            try {
                reader.setInput(iis, true, true)
                return reader.getWidth(0) to reader.getHeight(0)

            } catch (_: IOException) {
                throw UnsupportedImageException()

            } finally {
                reader.dispose()
            }
        }
    }

    private fun fit(image: BufferedImage, side: Int): BufferedImage {
        val builder = Thumbnails.of(image)
        if (max(image.width, image.height) > side) builder.size(side, side) else builder.scale(1.0)
        return builder.asBufferedImage()
    }

    private fun flattenToRgb(image: BufferedImage): BufferedImage {
        val rgb = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()

        try {
            g.color = Color.WHITE
            g.fillRect(0, 0, image.width, image.height)
            g.drawImage(image, 0, 0, null)

        } finally {
            g.dispose()
        }

        return rgb
    }

    private fun encodeJpeg(image: BufferedImage): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        try {
            val params = writer.defaultWriteParam.apply {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = jpegQuality
            }
            val out = ByteArrayOutputStream()
            ImageIO.createImageOutputStream(out).use { ios ->
                writer.output = ios
                // Null metadata means no EXIF in the output
                writer.write(null, IIOImage(image, null, null), params)
            }
            return out.toByteArray()

        } finally {
            writer.dispose()
        }
    }

    private fun isJpeg(b: ByteArray): Boolean {
        return b.size > 3 &&
               b[0] == 0xFF.toByte() &&
               b[1] == 0xD8.toByte() &&
               b[2] == 0xFF.toByte()
    }

    private fun isPng(b: ByteArray): Boolean {
        return b.size > 8 &&
               b[0] == 0x89.toByte() &&
               b[1] == 0x50.toByte() &&
               b[2] == 0x4E.toByte() &&
               b[3] == 0x47.toByte() &&
               b[4] == 0x0D.toByte() &&
               b[5] == 0x0A.toByte() &&
               b[6] == 0x1A.toByte() &&
               b[7] == 0x0A.toByte()
    }
}
