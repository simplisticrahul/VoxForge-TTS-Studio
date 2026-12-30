# VoxForge ProGuard / R8 rules
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-keep class com.voxforge.studio.model.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
