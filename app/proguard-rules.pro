# LSPosed 通过 META-INF/xposed/java_init.list 反射加载 HookEntry
-keep class com.mukutobi233.island.xposed.HookEntry { *; }

# libxposed API 属于 compileOnly，运行时由宿主提供
-dontwarn io.github.libxposed.**
-keep class io.github.libxposed.api.** { *; }

# Shizuku 客户端与 Binder 代理
-dontwarn rikka.shizuku.**
-keep class rikka.shizuku.** { *; }

-keepattributes Signature, *Annotation*
-repackageclasses
