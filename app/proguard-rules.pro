# BookPhone R8 / ProGuard release rules

# Keep Room database, entities, DAOs, and generated implementations
-keep class com.bookphone.app.data.db.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**

# Keep PDFBox Android and FontBox classes used via reflection for PDF text-layer extraction
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn org.bouncycastle.**
-dontwarn javax.imageio.**
-dontwarn java.awt.**

# Keep ML Kit on-device translation JNI & reflection entrypoints
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# Keep Jsoup cleanly
-dontwarn org.jsoup.**
-dontwarn javax.annotation.**

# Keep Sherpa-ONNX JNI classes for offline Kokoro-82M neural TTS
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**

# Keep KXmlParser optional fallback reference clean for R8
-dontwarn org.kxml2.io.KXmlParser

# Preserve Kotlin metadata and line numbers for readable stack traces
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*
