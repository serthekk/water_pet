# Nothing reflective in the app; WorkManager ships its own rules.

# Nothing's Glyph SDK talks to a system service (AIDL): keep it as it is.
-keep class com.nothing.** { *; }
-dontwarn com.nothing.**
-dontwarn com.nothinglondon.**
