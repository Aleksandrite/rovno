package ru.rovno.finance

import android.graphics.Bitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class ReceiptUploadTest {
    private class Sink(url: URL, val result: Int, val ack: String?) : HttpsURLConnection(url) {
        val data = ByteArrayOutputStream()
        override fun getOutputStream() = data
        override fun getResponseCode() = result
        override fun getHeaderField(name: String) = if (name == "X-Rovno-Result") ack else null
        override fun getCipherSuite() = ""
        override fun getLocalCertificates() = null
        override fun getServerCertificates() = null
        override fun usingProxy() = false
        override fun connect() {}
        override fun disconnect() {}
    }

    @Test fun onlyAcknowledgedUploadsSucceed() {
        val samples = TrainingPhotos(RuntimeEnvironment.getApplication())
        samples.allow()
        val session = samples.token!!
        samples.add(session, Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888))
        val file = samples.files().single()
        fun response(code: Int, ack: String?): Delivery {
            lateinit var sink: Sink
            val output = ReceiptTransfer { url ->
                assertEquals("$RECEIVER/v1/receipts", url.toString())
                Sink(url, code, ack).also { sink = it }
            }.send(samples, file, session)
            assertFalse(sink.instanceFollowRedirects)
            assertEquals("POST", sink.requestMethod)
            assertEquals("training-auto-v1", sink.getRequestProperty("X-Rovno-Consent"))
            assertNull(sink.getRequestProperty("Authorization"))
            assertArrayEquals(file.readBytes(),sink.data.toByteArray())
            return output
        }
        assertEquals(Delivery.RETRY,response(200,null))
        assertEquals(Delivery.RETRY,response(302,"stored"))
        assertEquals(Delivery.RETRY,response(429,null))
        assertEquals(Delivery.REJECTED,response(422,null))
        assertEquals(Delivery.SENT,response(201,"stored"))
        assertEquals(Delivery.SENT,response(200,"stored"))
        samples.revoke()
    }
}
