package com.hidenoti.os4notihide.hook;

import android.app.NotificationChannel;

import com.hidenoti.os4notihide.MainModule;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

/**
 * Hooks for com.android.settings to expose and persist the hidden notification
 * channel "importance" preference on HyperOS 4 (referenced from customiuizer
 * and HyperCeiler MoreNotificationSettings).
 */
public final class SettingsHook {
    private SettingsHook() {
    }

    private static final String[] BASE_SETTINGS_CLASSES = {
            "com.android.settings.notification.BaseNotificationSettings",
            "com.android.settings.notification.app.NotificationSettings"
    };

    private static final String[] CHANNEL_SETTINGS_CLASSES = {
            "com.android.settings.notification.ChannelNotificationSettings",
            "com.android.settings.notification.app.ChannelNotificationSettings"
    };

    public static void hook(PackageReadyParam param) {
        final ClassLoader classLoader = param.getClassLoader();
        int visibleHooks = 0;
        for (String cls : BASE_SETTINGS_CLASSES) {
            visibleHooks += HookHelper.hookAllMethodsOptional(
                    cls,
                    classLoader,
                    "setPrefVisible",
                    new HookHelper.MethodHook() {
                        @Override
                        protected void before(HookHelper.MethodHookParam hookParam) {
                            if (!MainModule.isSettingsHookEnabled()) {
                                return;
                            }
                            Object[] args = hookParam.getArgs();
                            if (args.length >= 2 && args[0] != null) {
                                Object prefKey = ReflectHelper.callMethodIfExists(args[0], "getKey");
                                if ("importance".equals(prefKey)) {
                                    args[1] = true;
                                }
                            }
                        }
                    }
            );
        }

        int setupHooks = 0;
        for (String cls : CHANNEL_SETTINGS_CLASSES) {
            setupHooks += HookHelper.hookAllMethodsOptional(
                    cls,
                    classLoader,
                    "setupChannelDefaultPrefs",
                    new HookHelper.MethodHook() {
                        @Override
                        protected void after(HookHelper.MethodHookParam hookParam) {
                            if (!MainModule.isSettingsHookEnabled()) {
                                return;
                            }
                            Object thisObj = hookParam.getThisObject();
                            if (thisObj == null) {
                                return;
                            }
                            Object pref = ReflectHelper.callMethodIfExists(thisObj, "findPreference", "importance");
                            if (pref == null) {
                                return;
                            }

                            ReflectHelper.setObjectFieldIfExists(thisObj, "mImportance", pref);

                            int currentImportance = resolveCurrentImportance(thisObj);
                            if (currentImportance > 0) {
                                ReflectHelper.callMethodIfExists(pref, "setEnabled", true);
                                applyPreferenceSelection(pref, currentImportance);
                            }

                            attachImportanceChangeListener(classLoader, thisObj, pref);
                        }
                    }
            );
        }

        HookHelper.logInfo("Settings hooks installed: setPrefVisible=" + visibleHooks
                + ", setupChannelDefaultPrefs=" + setupHooks);
    }

    private static int resolveCurrentImportance(Object settingsObj) {
        Object channelObj = ReflectHelper.getObjectFieldIfExists(settingsObj, "mChannel");
        if (channelObj instanceof NotificationChannel channel) {
            int channelImp = channel.getImportance();
            if (channelImp > 0) {
                return channelImp;
            }
        }
        return ReflectHelper.getIntFieldOrDefault(settingsObj, "mBackupImportance", 0);
    }

    private static void applyPreferenceSelection(Object pref, int importance) {
        String valueStr = String.valueOf(importance);
        try {
            Object idxObj = ReflectHelper.callMethodIfExists(pref, "findSpinnerIndexOfValue", valueStr);
            if (idxObj instanceof Number num && num.intValue() > -1) {
                ReflectHelper.callMethodIfExists(pref, "setValueIndex", num.intValue());
                return;
            }
            Object listIdxObj = ReflectHelper.callMethodIfExists(pref, "findIndexOfValue", valueStr);
            if (listIdxObj instanceof Number num && num.intValue() > -1) {
                ReflectHelper.callMethodIfExists(pref, "setValueIndex", num.intValue());
                return;
            }
            ReflectHelper.callMethodIfExists(pref, "setValue", valueStr);
        } catch (Throwable t) {
            HookHelper.logError("Failed to reflect current importance value in preference", t);
        }
    }

    private static void attachImportanceChangeListener(ClassLoader classLoader, Object settingsObj, Object pref) {
        Class<?> importanceListenerClass = ReflectHelper.findClassIfExists(
                "androidx.preference.Preference$OnPreferenceChangeListener",
                classLoader
        );
        if (importanceListenerClass == null) {
            HookHelper.logWarn("Preference$OnPreferenceChangeListener not found");
            return;
        }

        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "OS4NotiHideImportanceChangeListener@"
                            + Integer.toHexString(System.identityHashCode(proxy));
                    default -> null;
                };
            }
            if (!"onPreferenceChange".equals(method.getName())) {
                return true;
            }
            try {
                int newImportance = Integer.parseInt(String.valueOf(args[1]));
                ReflectHelper.setObjectFieldIfExists(settingsObj, "mBackupImportance", newImportance);
                Object channelObj = ReflectHelper.getObjectFieldIfExists(settingsObj, "mChannel");
                if (channelObj instanceof NotificationChannel channel) {
                    int oldImportance = channel.getImportance();
                    channel.setImportance(newImportance);
                    // NotificationChannel.USER_LOCKED_IMPORTANCE = 4
                    ReflectHelper.callMethodIfExists(channel, "lockFields", 4);

                    Object backend = ReflectHelper.getObjectFieldIfExists(settingsObj, "mBackend");
                    String pkg = (String) ReflectHelper.getObjectFieldIfExists(settingsObj, "mPkg");
                    int uid = ReflectHelper.getIntFieldOrDefault(settingsObj, "mUid", 0);
                    if (backend != null && pkg != null) {
                        ReflectHelper.callMethod(backend, "updateChannel", pkg, uid, channel);
                    }
                    ReflectHelper.callMethodIfExists(settingsObj, "updateDependents", false);
                    HookHelper.logInfo("Updated channel importance: pkg=" + pkg
                            + " channel=" + channel.getId()
                            + " " + oldImportance + " -> " + newImportance);
                }
            } catch (Throwable t) {
                HookHelper.logError("Failed to persist channel importance change", t);
            }
            return true;
        };

        Object listener = Proxy.newProxyInstance(
                classLoader,
                new Class<?>[] { importanceListenerClass },
                handler
        );
        ReflectHelper.callMethod(pref, "setOnPreferenceChangeListener", listener);
    }
}
