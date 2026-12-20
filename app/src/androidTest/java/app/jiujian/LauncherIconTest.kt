package app.jiujian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconTest {
    @Test fun loadLauncherArtwork() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val icon = context.packageManager.getApplicationIcon(context.packageName) as AdaptiveIconDrawable
        val color = render(icon, "launcher")
        val sun = color.getPixel(132, 100)
        assertTrue(Color.alpha(sun) == 255 && Color.red(sun) > Color.green(sun))
        if (Build.VERSION.SDK_INT >= 33) {
            val mono = render(checkNotNull(icon.monochrome), "launcher-mono")
            assertTrue(Color.alpha(mono.getPixel(120, 84)) > 0)
            assertTrue(Color.alpha(mono.getPixel(108, 60)) == 0)
        }
    }

    private fun render(drawable: Drawable, name: String): Bitmap {
        val image = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, image.width, image.height)
        drawable.draw(Canvas(image))
        val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        if (dir != null) File(dir, "$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        return image
    }
}
