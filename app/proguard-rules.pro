# libxposed API 101 (Vector / Xposed 2.0)
-adaptresourcefilecontents META-INF/xposed/java_init.list
-keepattributes RuntimeVisibleAnnotations
-keep public class * extends io.github.libxposed.api.XposedModule {
    public <init>(...);
    public void onModuleLoaded(...);
    public void onPackageReady(...);
    private android.content.SharedPreferences remotePrefs;
    private android.content.SharedPreferences$OnSharedPreferenceChangeListener prefListener;
}

# Keep manifest components
-keepnames class com.hidenoti.os4notihide.ui.MainActivity

-dontwarn io.github.libxposed.annotation.**
-dontwarn kotlin.jvm.internal.SourceDebugExtension
