# Keep generic signatures, annotations, and inner classes for Retrofit/Gson/Room reflection
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*

# Keep all API models, Room entities, Retrofit interfaces, and engine data classes
-keep class com.faldo.hsk_quest.data.model.** { *; }
-keep class com.faldo.hsk_quest.data.local.entity.** { *; }
-keep class com.faldo.hsk_quest.data.remote.** { *; }
-keep class com.faldo.hsk_quest.engine.** { *; }
-keep class com.faldo.hsk_quest.util.ReleaseApkAsset { *; }
-keep class com.faldo.hsk_quest.util.AppUpdateInfo { *; }

# Keep custom View classes inflated from XML
-keep class com.faldo.hsk_quest.** extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Keep Navigation Fragments
-keep class com.faldo.hsk_quest.ui.** extends androidx.fragment.app.Fragment { *; }

# Keep Gson, LiteRT/TFLite, and ML Kit reflection targets
-keep class com.google.gson.** { *; }
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }

# Suppress harmless library warnings during R8 shrinking
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn javax.annotation.**
