# LSPosed loads this class by name from META-INF/xposed/java_init.list.
-keep class io.github.mayziran.chooseupdate.xposed.UpdateHider { *; }

# Manifest components.
-keep class io.github.mayziran.chooseupdate.ModuleConfigProvider { *; }
-keep class io.github.mayziran.chooseupdate.MainActivity { *; }

# Used at runtime for the provider authority and module config.
-keep class io.github.mayziran.chooseupdate.BuildConfig { *; }
