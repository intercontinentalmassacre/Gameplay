# JNI_OnLoad resolves these methods by name.
-keep class com.droiddeck.launcher.wayland.WaylandCompositor { *; }
-keepclasseswithmembernames class org.buran.runtime.** { native <methods>; }

# The Buran-only Settings diagnostic reaches this object through reflection so
# legacy variants can omit :buran without a compile-time dependency.
-keep class org.buran.runtime.BnlProbe { public *; }
-keep class org.buran.runtime.BnlProbe$* { *; }
