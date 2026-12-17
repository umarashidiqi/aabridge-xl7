package dev.caraalink.appdisplay

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationUriTest {
    @Test
    fun eachNavigationAppGetsItsOwnLinkWithTheAddressEncoded() {
        assertEquals("google.navigation:q=Jl.%20Pramuka%2012%2C%20Jakarta",
            AppDisplayClient.navigationUri("com.google.android.apps.maps", " Jl. Pramuka 12, Jakarta "))
        assertEquals("https://waze.com/ul?q=Monas&navigate=yes", AppDisplayClient.navigationUri("com.waze", "Monas"))
        assertEquals("geo:0,0?q=Monas", AppDisplayClient.navigationUri("app.organicmaps", "Monas"))
    }
}
