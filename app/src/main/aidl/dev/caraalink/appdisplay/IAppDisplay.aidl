package dev.caraalink.appdisplay;

import android.view.MotionEvent;
import android.view.Surface;

/** A virtual display owned by the shell (ShellMain's process) that phone apps can be opened on. */
interface IAppDisplay {
    /** Creates the display, drawing into [surface] (null: none yet); returns its id, or -1. Replaces any earlier one. */
    int create(in Surface surface, int width, int height, int dpi) = 1;
    /** A new surface or size for the display; null keeps the apps running unseen. */
    void setSurface(in Surface surface, int width, int height, int dpi) = 2;
    /** Opens [component] ("pkg/.Activity") on the display; returns am's output. */
    String launch(String component) = 3;
    /** A touch in display pixels, any number of pointers. */
    oneway void motion(in MotionEvent event) = 4;
    oneway void key(int keyCode) = 5;
    /** Every slot. */
    void release() = 6;
    /** The package on top of the display, or "" when nothing is left on it. */
    String topPackage() = 7;
    /** Lets [pkg] write secure settings (Wireless debugging on and off), so it can start this service again by itself after a restart. */
    String grantSecureSettings(String pkg) = 8;
    /**
     * Lets [pkg] take the car display's shape even when it asks for portrait. Applies to its activities made
     * from then on, and only on a display that ignores orientation requests (the car's), never the phone's.
     */
    String fitToCar(String pkg) = 9;

    // The same per slot: 0 is the main app area (what the calls above use), 1 the dashboard's small panel.
    int createIn(int slot, in Surface surface, int width, int height, int dpi) = 10;
    void setSurfaceIn(int slot, in Surface surface, int width, int height, int dpi) = 11;
    String launchIn(int slot, String component) = 12;
    oneway void motionIn(int slot, in MotionEvent event) = 13;
    void releaseIn(int slot) = 14;
    String topPackageIn(int slot) = 15;
    /** Closes [pkg] altogether (`am force-stop`), to open it fresh after it hung. */
    String forceStop(String pkg) = 16;
    /** The app on top of [slot]'s display has hidden the system bars: its own full screen (a YouTube video). */
    boolean immersiveIn(int slot) = 17;
    /** Opens [uri] in [pkg] on [slot]'s display (navigation to an address), moving the app there first. */
    String viewIn(int slot, String uri, String pkg) = 18;
    /** A key (Back) to the app on [slot]'s display. */
    oneway void keyIn(int slot, int keyCode) = 19;
    // The app window on the slot's display and whether it has drawn, for the drive log.
    String drawnIn(int slot) = 20;
    // Makes the slot's apps lay out and draw again (one pixel shorter, then back).
    String redrawIn(int slot) = 21;
    // The top app's activity state and whether its process is frozen, for the drive log.
    String appStateIn(int slot) = 22;
    // Why touches cannot reach the apps (Xiaomi's "USB debugging (Security settings)" off), or "" when they can.
    String inputProblem() = 23;
    /** Stops the shell process (kept at Shizuku's old transaction number, so an old process still understands it). */
    void destroy() = 16777114;
}
