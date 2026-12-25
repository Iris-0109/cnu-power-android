# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.cnu.dormpower.data.**$$serializer { *; }
-keepclassmembers class com.cnu.dormpower.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.cnu.dormpower.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep WorkManager, Room, and App Startup reflection constructors (AGP 9 R8 full mode)
-keep class * extends androidx.room.RoomDatabase { <init>(...); }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
-keep class * extends androidx.work.InputMerger { <init>(...); }
-keep class * implements androidx.startup.Initializer { <init>(...); }
-keep class androidx.work.** { <init>(...); }
-keep class com.cnu.dormpower.worker.PowerCheckWorker { *; }
-keep class com.cnu.dormpower.widget.PowerWidgetProvider { *; }
