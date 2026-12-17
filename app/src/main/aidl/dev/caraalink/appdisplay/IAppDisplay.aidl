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
    /** Stops the shell process (kept at Shizuku's old transaction number, so an old process still understands it). */
    void destroy() = 16777114;
}
