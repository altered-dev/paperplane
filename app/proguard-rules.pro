# libairplay_receiver.so links NativeBridge by its JVM name and looks up
# callback methods by name on the concrete callback passed to nativeInit.
-keep class io.github.jqssun.airplay.bridge.NativeBridge {
    native <methods>;
}

-keepclassmembers class * implements io.github.jqssun.airplay.bridge.RaopCallbackHandler {
    public <methods>;
}

# Ktor's optional IntelliJ debugger detector returns false when Android lacks these JVM classes.
# Remove after upgrading Ktor once R8 can build the full APK without these rules.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean
