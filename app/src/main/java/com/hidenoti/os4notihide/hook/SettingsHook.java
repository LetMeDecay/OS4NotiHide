package com.hidenoti.os4notihide.hook;

import android.app.NotificationChannel;

import com.hidenoti.os4notihide.MainModule;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

/**
 * Hooks for com.android.settings to expose and persist the hidden notification
 * channel "importance" preference on HyperOS 4.
 */
public final class SettingsHook {
    private SettingsHook() {
    }

    public static void hook(PackageReadyParam param) {
        final ClassLoader classLoader = param.getClassLoader();

        HookHelper.hookAllMethods(
                "com.android.settings.notification.BaseNotificationSettings",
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
                            Object prefKey = ReflectHelper.callMethod(args[0], "getKey");
                            if ("importance".equals(prefKey)) {
                                args[1] = true;
                            }
                        }
                    }
                }
        );

        HookHelper.findAndHookMethod(
                "com.android.settings.notification.ChannelNotificationSettings",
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
                        Object pref = ReflectHelper.callMethod(thisObj, "findPreference", "importance");
                        if (pref == null) {
                            return;
                        }
                        ReflectHelper.setObjectField(thisObj, "mImportance", pref);
                        int backupImportance = ReflectHelper.getIntField(thisObj, "mBackupImportance");
                        if (backupImportance > 0) {
                            int index = (int) ReflectHelper.callMethod(
                                    pref,
                                    "findSpinnerIndexOfValue",
                                    String.valueOf(backupImportance)
                            );
                            if (index > -1) {
                                ReflectHelper.callMethod(pref, "setValueIndex", index);
                            }

                            Class<?> importanceListenerClass = ReflectHelper.findClassIfExists(
                                    "androidx.preference.Preference$OnPreferenceChangeListener",
                                    classLoader
                            );
                            if (importanceListenerClass == null) {
                                return;
                            }

                            InvocationHandler handler = (proxy, method, args) -> {
                                String methodName = method.getName();
                                if ("onPreferenceChange".equals(methodName)) {
                                    int newImportance = Integer.parseInt(String.valueOf(args[1]));
                                    ReflectHelper.setObjectField(thisObj, "mBackupImportance", newImportance);
                                    NotificationChannel channel = (NotificationChannel) ReflectHelper.getObjectField(thisObj, "mChannel");
                                    if (channel != null) {
                                        channel.setImportance(newImportance);
                                        ReflectHelper.callMethod(channel, "lockFields", 4);
                                        Object backend = ReflectHelper.getObjectField(thisObj, "mBackend");
                                        String pkg = (String) ReflectHelper.getObjectField(thisObj, "mPkg");
                                        int uid = ReflectHelper.getIntField(thisObj, "mUid");
                                        ReflectHelper.callMethod(backend, "updateChannel", pkg, uid, channel);
                                        ReflectHelper.callMethod(thisObj, "updateDependents", false);
                                    }
                                    return true;
                                }
                                if ("equals".equals(methodName)) {
                                    return proxy == args[0];
                                }
                                if ("hashCode".equals(methodName)) {
                                    return System.identityHashCode(proxy);
                                }
                                if ("toString".equals(methodName)) {
                                    return "OS4NotiHideImportanceChangeListener";
                                }
                                return null;
                            };

                            Object listener = Proxy.newProxyInstance(
                                    classLoader,
                                    new Class<?>[] { importanceListenerClass },
                                    handler
                            );
                            ReflectHelper.callMethod(pref, "setOnPreferenceChangeListener", listener);
                        }
                    }
                }
        );

        HookHelper.logInfo("Settings notification importance hooks installed");
    }
}
