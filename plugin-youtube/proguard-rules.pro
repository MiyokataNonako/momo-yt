# MOMO-YT - R8 rules for the release and releaseLike builds.

# Info, debug and verbose logging is removed from shipped builds; warnings and errors stay.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# The plugin contract (action and meta-data names the manifests use). The AIDL interfaces and DashFormat are kept by
# :plugin-api's own consumer rules.
-keep class com.garapendewe.momo.plugin.PluginContract { *; }

# The extraction engine reads its "time ago" word lists by class name, and runs the video site's scripts in the
# Rhino script engine, which finds its own classes by name. Both engines: the current one and the relocated old one.
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-keep class org.schabi.newpipe.oldextractor.timeago.patterns.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
# Desktop-Java classes the script engine refers to but Android does not have; those paths are never taken here.
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
