package com.hidenoti.os4notihide;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.hidenoti.os4notihide.hook.HookHelper;
import com.hidenoti.os4notihide.hook.SettingsHook;
import com.hidenoti.os4notihide.hook.SystemUiHook;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

public class MainModule extends XposedModule {

    private static volatile boolean settingsHookEnabled = true;
    private static volatile boolean systemUiHookEnabled = true;
    private static volatile boolean hideLowImportanceToo = false;

    private String processName;
    private SharedPreferences remotePrefs;
    private SharedPreferences.OnSharedPreferenceChangeListener prefListener;

    public MainModule() {
    }

    public static boolean isSettingsHookEnabled() {
        return settingsHookEnabled;
    }

    public static boolean isSystemUiHookEnabled() {
        return systemUiHookEnabled;
    }

    /**
     * Maximum notification importance level whose status bar icon should be hidden:
     * 1 = IMPORTANCE_MIN (低)
     * 2 = IMPORTANCE_LOW (中 / 静默) 及以下
     */
    public static int getMaxHiddenImportance() {
        return hideLowImportanceToo ? 2 : 1;
    }

    @Override
    public void onModuleLoaded(@NonNull XposedModuleInterface.ModuleLoadedParam param) {
        processName = param.getProcessName();
        HookHelper.init(this);
    }

    @Override
    public void onPackageReady(@NonNull XposedModuleInterface.PackageReadyParam param) {
        if (!param.isFirstPackage()) {
            return;
        }
        HookHelper.init(this);

        String pkg = param.getPackageName();
        if (Constants.PKG_SETTINGS.equals(pkg)) {
            initRemotePreferences();
            HookHelper.logInfo("Loaded in " + pkg + " (process=" + processName + ")");
            SettingsHook.hook(param);
        } else if (Constants.PKG_SYSTEMUI.equals(pkg)) {
            initRemotePreferences();
            HookHelper.logInfo("Loaded in " + pkg + " (process=" + processName + ")");
            SystemUiHook.hook(param);
        }
    }

    private void initRemotePreferences() {
        try {
            if (remotePrefs != null && prefListener != null) {
                remotePrefs.unregisterOnSharedPreferenceChangeListener(prefListener);
            }
            remotePrefs = getRemotePreferences(Constants.PREFS_GROUP);
            syncPreferences(remotePrefs);
            prefListener = (sp, key) -> syncPreferences(sp);
            remotePrefs.registerOnSharedPreferenceChangeListener(prefListener);
        } catch (Throwable t) {
            HookHelper.logError("Failed to initialize remote preferences, using defaults (enabled)", t);
            settingsHookEnabled = true;
            systemUiHookEnabled = true;
            hideLowImportanceToo = false;
        }
    }

    private static void syncPreferences(@Nullable SharedPreferences sp) {
        if (sp == null) {
            return;
        }
        settingsHookEnabled = sp.getBoolean(Constants.KEY_ENABLE_SETTINGS, true);
        systemUiHookEnabled = sp.getBoolean(Constants.KEY_ENABLE_SYSTEMUI, true);
        hideLowImportanceToo = sp.getBoolean(Constants.KEY_HIDE_LOW_IMPORTANCE, false);
    }
}
