# 发布包开了 R8。只留反射、JNI 和系统入口会碰到的名字，其余交给压缩。
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,AnnotationDefault

# gomobile 从原生层按名字回调这些类。
-keep class go.** { *; }
-keep class io.nekohasekai.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# kotlinx.serialization 靠生成的 serializer 和 Companion 读配置册。
-dontnote kotlinx.serialization.**
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class **$$serializer {
    *;
}
-keep,includedescriptorclasses class io.github.thethreedays.singboxclient.**$$serializer { *; }

# WorkManager 和 Glance 用类名创建实例。
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.glance.appwidget.GlanceAppWidget
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver

# 清单里的组件由系统按类名启动。
-keep class io.github.thethreedays.singboxclient.HangxianApp
-keep class * extends android.app.Activity
-keep class * extends android.app.Service
-keep class * extends android.content.BroadcastReceiver

-dontwarn org.bouncycastle.**
-dontwarn com.google.zxing.**
