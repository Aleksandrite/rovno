package ru.rovno.finance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import zxingcpp.BarcodeReader
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.IOException


internal object ReceiptImage {
    @Synchronized
    private fun model(context: Context): File {
        val root = File(context.noBackupFilesDir, "ocr")
        val dir = File(root, "tessdata").apply { mkdirs() }
        val model = File(dir, "rus.traineddata")
        if (!model.isFile || model.length() != 3861738L) {
            val tmp = File.createTempFile("rus", ".part", dir)
            try {
                context.assets.open("rus.traineddata").use { src ->
                    tmp.outputStream().use { src.copyTo(it) }
                }
                if (!tmp.renameTo(model)) throw IOException()
            } finally { tmp.delete() }
        }
        return root
    }

    fun recognize(context: Context, image: Bitmap): String {
        val data = model(context)
        val api = TessBaseAPI()
        try {
            if (!api.init(data.absolutePath, "rus", TessBaseAPI.OEM_LSTM_ONLY)) throw IOException()
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
            api.setImage(image)
            return api.getUTF8Text().orEmpty()
        } finally { api.recycle() }
    }

    fun decode(file: File): Bitmap {
        val path = file.absolutePath
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        val w = options.outWidth
        val h = options.outHeight
        if (w <= 0 || h <= 0 || w > 50000 || h > 50000) throw IOException()
        var sample = 1
        while ((w.toLong() / sample) * (h / sample) > 4_800_000L || maxOf(w,h) / sample > 5200) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        val orientation = try {
            ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        } catch (_: IOException) { 1 }
        val bitmap = BitmapFactory.decodeFile(path, options) ?: throw IOException()
        if (orientation !in 2..8) return bitmap
        val rotation = Matrix()
        when (orientation) {
            2 -> rotation.setScale(-1f, 1f)
            3 -> rotation.setRotate(180f)
            4 -> rotation.setScale(1f, -1f)
            5 -> { rotation.setRotate(90f); rotation.postScale(-1f, 1f) }
            6 -> rotation.setRotate(90f)
            7 -> { rotation.setRotate(-90f); rotation.postScale(-1f, 1f) }
            8 -> rotation.setRotate(-90f)
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, rotation, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    }

    private fun nativeCode(image: Bitmap): String? {
        return try {
            val reader = BarcodeReader(BarcodeReader.Options(
                formats = setOf(BarcodeReader.Format.QR_CODE), tryHarder = true, tryRotate = true,
                tryDownscale = true, tryInvert = true, textMode = BarcodeReader.TextMode.PLAIN
            ))
            reader.read(image).firstNotNullOfOrNull { it.text?.takeIf { data -> qrTotal(data) != null } }
        } catch (_: LinkageError) {
            // The JVM tests and some devices cannot load the optional native scanner.
            null
        } catch (_: RuntimeException) { null }
    }

    private fun javaCode(gray: ByteArray, width: Int, height: Int): String? {
        val raw = PlanarYUVLuminanceSource(gray, width, height, 0, 0, width, height, false)
        val reader = QRCodeReader()
        for (strategy in listOf(HybridBinarizer(raw), GlobalHistogramBinarizer(raw))) {
            try {
                val text = reader.decode(BinaryBitmap(strategy), mapOf(DecodeHintType.TRY_HARDER to true)).text
                if (qrTotal(text) != null) return text
            } catch (_: ReaderException) { /* Another threshold can recover a faded print. */ }
            catch (_: IllegalArgumentException) { /* Bad geometry. Continue with the next region. */ }
        }
        return null
    }

    private fun code(image: Bitmap, raster: ReceiptRaster, decodeQr: (Bitmap) -> String?): String? {
        if (minOf(image.width, image.height) < 40) return null
        decodeQr(image)?.let { return it }
        javaCode(raster.gray, raster.w, raster.h)?.let { return it }
        // On compressed screenshots a module can be less than two pixels wide.
        // Try interpolation before binarization and bound the extra bitmap size.
        for ((scale,filter) in listOf(2 to true,2 to false,3 to true)) {
            if (raster.w.toLong()*raster.h*scale*scale > 2_500_000L) break
            val larger=Bitmap.createScaledBitmap(image,raster.w*scale,raster.h*scale,filter)
            try {
                decodeQr(larger)?.let { return it }
            } finally { larger.recycle() }
        }
        val b = raster.paper
        val lower = ReceiptRaster.Box(b.x, b.y+b.height/2, b.width, b.height/2)
        for (box in listOf(lower,b)) {
            val data = raster.forCode(box, (box.width/40).coerceIn(6,40), 12)
            javaCode(data,box.width,box.height)?.let { return it }
        }
        return null
    }

    data class Scan(val text: String, val code: String?,
                    val receipt: Receipt = ReceiptReader.enrich(parseReceipt(text,code?.let(::qrTotal)),text,code)) {
        val balanced = receipt.total != null && receipt.items.isNotEmpty() && !receipt.mismatch
    }

    // Two noisy readings may agree on the amount paid, but not the original unit
    // price. For a single piece, its effective price is exactly the printed sum.
    // Keep an independently confirmed discount and never infer a rounded unit price.
    private fun reconcile(selected: Scan, others: List<Scan>): Scan {
        val result = selected.receipt
        val comparable = others.map { it.receipt }.filter {
            it.items.size == result.items.size && it.items.zip(result.items).all { (a,b) ->
                a.cost.compareTo(b.cost) == 0 && a.quantity.compareTo(b.quantity) == 0
            }
        }
        if (comparable.isEmpty()) return selected
        val products = result.items.mapIndexed { i, product ->
            val candidates = comparable.map { it.items[i] } + product
            val priced = if (product.quantity.compareTo(java.math.BigDecimal.ONE) == 0 &&
                product.receiptCost != null && candidates.none { it !== product && it.price.compareTo(product.price) == 0 })
                product.copy(price = product.cost, receiptCost = null) else product
            val name = candidates.minBy { nameNoise(it.name) }.name
            priced.copy(name = name)
        }
        return selected.copy(receipt = result.copy(items = products))
    }

    private val erraticCase = Regex("[а-яё][А-ЯЁ]")
    private val damagedWord = Regex("[а-яё][0-9][а-яё]|[0-9][а-яё][А-ЯЁ]|[0-9][оО][а-яё]|[_|]")
    private fun nameNoise(title: String) =
        3 * erraticCase.findAll(title).count() + 2 * damagedWord.findAll(title).count()

    fun scan(image: Bitmap, read: (Bitmap) -> String,
             layout: ((ReceiptRaster) -> String)? = null, onCode: (Boolean) -> Unit = {},
             decodeQr: (Bitmap) -> String? = ::nativeCode): Scan {
        val w = image.width
        val h = image.height
        if (minOf(w,h) < 32) throw IOException()
        val pixels = IntArray(w*h)
        image.getPixels(pixels, 0, w, 0, 0, w, h)
        val raster = ReceiptRaster(w,h,pixels)
        val qr = code(image,raster,decodeQr)
        onCode(qr!=null)
        if (layout!=null) {
            val text=try { layout(raster).take(60000) }
                catch (_: Exception) { null }
                catch (_: LinkageError) { null }
            if (text!=null || refundQr(qr)) {
                val result=ReceiptReader.enrich(PrintedReceipt.read(text.orEmpty(),qr),text.orEmpty(),qr)
                if (result.total!=null || result.items.isNotEmpty() || result.refund) return Scan(text.orEmpty(),qr,result)
            }
        }
        fun recognize(photo: Bitmap): Scan {
            return try {
                val text=read(photo).take(60000)
                if(layout==null) Scan(text,qr) else Scan(text,qr,ReceiptReader.enrich(PrintedReceipt.read(text,qr),text,qr))
            }
            catch (e: Exception) { if (qr != null) Scan("",qr) else throw e }
        }
        fun processed(stretch: Double, offset: Int, contrast: Int): Scan {
            val normalized = raster.forText(stretch,offset,contrast)
            val photo = Bitmap.createBitmap(normalized.pixels,normalized.width,normalized.height,Bitmap.Config.ARGB_8888)
            return try { recognize(photo) } finally { photo.recycle() }
        }

        // Do not penalize clean screenshots. Retry low-confidence photos with different
        // character widths and contrast, keeping complete readings rather than mixing prices.
        val cropped = raster.paper != raster.full
        val first = if (cropped) processed(1.58,36,3) else recognize(image)
        if (first.balanced || (qr != null && first.text.isBlank())) return first
        val second = processed(1.48,33,5)
        if (second.balanced) return reconcile(second,listOf(first))
        val third = if (cropped) processed(1.49,33,3) else processed(1.08,30,4)
        if (third.balanced) return reconcile(third,listOf(first,second))
        return listOf(first,second,third).maxBy {
            (if (it.receipt.total != null) 1000 else 0) + it.receipt.items.size
        }
    }
}
