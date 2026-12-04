# The binder contract between the MOMO host and a plugin in another APK: both sides must agree on these classes, so
# neither side's shrinker may rename or drop them.
-keep class com.garapendewe.momo.plugin.IPluginHost { *; }
-keep class com.garapendewe.momo.plugin.IPluginHost$* { *; }
-keep class com.garapendewe.momo.plugin.IPluginClient { *; }
-keep class com.garapendewe.momo.plugin.IPluginClient$* { *; }
-keep class com.garapendewe.momo.plugin.DashFormat { *; }
-keep class com.garapendewe.momo.plugin.DashFormat$* { *; }
