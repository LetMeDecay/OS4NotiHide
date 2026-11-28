# OS4通知隐藏 (OS4NotiHide)

从 [monwf/customiuizer](https://github.com/monwf/customiuizer)（米客 / Pengeek）独立剥离的「通知重要程度设置 & 低重要程度通知状态栏图标隐藏」Xposed 模块，适配 **HyperOS 4（Android 15~17+）** 与 **Vector（Xposed 2.0 / libxposed API 101+）**，仅构建 `arm64-v8a` 版本。

## 功能说明

1. **系统设置 (`com.android.settings`)**
   - Hook `BaseNotificationSettings#setPrefVisible`，强制显示被系统隐藏的 `importance`（重要程度）选项。
   - Hook `ChannelNotificationSettings#setupChannelDefaultPrefs`，回填 `mBackupImportance` 并注册 `OnPreferenceChangeListener`，在切换重要程度时同步写入 `NotificationChannel#setImportance`、`lockFields(4)` 及 `mBackend.updateChannel(...)`。
2. **系统界面 (`com.android.systemui`)**
   - Hook `MiuiNotificationListener#onSilentStatusBarIconsVisibilityChanged(boolean)`，强制隐藏静默通知状态栏图标。
   - Hook `StatusBarNotificationIconsInteractor` 构造方法，将 `showSilentStatusIcons` 置为 `MutableStateFlow(false)`。
   - Hook `NotificationIconsInteractor$filteredNotifSet$1$1#invoke(Object)`，过滤 `importance <= 1`（`IMPORTANCE_MIN`）的通知，隐藏其状态栏通知图标（下拉通知栏仍可正常查看）。

## 环境要求

- 系统：HyperOS 4（`minSdk 35`，Android 15 / 16 / 17+，仅 `arm64-v8a`）
- 框架：Vector（支持 `libxposed API 101` 及以上，如 Vector 2.1 / 2.2+）

## 使用方式

1. 前往 [Releases](https://github.com/LetMeDecay/OS4NotiHide/releases) 下载 `OS4NotiHide-v*-arm64-v8a.apk` 并安装。
2. 在 **Vector 管理器** 中启用 **OS4通知隐藏**（模块已通过 `META-INF/xposed/module.prop` 声明 `staticScope=true`，自动锁定作用域为 `com.android.settings` 与 `com.android.systemui`）。
3. 重启系统界面或重启手机（默认两项功能均已开启，无需额外配置即可生效）。
4. 进入 **系统设置 → 通知与状态栏 → 应用通知 → 选择应用 → 通知类别**，将目标类别的 **重要程度** 调整为最低级别，即可隐藏其状态栏图标。

## 构建命令

```bash
./gradlew assembleRelease
```

## 致谢与许可

- 本项目 Fork 自 [monwf/customiuizer](https://github.com/monwf/customiuizer)，核心 Hook 思路源自米客 / Pengeek 及 Mikanoshi 的 [CustoMIUIzer](https://code.highspec.ru/Mikanoshi/CustoMIUIzer)。
- 遵循 [GNU General Public License v3.0](LICENSE) 开源协议。
