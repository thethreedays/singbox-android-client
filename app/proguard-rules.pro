# 发布包开了 R8。序列化类和入口要留住，否则配置册读不回来。
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class io.github.thethreedays.singboxclient.** { *; }
-keep class kotlinx.serialization.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn com.google.zxing.**
