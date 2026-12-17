package dev.caraalink.appdisplay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellStartTest {

    @Test
    fun theStartCommandNeverStopsItself() {
        val command = AppDisplayClient.startCommand("io.github.alimorgaan.aabridge", "abc123", "/data/app/x/base.apk")
        // An unanchored pkill -f would match this very command line, which names the process too, and kill
        // the shell running it; a plain name match misses the process, whose name --nice-name does not change.
        assertTrue(command, command.startsWith("pkill -f '^aabridge_shell';"))
        // Its own session, or adbd takes it down when the stream closes.
        assertTrue(command, command.contains("setsid nohup app_process"))
        // adbd's hangup on stream close killed the child before setsid moved it out.
        assertTrue(command, command.contains("trap '' HUP;"))
        assertTrue(command, command.endsWith("sleep 1"))
        assertTrue(command, command.contains("dev.caraalink.appdisplay.ShellMain 'io.github.alimorgaan.aabridge' 'abc123' '/data/app/x/base.apk'"))
    }

    @Test
    fun anApkPathWithAQuoteStaysOneArgument() {
        val command = AppDisplayClient.startCommand("p", "t", "/data/app/it's/base.apk")
        assertTrue(command, command.contains("'/data/app/it'\\''s/base.apk'"))
    }

    @Test
    fun onlyTheShellWithTheRightTokenMayHandOverTheService() {
        assertTrue(ShellBinderProvider.accepts(2000, "tok", "tok"))
        assertTrue(ShellBinderProvider.accepts(0, "tok", "tok"))
        // Another app, even with the token.
        assertFalse(ShellBinderProvider.accepts(10123, "tok", "tok"))
        // The shell, but from a process this app did not start.
        assertFalse(ShellBinderProvider.accepts(2000, "old", "tok"))
        assertFalse(ShellBinderProvider.accepts(2000, null, null))
        assertFalse(ShellBinderProvider.accepts(2000, "", ""))
    }
}
