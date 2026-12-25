package com.vibepad

import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.LuminanceSource
import com.google.zxing.common.HybridBinarizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectionQrTest {
    @Test fun acceptsManualIpOrCompleteAgentAddressWithoutDuplicatingThePort() {
        listOf(" 192.168.001.023 ", "192.168.1.23:8765", "ws://192.168.1.23:8765/vibepad/",
            "http://192.168.1.23/").forEach {
            assertEquals("192.168.1.23", parseComputerAddress(it))
        }
    }

    @Test fun invalidManualAddressCannotReplaceTheCurrentConnection() {
        listOf("", "192.168.1", "192.168.1.256", "192.168.1.1:8765:8765", "192.168.1.1:80",
            "ws://192.168.1.1/other", "localhost", "https://192.168.1.1", "8.8.8.8").forEach {
            assertNull(it, parseComputerAddress(it))
        }
    }

    @Test fun acceptsPrivateLanAddressesAndNormalizesOctets() {
        listOf("192.168.1.23", "10.1.2.3", "172.16.1.2", "172.31.255.254").forEach {
            assertEquals(it, parseConnectionQr("vibepad://connect?host=$it&port=8765&v=1"))
        }
        assertEquals("192.168.1.23", parseConnectionQr("vibepad://connect?v=1&host=192.168.001.023&port=8765"))
    }

    @Test fun rejectsUnrelatedMalformedAndUnsupportedCodes() {
        listOf(
            "https://example.com", "192.168.1.23", "vibepad://connect", "vibepad://other?host=192.168.1.23&port=8765&v=1",
            "vibepad://connect?host=192.168.1.23&port=80&v=1", "vibepad://connect?host=192.168.1.23&port=8765&v=2",
            "vibepad://connect?host=192.168.1.23&host=10.1.2.3&port=8765&v=1",
            "vibepad://connect?host=192.168.1.23&port=8765&v=1&token=unexpected",
            "vibepad://connect?host=%ZZ&port=8765&v=1", "vibepad://connect?host=192.168.1.23&port=8765&v=1#fragment",
            "vibepad://user@connect?host=192.168.1.23&port=8765&v=1"
        ).forEach { assertNull(it, parseConnectionQr(it)) }
    }

    @Test fun rejectsNonLanAndInvalidIpAddresses() {
        listOf("8.8.8.8", "127.0.0.1", "169.254.1.2", "172.15.1.2", "172.32.1.2", "192.168.1.256", "192.168.1", "192.168.-1.2", "localhost", "::1").forEach {
            val content = "vibepad://connect?host=$it&port=8765&v=1"
            assertNull(content, parseConnectionQr(content))
        }
    }

    @Test fun decodesQrImageGeneratedByWindowsAgent() {
        val stream = javaClass.getResourceAsStream("/connection-qr-v1.png") ?: error("Windows QR fixture missing")
        // Android's compile classpath omits java.desktop; the JVM test runtime provides it.
        val image = stream.use { Class.forName("javax.imageio.ImageIO").getMethod("read", java.io.InputStream::class.java).invoke(null, it) }
        val source = Class.forName("com.google.zxing.client.j2se.BufferedImageLuminanceSource")
            .getConstructor(Class.forName("java.awt.image.BufferedImage")).newInstance(image) as LuminanceSource
        val decoded = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)))
        assertEquals("vibepad://connect?host=192.168.1.23&port=8765&v=1", decoded.text)
        assertEquals("192.168.1.23", parseConnectionQr(decoded.text))
    }
}
