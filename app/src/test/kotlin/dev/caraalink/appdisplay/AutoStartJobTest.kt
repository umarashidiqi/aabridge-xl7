package dev.caraalink.appdisplay

import dev.caraalink.appdisplay.AutoStartJob.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoStartJobTest {

    private fun decide(featureOn: Boolean = true, running: Boolean = false, paired: Boolean = true, canWrite: Boolean = true, onWifi: Boolean = true,
                       survives: Boolean = true, tries: Int = 0) =
        AutoStartJob.decide(featureOn, running, paired, canWrite, onWifi, survives, tries)

    @Test
    fun startsOnlyWhenEverythingIsInPlace() {
        assertEquals(Decision.START, decide())
    }

    @Test
    fun leavesItAloneWhenThereIsNothingToDo() {
        assertEquals(Decision.SKIP, decide(featureOn = false))
        assertEquals(Decision.SKIP, decide(running = true))
        assertEquals(Decision.SKIP, decide(paired = false))
        // Without the permission the service grants, Wireless debugging cannot be turned on by the app.
        assertEquals(Decision.SKIP, decide(canWrite = false))
    }

    @Test
    fun onTheCarHotspotItWaitsForWiFi() {
        assertEquals(Decision.WAIT, decide(onWifi = false))
    }

    @Test
    fun startsNothingThatDiesWhenWirelessDebuggingGoesBackOff() {
        // USB debugging off: putting Wireless debugging back stops adbd and the service, whose death scheduled
        // the job again: Wireless debugging came back on by itself, over and over.
        assertEquals(Decision.SKIP, decide(survives = false))
    }

    @Test
    fun givesUpAfterAFewTriesPerBoot() {
        assertEquals(Decision.START, decide(tries = AutoStartJob.MAX_TRIES - 1))
        assertEquals(Decision.SKIP, decide(tries = AutoStartJob.MAX_TRIES))
    }
}
