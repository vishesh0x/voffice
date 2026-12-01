# Native (Rust) core: reached through JNA (the UniFFI bindings load libdocuments_ffi.so and call it by name).
-keep class com.sun.jna.** { *; }
-keep class documents.core.** { *; }
-dontwarn com.sun.jna.**
-dontwarn java.awt.**

# ML Kit text recognition ships its own consumer rules; silence optional-language warnings only.
-dontwarn com.google.mlkit.vision.text.chinese.**
-dontwarn com.google.mlkit.vision.text.devanagari.**
-dontwarn com.google.mlkit.vision.text.japanese.**
-dontwarn com.google.mlkit.vision.text.korean.**

# Keep line numbers in crash reports from release builds.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
