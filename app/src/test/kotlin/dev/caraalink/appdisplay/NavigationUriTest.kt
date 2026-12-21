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

    @Test
    fun aPinFromGoogleMapsGoesToThatSpot() {
        assertEquals("google.navigation:q=-6.1753924,106.8271528", AppDisplayClient.navigationUri("com.google.android.apps.maps", "-6.1753924,106.8271528"))
        assertEquals("https://waze.com/ul?ll=-6.1753924,106.8271528&navigate=yes", AppDisplayClient.navigationUri("com.waze", "-6.1753924,106.8271528"))
        assertEquals("geo:-6.1753924,106.8271528?q=-6.1753924,106.8271528", AppDisplayClient.navigationUri("app.organicmaps", "-6.1753924,106.8271528"))
    }
}
