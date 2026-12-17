# R8 rules for AA Bridge.
#
# The app is not reflection-heavy: no DI graph, no codegen, no runtime proxies. What R8 cannot see
# is the handful of places where the *platform* looks a class up by name in a manifest, plus the
# manifest-referenced activities and service. Everything else is safe to shrink and obfuscate.

# Activities, services and providers named only in AndroidManifest.xml. R8 keeps these by way of
# the manifest anyway; spelled out so a rename shows up here rather than as a ClassNotFoundException.
-keep class dev.caraalink.MainActivity { *; }
-keep class dev.caraalink.settings.SettingsActivity { *; }
-keep class dev.caraalink.diagnostics.ConnectionDiagnosticsActivity { *; }
-keep class dev.caraalink.diagnostics.DeveloperToolsActivity { *; }
-keep class dev.caraalink.aa.AaPreviewActivity { *; }
-keep class dev.caraalink.service.UsbLinkForegroundService { *; }
-keep class dev.caraalink.radio.RadioService { *; }
-keep class dev.caraalink.CarAALinkApplication { *; }

# Preference screens are inflated by name from res/xml/root_preferences.xml.
-keep class dev.caraalink.settings.SettingsActivity$RootPreferenceFragment { *; }

# Compose reads these at runtime; the compiler plugin emits the method bodies R8 must not strip.
-keepclassmembers class * {
    @androidx.compose.runtime.Composable <methods>;
}

# MediaCodec is driven by string MIME types ("video/avc", "audio/mp4a-latm") and by the framework
# itself; framework classes are never shrunk, so nothing to keep for them here.

# The diagnostic log is read by humans, not reflection, so nothing to keep -- but the line numbers
# in a crash trace come from the mapping file CI uploads beside the APK.
-keepattributes SourceFile,LineNumberTable

# The car apps' shell process: app_process starts ShellMain by name, and the app hands its
# AIDL binder across processes (appdisplay/).
-keep class dev.caraalink.appdisplay.ShellMain { *; }
-keep class dev.caraalink.appdisplay.AppDisplayService { *; }
-keep class dev.caraalink.appdisplay.IAppDisplay** { *; }
-keep class dev.caraalink.appdisplay.ShellBinderProvider { *; }
-keep class dev.caraalink.appdisplay.PairingCodeReceiver { *; }
-keep class dev.caraalink.appdisplay.AutoStartJob { *; }
# libadb looks Conscrypt's provider up by name, and SPAKE2 pairing goes through JNI.
-keep class org.conscrypt.** { *; }
-keep class io.github.muntashirakon.** { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
