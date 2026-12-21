package dev.caraalink.appdisplay

import org.junit.Assert.assertEquals
import org.junit.Test

/** Shapes copied from a Mi 8 (Android 15) `dumpsys activity activities` and `dumpsys activity processes`. */
class AppStateTest {
    private val activities = """
      mLastPausedActivity: ActivityRecord{219153250 u0 com.android.launcher3/.uioverrides.QuickstepLauncher t789}
      * Hist  #0: ActivityRecord{219153250 u0 com.android.launcher3/.uioverrides.QuickstepLauncher t789}
        packageName=com.android.launcher3 processName=com.android.launcher3
        state=RESUMED delayedResume=false finishing=false
      * Hist  #0: ActivityRecord{24385940 u0 com.facebook.katana/.LoginActivity t893}
        packageName=com.facebook.katana processName=com.facebook.katana
        state=STOPPED delayedResume=false finishing=false
    ResumedActivity: ActivityRecord{219153250 u0 com.android.launcher3/.uioverrides.QuickstepLauncher t789}
"""

    private val processes = """
  *APP* UID 10244 ProcessRecord{467b80c 16695:com.whatsapp.w4b/u0a244}
    hasPendingCompaction=false    isFreezeExempt=false isPendingFreeze=false isFrozen=false
  *APP* UID 10207 ProcessRecord{a0fb47f 21281:com.google.android.youtube/u0a207}
    class=com.google.android.apps.youtube.app.YouTubeTikTokRoot_Application
    hasPendingCompaction=false    isFreezeExempt=false isPendingFreeze=false isFrozen=true
  Process LRU list:
    #0: fg     TOP  ProcessRecord{a0fb47f 21281:com.google.android.youtube/u0a207}
"""

    @Test
    fun activityStateIsReadFromItsOwnHistoryEntry() {
        assertEquals("STOPPED", AppDisplayService.activityStateOf(activities, "com.facebook.katana"))
        assertEquals("RESUMED", AppDisplayService.activityStateOf(activities, "com.android.launcher3"))
        assertEquals("?", AppDisplayService.activityStateOf(activities, "com.spotify.music"))
    }

    @Test
    fun frozenIsReadFromTheProcessBlockNotTheLruList() {
        assertEquals("true", AppDisplayService.frozenOf(processes, "com.google.android.youtube"))
        assertEquals("false", AppDisplayService.frozenOf(processes, "com.whatsapp.w4b"))
        assertEquals("?", AppDisplayService.frozenOf(processes, "com.facebook.katana"))
    }
}

class SupportedTest {
    @org.junit.Test
    fun carAppsNeedAndroid11() {
        // Android 10 has no Wireless debugging, so the service could never be started there.
        org.junit.Assert.assertFalse(AppDisplayClient.supportedOn(29))
        org.junit.Assert.assertTrue(AppDisplayClient.supportedOn(30))
        org.junit.Assert.assertTrue(AppDisplayClient.supportedOn(35))
    }
}
