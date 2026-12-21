package dev.echo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCatalogTest {
    @Test fun canonicalizesKnownPairs() {
        assertEquals("GOOGLE" to "PIXEL_8", DeviceCatalog.lookup("Google", "Pixel 8"))
        assertEquals("ONEPLUS" to "CPH2573", DeviceCatalog.lookup("OnePlus", "cph2573"))
        assertEquals("SAMSUNG" to "SM-S928B", DeviceCatalog.lookup("samsung", "SM-S928B"))
    }

    @Test fun neverPassesThroughUnlistedValues() {
        assertEquals("OTHER" to "OTHER", DeviceCatalog.lookup("CUSTOM", "Pixel 8"))
        assertEquals("GOOGLE" to "OTHER", DeviceCatalog.lookup("Google", "CUSTOM_123"))
        assertEquals("GOOGLE" to "OTHER", DeviceCatalog.lookup("Google", "CPH2573"))
        assertEquals("ONEPLUS" to "OTHER", DeviceCatalog.lookup("OnePlus", ""))
    }

    @Test fun catalogUsesBoundedCanonicalTokens() {
        val token = Regex("[A-Z0-9_-]{1,32}")
        for ((maker, models) in DeviceCatalog.models) {
            assertTrue(token.matches(maker))
            assertTrue(models.isNotEmpty())
            for (model in models) {
                assertTrue(token.matches(model))
                assertEquals(maker to model, DeviceCatalog.lookup(maker, model))
            }
        }
    }
}
