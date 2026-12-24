package dev.caraalink.appdisplay

import dev.caraalink.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadyWarningTest {
    @Test
    fun nothingBeforeTheServiceIsReady() = assertNull(AppDisplayClient.readyWarning(false, true, false))

    @Test
    fun nothingWhenTouchesWorkAndUsbDebuggingIsOn() = assertNull(AppDisplayClient.readyWarning(true, false, true))

    @Test
    fun usbDebuggingOffWarnsThatTheServiceWillDie() =
        assertEquals(R.string.car_apps_usb_debugging_off, AppDisplayClient.readyWarning(true, false, false))

    @Test
    fun refusedTouchesComeFirst() =
        assertEquals(R.string.car_apps_input_blocked, AppDisplayClient.readyWarning(true, true, false))
}
