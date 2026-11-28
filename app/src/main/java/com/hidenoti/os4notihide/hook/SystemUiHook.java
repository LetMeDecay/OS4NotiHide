package com.hidenoti.os4notihide.hook;

import android.app.NotificationChannel;
import android.service.notification.NotificationListenerService;

import androidx.annotation.Nullable;

import com.hidenoti.os4notihide.MainModule;

import java.util.ArrayList;
import java.util.List;

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

/**
 * Multi-layer hooks for com.android.systemui to hide status bar icons of low/minimal
 * importance notifications on HyperOS 4 (Android 15/16/17).
 *
 * Combines:
 * 1. HyperCeiler NotificationImportanceHyperOSFix (StackCoordinator#onAfterRenderList)
 * 2. Modern AOSP NotificationIconsInteractor (shouldShowNotificationIcon + filteredNotifSet)
 * 3. Silent status bar icons state flow & NotificationListener callbacks (without hardcoded arg indexes)
 * 4. Legacy/hybrid NotificationIconAreaController fallback
 * 5. Foreground-service importance clamp workaround via Ranking.getChannel().getImportance()
 */
public final class SystemUiHook {
    private SystemUiHook() {
    }

    private static final int IMPORTANCE_UNKNOWN = -1000;

    private static volatile Object cachedNotifCollection = null;

    public static void hook(PackageReadyParam param) {
        final ClassLoader classLoader = param.getClassLoader();
        cachedNotifCollection = null;

        int stackHooks = hookStackCoordinator(classLoader);
        int interactorHooks = hookNotificationIconsInteractor(classLoader);
        int silentStateHooks = hookSilentIconsVisibility(classLoader);
        int legacyAreaHooks = hookLegacyIconAreaController(classLoader);

        HookHelper.logInfo("SystemUI hooks installed: stack=" + stackHooks
                + ", iconsInteractor=" + interactorHooks
                + ", silentState=" + silentStateHooks
                + ", iconArea=" + legacyAreaHooks);
    }

