package dev.caraalink.appdisplay;

import android.view.Surface;

/** A virtual display owned by the shell (via Shizuku) that phone apps can be opened on. */
interface IAppDisplay {
    /** Creates the display drawing into [surface]; returns its id, or -1. Replaces any earlier one. */
    int create(in Surface surface, int width, int height, int dpi) = 1;
    void setSurface(in Surface surface, int width, int height, int dpi) = 2;
    /** Opens [component] ("pkg/.Activity") on the display; returns am's output. */
    String launch(String component) = 3;
    oneway void touch(int action, float x, float y, long downTime) = 4;
    oneway void key(int keyCode) = 5;
    void release() = 6;
    /** Shizuku's own transaction for tearing the service down. */
    void destroy() = 16777114;
}
