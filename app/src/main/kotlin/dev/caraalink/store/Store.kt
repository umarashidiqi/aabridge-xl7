package dev.caraalink.store

import dev.caraalink.BuildConfig

/**
 * What differs between the two builds (see productFlavors in app/build.gradle.kts). Shared code asks
 * here, and [StoreFlavor], defined once per flavor, does the work.
 */
object Store {
    val isPlay: Boolean get() = BuildConfig.STORE == "play"

    /** Only the GitHub APK updates itself; Play updates the Play build. */
    val selfUpdates: Boolean get() = !isPlay

    /**
     * Features that work around Android Auto's own rules (the developer head-unit identity, the
     * Fermata and root guides) stay out of the Play build.
     */
    val aaWorkarounds: Boolean get() = !isPlay
}