    /**
     * Layer 1: HyperCeiler's NotificationImportanceHyperOSFix.
     * Filters out low-importance notifications in StackCoordinator#onAfterRenderList
     * (after shade views are rendered, before entries feed status bar icons / ActiveNotificationListRepository).
     */
    private static int hookStackCoordinator(ClassLoader classLoader) {
        HookHelper.MethodHook filterEntriesHook = new HookHelper.MethodHook() {
            @Override
            protected void before(HookHelper.MethodHookParam hookParam) {
                if (!MainModule.isSystemUiHookEnabled()) {
                    return;
                }
                Object[] args = hookParam.getArgs();
                int listArgIndex = -1;
                List<?> entries = null;
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof List<?> list) {
                        listArgIndex = i;
                        entries = list;
                        break;
                    }
                }
                if (entries == null || entries.isEmpty()) {
                    return;
                }

                int maxHidden = MainModule.getMaxHiddenImportance();
                ArrayList<Object> filtered = new ArrayList<>(entries.size());
                boolean changed = false;
                for (Object item : entries) {
                    if (item != null && shouldHideListEntry(item, maxHidden)) {
                        changed = true;
                    } else {
                        filtered.add(item);
                    }
                }
                if (changed) {
                    args[listArgIndex] = filtered;
                }
            }
        };

        int count = 0;
        count += HookHelper.hookAllMethodsOptional(
                "com.android.systemui.statusbar.notification.collection.coordinator.StackCoordinator$attach$1",
                classLoader,
                "onAfterRenderList",
                filterEntriesHook
        );
        count += HookHelper.hookAllMethodsOptional(
                "com.android.systemui.statusbar.notification.collection.coordinator.StackCoordinator",
                classLoader,
                "onAfterRenderList",
                filterEntriesHook
        );
        return count;
    }

    /**
     * Layer 2: Modern Android 15/16/17 NotificationIconsInteractor pipeline.
     * Hooks both the stable named method shouldShowNotificationIcon(...) and legacy lambda fallback.
     */
    private static int hookNotificationIconsInteractor(ClassLoader classLoader) {
        int count = 0;

        // Stable named method in AOSP NotificationIconsInteractor:
        // shouldShowNotificationIcon(model, forceShowHeadsUp, showAmbient, showLowPriority, ...)
        count += HookHelper.hookAllMethodsOptional(
                "com.android.systemui.statusbar.notification.icon.domain.interactor.NotificationIconsInteractor",
                classLoader,
                "shouldShowNotificationIcon",
                new HookHelper.MethodHook() {
                    @Override
                    protected void after(HookHelper.MethodHookParam hookParam) {
                        if (!MainModule.isSystemUiHookEnabled()) {
                            return;
                        }
                        if (!Boolean.TRUE.equals(hookParam.getResult())) {
                            return;
                        }
                        Object[] args = hookParam.getArgs();
                        if (args.length == 0 || args[0] == null) {
                            return;
                        }
                        // Parameter index 2 is showAmbient in AOSP (true for Shade Shelf, false for StatusBar/AOD).
                        // Keep icons in the shade shelf while hiding them in the status bar.
                        if (args.length > 2 && Boolean.TRUE.equals(args[2])) {
                            return;
                        }
                        if (shouldHideModel(args[0], classLoader, MainModule.getMaxHiddenImportance())) {
                            hookParam.setResult(Boolean.FALSE);
                        }
                    }
                }
        );

        // Force showLowPriority=false in NotificationIconsInteractor#filteredNotifSet when showAmbient=false (StatusBar/AOD)
        count += HookHelper.hookAllMethodsOptional(
                "com.android.systemui.statusbar.notification.icon.domain.interactor.NotificationIconsInteractor",
                classLoader,
                "filteredNotifSet",
                new HookHelper.MethodHook() {
                    @Override
                    protected void before(HookHelper.MethodHookParam hookParam) {
                        if (!MainModule.isSystemUiHookEnabled()) {
                            return;
                        }
                        Object[] args = hookParam.getArgs();
                        // (boolean forceShowHeadsUp, boolean showAmbient, boolean showLowPriority, ...)
                        if (args.length >= 3
                                && args[0] instanceof Boolean
                                && args[1] instanceof Boolean showAmbient
                                && !showAmbient
                                && args[2] instanceof Boolean) {
                            args[2] = Boolean.FALSE;
                        }
                    }
                }
        );

        // Fallback for ROMs where shouldShowNotificationIcon is inlined into filteredNotifSet lambda
        String[] lambdaCandidates = {
                "com.android.systemui.statusbar.notification.icon.domain.interactor.NotificationIconsInteractor$filteredNotifSet$1$1",
                "com.android.systemui.statusbar.notification.icon.domain.interactor.NotificationIconsInteractor$filteredNotifSet$1$2",
                "com.android.systemui.statusbar.notification.icon.domain.interactor.NotificationIconsInteractor$filteredNotifSet$1"
        };
        for (String lambdaClass : lambdaCandidates) {
            count += HookHelper.hookAllMethodsOptional(
                    lambdaClass,
                    classLoader,
                    "invoke",
                    new HookHelper.MethodHook() {
                        @Override
                        protected void after(HookHelper.MethodHookParam hookParam) {
                            if (!MainModule.isSystemUiHookEnabled()) {
                                return;
                            }
                            if (!Boolean.TRUE.equals(hookParam.getResult())) {
                                return;
                            }
                            Object thisObj = hookParam.getThisObject();
                            // Only skip when $showAmbient is explicitly true (Shade Shelf),
                            // NOT when $showLowPriority is true (HyperOS often forces showSilentStatusIcons=true).
                            Boolean showAmbient = ReflectHelper.getBooleanFieldIfExists(thisObj, "$showAmbient");
                            if (Boolean.TRUE.equals(showAmbient)) {
                                return;
                            }
                            Object[] args = hookParam.getArgs();
                            if (args.length == 0 || args[0] == null) {
                                return;
                            }
                            if (shouldHideModel(args[0], classLoader, MainModule.getMaxHiddenImportance())) {
                                hookParam.setResult(Boolean.FALSE);
                            }
                        }
                    }
            );
        }

        return count;
    }

    /**
     * Layer 3: Silent status bar icons visibility flags and repositories.
     * Dynamically locates the showSilentStatusIcons field instead of hardcoding constructor arg indices.
     */
    private static int hookSilentIconsVisibility(ClassLoader classLoader) {
        int count = 0;

        HookHelper.MethodHook forceHideSilentHook = new HookHelper.MethodHook() {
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
        };

        if (HookHelper.findAndHookMethodOptional(
                "com.android.systemui.statusbar.notification.MiuiNotificationListener",
                classLoader,
                "onSilentStatusBarIconsVisibilityChanged",
                boolean.class,
                forceHideSilentHook
        )) {
            count++;
        }

        if (HookHelper.findAndHookMethodOptional(
                "com.android.systemui.statusbar.NotificationListener",
                classLoader,
                "onSilentStatusBarIconsVisibilityChanged",
                boolean.class,
                forceHideSilentHook
        )) {
            count++;
        }

        count += HookHelper.hookAllConstructorsOptional(
                "com.android.systemui.statusbar.notification.icon.domain.interactor.StatusBarNotificationIconsInteractor",
                classLoader,
                new HookHelper.MethodHook() {
                    @Override
                    protected void before(HookHelper.MethodHookParam hookParam) {
                        if (!MainModule.isSystemUiHookEnabled()) {
                            return;
                        }
                        for (Object arg : hookParam.getArgs()) {
                            if (arg != null && disableShowSilentStatusIcons(arg, classLoader)) {
                                break;
                            }
                        }
                    }
                }
        );

        String[] repoCandidates = {
                "com.android.systemui.statusbar.notification.data.repository.NotificationListenerSettingsRepository",
                "com.android.systemui.statusbar.notification.domain.interactor.NotificationListenerSettingsRepository"
        };
        for (String repoClass : repoCandidates) {
            count += HookHelper.hookAllConstructorsOptional(
                    repoClass,
                    classLoader,
                    new HookHelper.MethodHook() {
                        @Override
                        protected void after(HookHelper.MethodHookParam hookParam) {
                            if (!MainModule.isSystemUiHookEnabled()) {
                                return;
                            }
                            Object thisObj = hookParam.getThisObject();
                            if (thisObj != null) {
                                disableShowSilentStatusIcons(thisObj, classLoader);
                            }
                        }
                    }
            );
        }

        return count;
    }

    /**
     * Layer 4: Fallback for NotificationIconAreaController-based status bar icon updates.
     */
    private static int hookLegacyIconAreaController(ClassLoader classLoader) {
        int count = 0;
        String cls = "com.android.systemui.statusbar.phone.NotificationIconAreaController";

        count += HookHelper.hookAllMethodsOptional(
                cls,
                classLoader,
                "updateStatusBarIcons",
                new HookHelper.MethodHook() {
                    @Override
                    protected void before(HookHelper.MethodHookParam hookParam) {
                        if (!MainModule.isSystemUiHookEnabled()) {
                            return;
                        }
                        Object thisObj = hookParam.getThisObject();
                        Object entriesObj = ReflectHelper.getObjectFieldIfExists(thisObj, "mNotificationEntries");
                        if (!(entriesObj instanceof List<?> entries) || entries.isEmpty()) {
                            return;
                        }
                        int maxHidden = MainModule.getMaxHiddenImportance();
                        ArrayList<Object> filtered = new ArrayList<>(entries.size());
                        boolean changed = false;
                        for (Object item : entries) {
                            if (item != null && shouldHideListEntry(item, maxHidden)) {
                                changed = true;
                            } else {
                                filtered.add(item);
                            }
                        }
                        if (changed) {
                            ReflectHelper.setObjectFieldIfExists(thisObj, "mNotificationEntries", filtered);
                        }
                    }
                }
        );

        count += HookHelper.hookAllMethodsOptional(
                cls,
                classLoader,
                "shouldShowNotificationIcon",
                new HookHelper.MethodHook() {
                    @Override
                    protected void after(HookHelper.MethodHookParam hookParam) {
                        if (!MainModule.isSystemUiHookEnabled()) {
                            return;
                        }
                        if (!Boolean.TRUE.equals(hookParam.getResult())) {
                            return;
                        }
                        Object[] args = hookParam.getArgs();
                        if (args.length == 0 || args[0] == null) {
                            return;
                        }
                        // (NotificationEntry, boolean showAmbient, boolean showLowPriority, ...)
                        if (args.length > 1 && Boolean.TRUE.equals(args[1])) {
                            return;
                        }
                        if (shouldHideListEntry(args[0], MainModule.getMaxHiddenImportance())) {
                            hookParam.setResult(Boolean.FALSE);
                        }
                    }
                }
        );

        return count;
    }

    private static boolean disableShowSilentStatusIcons(Object holder, ClassLoader classLoader) {
        if (ReflectHelper.findFieldIfExists(holder.getClass(), "showSilentStatusIcons") == null) {
            return false;
        }
        Object currentFlow = ReflectHelper.getObjectFieldIfExists(holder, "showSilentStatusIcons");
        if (currentFlow != null) {
            // If it is already a MutableStateFlow, updating its value notifies existing collectors too.
            ReflectHelper.callMethodIfExists(currentFlow, "setValue", Boolean.FALSE);
        }
        Class<?> stateFlowKtClass = ReflectHelper.findClassIfExists("kotlinx.coroutines.flow.StateFlowKt", classLoader);
        if (stateFlowKtClass != null) {
            Object falseFlow = ReflectHelper.callStaticMethod(stateFlowKtClass, "MutableStateFlow", Boolean.FALSE);
            ReflectHelper.setObjectFieldIfExists(holder, "showSilentStatusIcons", falseFlow);
        }
        return true;
    }

    private static boolean shouldHideListEntry(Object listEntry, int maxHiddenImportance) {
        int importance = resolveEntryImportance(listEntry);
        if (importance >= 0 && importance <= maxHiddenImportance) {
            return true;
        }
        // For GroupEntry whose auto-generated summary has default importance while all children are low-importance
        Object childrenObj = ReflectHelper.callMethodIfExists(listEntry, "getChildren");
        if (childrenObj instanceof List<?> children && !children.isEmpty()) {
            boolean allChildrenHidden = true;
            for (Object child : children) {
                int childImp = child != null ? resolveEntryImportance(child) : IMPORTANCE_UNKNOWN;
                if (childImp < 0 || childImp > maxHiddenImportance) {
                    allChildrenHidden = false;
                    break;
                }
            }
            return allChildrenHidden;
        }
        return false;
    }

    private static boolean shouldHideModel(Object model, ClassLoader classLoader, int maxHiddenImportance) {
        // 1. If model itself is already a NotificationEntry / ListEntry
        int directImp = resolveEntryImportance(model);
        if (directImp >= 0) {
            return directImp <= maxHiddenImportance;
        }

        // 2. Look up NotificationEntry by ActiveNotificationModel.key via NotifCollection
        Object keyObj = ReflectHelper.getObjectFieldIfExists(model, "key");
        if (keyObj instanceof String notifyKey) {
            Object collection = getNotifCollection(classLoader);
            if (collection != null) {
                Object entry = ReflectHelper.callMethodIfExists(collection, "getEntry", notifyKey);
                if (entry != null) {
                    int imp = resolveEntryImportance(entry);
                    if (imp >= 0) {
                        return imp <= maxHiddenImportance;
                    }
                }
            }
        }

        // 3. Fallback directly to ActiveNotificationModel boolean flags (Android 15/16/17 AOSP)
        Boolean isAmbient = ReflectHelper.getBooleanFieldIfExists(model, "isAmbient");
        if (Boolean.TRUE.equals(isAmbient)) {
            return true;
        }
        if (maxHiddenImportance >= 2) {
            Boolean isSilent = ReflectHelper.getBooleanFieldIfExists(model, "isSilent");
            if (Boolean.TRUE.equals(isSilent)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves the effective importance of a NotificationEntry or GroupEntry.
     * Takes min(ranking.getImportance(), ranking.getChannel().getImportance()) when both are valid
     * so foreground-service notifications clamped from IMPORTANCE_MIN (1) to IMPORTANCE_LOW (2)
     * by NotificationManagerService still honor the user's channel importance setting.
     */
    private static int resolveEntryImportance(Object listEntry) {
        Object entry = ReflectHelper.callMethodIfExists(listEntry, "getRepresentativeEntry");
        if (entry == null) {
            entry = listEntry;
        }

        Object ranking = ReflectHelper.callMethodIfExists(entry, "getRanking");
        if (ranking == null) {
            ranking = ReflectHelper.getObjectFieldIfExists(entry, "mRanking");
        }

        int rankingImportance = IMPORTANCE_UNKNOWN;
        int channelImportance = IMPORTANCE_UNKNOWN;

        if (ranking instanceof NotificationListenerService.Ranking r) {
            rankingImportance = r.getImportance();
            NotificationChannel channel = r.getChannel();
            if (channel != null) {
                channelImportance = channel.getImportance();
            }
        } else if (ranking != null) {
            Object impObj = ReflectHelper.callMethodIfExists(ranking, "getImportance");
            if (impObj instanceof Number num) {
                rankingImportance = num.intValue();
            }
            Object channelObj = ReflectHelper.callMethodIfExists(ranking, "getChannel");
            if (channelObj instanceof NotificationChannel channel) {
                channelImportance = channel.getImportance();
            }
        }

        if (rankingImportance < 0) {
            Object directImp = ReflectHelper.callMethodIfExists(entry, "getImportance");
            if (directImp instanceof Number num) {
                rankingImportance = num.intValue();
            }
        }
        if (channelImportance < 0) {
            Object channelObj = ReflectHelper.callMethodIfExists(entry, "getChannel");
            if (channelObj instanceof NotificationChannel channel) {
                channelImportance = channel.getImportance();
            }
        }

        if (rankingImportance >= 0 && channelImportance >= 0) {
            return Math.min(rankingImportance, channelImportance);
        }
        if (channelImportance >= 0) {
            return channelImportance;
        }
        return rankingImportance;
    }

    @Nullable
    private static Object getNotifCollection(ClassLoader classLoader) {
        Object collection = cachedNotifCollection;
        if (collection != null) {
            return collection;
        }
        Object dismissHelper = getDepInstance(
                classLoader,
                "com.android.systemui.statusbar.policy.DismissNotificationHelper"
        );
        if (dismissHelper != null) {
            collection = ReflectHelper.getObjectFieldIfExists(dismissHelper, "notifCollection");
            if (collection != null) {
                cachedNotifCollection = collection;
                return collection;
            }
        }
        collection = getDepInstance(
                classLoader,
                "com.android.systemui.statusbar.notification.collection.notifcollection.CommonNotifCollection"
        );
        if (collection != null) {
            cachedNotifCollection = collection;
        }
        return collection;
    }

    @Nullable
    private static Object getDepInstance(ClassLoader classLoader, String className) {
        try {
            Class<?> dependencyClass = ReflectHelper.findClassIfExists("com.android.systemui.Dependency", classLoader);
            Class<?> targetClass = ReflectHelper.findClassIfExists(className, classLoader);
            if (dependencyClass == null || targetClass == null) {
                return null;
            }
            Object sDependency = ReflectHelper.getStaticObjectFieldIfExists(dependencyClass, "sDependency");
            if (sDependency == null) {
                return null;
            }
            return ReflectHelper.callMethodIfExists(sDependency, "getDependencyInner", targetClass);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
