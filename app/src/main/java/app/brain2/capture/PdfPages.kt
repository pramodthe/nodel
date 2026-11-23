package app.brain2.capture

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File

/** PDF pages as bitmaps, on the phone (Android's PdfRenderer): for reading the text and for showing the pages. */
object PdfPages {
    fun count(file: File): Int = open(file) { it.pageCount }

    /** Renders page [index] with its longest side ≤ [maxSide] px, on white (PDF pages can be transparent). */
    fun render(file: File, index: Int, maxSide: Int = 1600): Bitmap = open(file) { r ->
        r.openPage(index.coerceIn(0, r.pageCount - 1)).use { page ->
            val scale = maxSide.toFloat() / maxOf(page.width, page.height)
            val bmp = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    private fun <T> open(file: File, block: (PdfRenderer) -> T): T =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use(block) }
}
