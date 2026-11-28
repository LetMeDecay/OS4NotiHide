# OS4通知隐藏 (OS4NotiHide)

从 [monwf/customiuizer](https://github.com/monwf/customiuizer)（米客 / Pengeek）独立剥离并结合 [ReChronoRain/HyperCeiler](https://github.com/ReChronoRain/HyperCeiler) 修复方案增强的「通知重要程度设置 & 低重要程度通知状态栏图标隐藏」Xposed 模块，适配 **HyperOS 4（Android 15~17+）** 与 **Vector（Xposed 2.0 / libxposed API 101+）**，仅构建 `arm64-v8a` 版本。

## 功能说明

1. **系统设置 (`com.android.settings`)**
   - Hook `BaseNotificationSettings#setPrefVisible`，强制显示被系统隐藏的 `importance`（重要程度）选项。
   - Hook `ChannelNotificationSettings#setupChannelDefaultPrefs`（所有重载，兼容 MIUI 与 AOSP 路径），优先从 `mChannel.getImportance()` 回显当前重要程度并始终绑定 `OnPreferenceChangeListener`，修改后同步写入 `NotificationChannel#setImportance`、`lockFields(4)` 及 `mBackend.updateChannel(...)`。
2. **系统界面 (`com.android.systemui`)**
   - **StackCoordinator 管线过滤**（参考 HyperCeiler `NotificationImportanceHyperOSFix`）：Hook `StackCoordinator#onAfterRenderList` 与 `StackCoordinator$attach$1#onAfterRenderList`，在通知栏渲染后、下发状态栏图标前过滤低重要程度通知（支持通知组 `GroupEntry`）。
   - **前景常驻服务提权兼容**：同时读取 `Ranking#getImportance()` 与 `Ranking#getChannel()#getImportance()` 并取有效较小值，解决系统将 `FLAG_FOREGROUND_SERVICE` 常驻通知从 `IMPORTANCE_MIN (1)` 强制提权至 `IMPORTANCE_LOW (2)` 导致无法隐藏的问题。
   - **现代 & 传统双图标管线兜底**：动态 Hook `NotificationIconsInteractor#shouldShowNotificationIcon` / `filteredNotifSet`、`StatusBarNotificationIconsInteractor` 与 `NotificationListenerSettingsRepository#showSilentStatusIcons`（不再写死构造参数下标或单一 lambda 名称）、`MiuiNotificationListener` / `NotificationListener` 以及 `NotificationIconAreaController`。
   - **可选隐藏阈值**：默认隐藏「低」（`importance <= 1` / `IMPORTANCE_MIN`），可在模块页面一键开启「同时隐藏『中』（静默）级别图标」（`importance <= 2` / `IMPORTANCE_LOW`）。

## 环境要求

- 系统：HyperOS 4（`minSdk 35`，Android 15 / 16 / 17+，仅 `arm64-v8a`）
- 框架：Vector（支持 `libxposed API 101` 及以上，如 Vector 2.1 / 2.2+）

## 使用方式

1. 前往 [Releases](https://github.com/LetMeDecay/OS4NotiHide/releases) 下载 `OS4NotiHide-v*-arm64-v8a.apk` 并安装。
2. 在 **Vector 管理器** 中启用 **OS4通知隐藏**，并在作用域列表中**同时勾选「系统设置 (`com.android.settings`)」和「系统界面 (`com.android.systemui`)」**（`staticScope=true` 会将可选列表限定为这两个系统应用，但仍需手动勾选生效）。
3. 重启系统界面或重启手机（默认两项功能均已开启，无需额外配置即可生效）。
4. 进入 **系统设置 → 通知与状态栏 → 应用通知 → 选择应用 → 通知类别**，将目标类别的 **重要程度** 调整为「低」（或开启“同时隐藏「中」级别图标”后调为「中」），即可隐藏其状态栏图标。

## 构建命令

```bash
./gradlew assembleRelease
```

## 致谢与许可

- 本项目 Fork 自 [monwf/customiuizer](https://github.com/monwf/customiuizer)，核心 Hook 与 HyperOS 适配方案参考了米客 / Pengeek、[ReChronoRain/HyperCeiler](https://github.com/ReChronoRain/HyperCeiler) 及 Mikanoshi 的 [CustoMIUIzer](https://code.highspec.ru/Mikanoshi/CustoMIUIzer)。
- 遵循 [GNU General Public License v3.0](LICENSE) 开源协议。
