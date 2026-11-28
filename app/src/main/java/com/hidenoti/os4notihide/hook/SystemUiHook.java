package com.hidenoti.os4notihide.hook;

import com.hidenoti.os4notihide.MainModule;

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

/**
 * Hooks for com.android.systemui to hide status bar icons for silent / minimal
 * importance notifications (importance <= 1) on HyperOS 4.
 */
public final class SystemUiHook {
    private SystemUiHook() {
    }

    public static void hook(PackageReadyParam param) {
        final ClassLoader classLoader = param.getClassLoader();

        HookHelper.findAndHookMethod(
                "com.android.systemui.statusbar.notification.MiuiNotificationListener",
                classLoader,
                "onSilentStatusBarIconsVisibilityChanged",
                boolean.class,
                new HookHelper.MethodHook() {
                    @Override
                    protected void before(HookHelper.MethodHookParam hookParam) {
                        if (!MainModule.isSystemUiHookEnabled()) {
                            return;
                        }
                        Object[] args = hookParam.getArgs();
                        if (args.length > 0) {
                            args[0] = true;
                        }
                    }
                }
        );

        HookHelper.hookAllConstructors(
                "com.android.systemui.statusbar.notification.icon.domain.interactor.StatusBarNotificationIconsInteractor",
                classLoader,
                new HookHelper.MethodHook() {
                    @Override
                    protected void before(HookHelper.MethodHookParam hookParam) {
                        if (!MainModule.isSystemUiHookEnabled()) {
                            return;
                        }
                        Object[] args = hookParam.getArgs();
                        if (args.length > 2 && args[2] != null) {
                            Class<?> stateFlowKtClass = ReflectHelper.findClass(
                                    "kotlinx.coroutines.flow.StateFlowKt",
                                    classLoader
                            );
                            Object stateFlow = ReflectHelper.callStaticMethod(
                                    stateFlowKtClass,
                                    "MutableStateFlow",
                                    Boolean.FALSE
                            );
                            ReflectHelper.setObjectField(args[2], "showSilentStatusIcons", stateFlow);
                        }
                    }
                }
        );

        HookHelper.findAndHookMethod(
                "com.android.systemui.statusbar.notification.icon.domain.interactor.NotificationIconsInteractor$filteredNotifSet$1$1",
                classLoader,
                "invoke",
                Object.class,
                new HookHelper.MethodHook() {
                    private volatile Object notifCollection = null;

                    @Override
                    protected void after(HookHelper.MethodHookParam hookParam) {
                        if (!MainModule.isSystemUiHookEnabled()) {
                            return;
                        }
                        Object thisObj = hookParam.getThisObject();
                        if (thisObj == null) {
                            return;
                        }
                        boolean showLowPriority = ReflectHelper.getBooleanField(thisObj, "$showLowPriority");
                        if (showLowPriority) {
                            return;
                        }
                        Object res = hookParam.getResult();
                        if (!(res instanceof Boolean) || !((Boolean) res)) {
                            return;
                        }
                        Object collection = notifCollection;
                        if (collection == null) {
                            Object dismissHelper = getDepInstance(
                                    classLoader,
                                    "com.android.systemui.statusbar.policy.DismissNotificationHelper"
                            );
                            if (dismissHelper != null) {
                                collection = ReflectHelper.getObjectField(dismissHelper, "notifCollection");
                                notifCollection = collection;
                            }
                        }
                        if (collection == null) {
                            return;
                        }
                        Object[] args = hookParam.getArgs();
                        if (args.length == 0 || args[0] == null) {
                            return;
                        }
                        String notifyKey = (String) ReflectHelper.getObjectField(args[0], "key");
                        if (notifyKey == null) {
                            return;
                        }
                        Object notifyEntry = ReflectHelper.callMethod(collection, "getEntry", notifyKey);
                        if (notifyEntry == null) {
                            return;
                        }
                        Object ranking = ReflectHelper.getObjectField(notifyEntry, "mRanking");
                        if (ranking == null) {
                            return;
                        }
                        int importance = (int) ReflectHelper.callMethod(ranking, "getImportance");
                        if (importance > 1) {
                            return;
                        }
                        hookParam.setResult(Boolean.FALSE);
                    }
                }
        );

        HookHelper.logInfo("SystemUI notification icon hide hooks installed");
    }

    private static Object getDepInstance(ClassLoader classLoader, String className) {
        Class<?> dependencyClass = ReflectHelper.findClass("com.android.systemui.Dependency", classLoader);
        Object sDependency = ReflectHelper.getStaticObjectField(dependencyClass, "sDependency");
        if (sDependency == null) {
            return null;
        }
        return ReflectHelper.callMethod(
                sDependency,
                "getDependencyInner",
                ReflectHelper.findClass(className, classLoader)
        );
    }
}
