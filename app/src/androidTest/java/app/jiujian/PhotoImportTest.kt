package app.jiujian

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PhotoImportTest {
    @Test fun jpegFillByteBeforeExifPreservesClockwiseRotation() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("orientation", ".jpg", cache)
        val photo = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888)
        val jpeg = try {
            photo.eraseColor(Color.BLUE)
            android.graphics.Canvas(photo).drawRect(0f, 0f, 40f, 40f, android.graphics.Paint().apply {
                color = Color.RED
            })
            file.outputStream().use { assertTrue(photo.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            file.readBytes()
        } finally {
            photo.recycle()
            file.delete()
        }

        // A camera may insert 0xFF fill bytes between SOI and the first segment.
        val padded = jpeg.copyOfRange(0, 2) + 0xff.toByte() + jpeg.copyOfRange(2, jpeg.size)
        val compact = compactPhoto(padded, avatar = false)
        val result = requireNotNull(BitmapFactory.decodeByteArray(compact, 0, compact.size))
        try {
            assertEquals(40, result.width)
            assertEquals(80, result.height)
            assertTrue(Color.red(result.getPixel(20, 20)) > 200)
            assertTrue(Color.blue(result.getPixel(20, 60)) > 200)
        } finally {
            result.recycle()
        }
    }
}
