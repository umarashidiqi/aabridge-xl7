package dev.caraalink.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppUrlTest {
    @Test
    fun theMessageIsTypedInWithTheCodeIntact() {
        val url = whatsAppUrl(SUPPORT_WHATSAPP, "Halo, kode HP XL7-C360-1990.\n\nTanya")
        assertTrue(url.startsWith("https://wa.me/6285186168391?text="))
        // Spaces as %20 (WhatsApp shows "+" literally), new lines as %0A, the code unchanged.
        assertEquals(
            "https://wa.me/6285186168391?text=Halo%2C%20kode%20HP%20XL7-C360-1990.%0A%0ATanya",
            url,
        )
    }
}
