# Release (R8) keep rules. Most libraries bring their own (Room, ML Kit, WorkManager, DataStore,
# Biometric, CameraX, SQLCipher). The ones below don't, or call our code from native/reflection.

# Crash stack traces stay readable with the mapping file
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# LiteRT-LM (Gemma, EmbeddingGemma, FunctionGemma). Its AAR has no consumer rules. The native engine
# builds and calls these classes through JNI, and the Kotlin side uses Gson + kotlin-reflect on them.
-keep class com.google.ai.edge.litertlm.** { *; }
-keep interface com.google.ai.edge.litertlm.** { *; }
-keep enum com.google.ai.edge.litertlm.** { *; }
-keepclasseswithmembernames class com.google.ai.edge.litertlm.** { native <methods>; }
# Our callbacks and tools are handed to the engine and called back from native code
-keepclassmembers class * implements com.google.ai.edge.litertlm.MessageCallback { *; }
-keepclassmembers class * implements com.google.ai.edge.litertlm.OpenApiTool { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
-keep class kotlin.Metadata { *; }

# LiteRT runtime, GPU and NPU delegates (the NPU dispatch finds its pieces by name)
-keep class com.google.ai.edge.litert.** { *; }
-keep class org.tensorflow.lite.** { *; }
-keepclasseswithmembernames class * { native <methods>; }

# Qualcomm QNN runtime (iQOO 16 NPU)
-keep class com.qualcomm.** { *; }
-dontwarn com.qualcomm.**

# SQLCipher brings its own rules; keep the whole package anyway since the key path is security code
-keep class net.zetetic.database.** { *; }

# Gson (used inside LiteRT-LM)
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-dontwarn com.google.gson.**

# Optional bits these libraries reference but never load on Android
-dontwarn com.google.ai.edge.litert.**
-dontwarn org.tensorflow.lite.**
-dontwarn kotlin.reflect.jvm.internal.**
-dontwarn javax.annotation.**
-dontwarn org.jetbrains.annotations.**

# ML Kit finds its pieces through Firebase component registrars listed in the manifest and builds
# them by reflection with a no-arg constructor. R8 full mode drops that constructor unless it's kept.
-keep class * implements com.google.firebase.components.ComponentRegistrar { public <init>(); }
-keep class com.google.mlkit.**.*Registrar { public <init>(); }
