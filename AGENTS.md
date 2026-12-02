# AGENTS.md

本文件给所有在本仓库工作的 Code Agent 使用。动手前先读一遍。

---

## 1. 临时文件：一律放 `/tmp/MiCalendarWidget`

**这是硬性约定。**

- 构建日志、临时脚本、`dumpsys` / `logcat` 抓取结果、截图、一次性试验代码，全部写到 `/tmp/MiCalendarWidget/`。
- 不要在仓库根目录或任何子目录里创建 `tmp/`、`work/`、`scratch/`、`*.log`、`*.txt`、`*.bak` 之类的临时文件。
- 项目目录只保留源码、资源、文档与 Gradle 配置（`outputs/` 已在 `.gitignore` 中忽略，不再纳入仓库）。
- 原因：仓库已经纳入 git，临时文件很容易被误提交，也会让 `git status` 变脏。

```bash
mkdir -p /tmp/MiCalendarWidget

# 构建日志
./gradlew :app:assembleDebug ... > /tmp/MiCalendarWidget/build.log 2>&1

# 抓取系统状态
adb shell dumpsys appwidget > /tmp/MiCalendarWidget/appwidget.txt
adb logcat -d -v time > /tmp/MiCalendarWidget/logcat.txt

# 临时脚本
/tmp/MiCalendarWidget/probe.sh
```

需要长期保留的内容，放进 `docs/`，不要留在 `/tmp`。

---

## 2. 项目速览

Android 桌面日程小部件，目标设备 Xiaomi 15（Android 16 / HyperOS 3）。

```
AppWidgetProvider + RemoteViews + RemoteViewsService
    ↑ 数据来自 Android Calendar Provider
```

- 数据窗口：今天 + 之后最近 2 个「有日程」的天，向后最多扫 30 天，最多 200 条
- 刷新：`PROVIDER_CHANGED` 广播 + JobScheduler 内容触发 + 30 分钟周期
- 增量：比对 `[today, windowEnd]` 的实例指纹、`zoneId` 与今日定时日程的 `temporalSignature`，都未变且非手动刷新时不重绘

架构细节见 `README.md`。

---

## 3. 构建与安装

仓库自带 Gradle 9.3.1 Wrapper（`./gradlew`）；`debug` 与 `release` 均使用内置 `debug` 签名配置（根目录存在 `debug.keystore` 时优先使用，否则回退到 AGP 默认的 `~/.android/debug.keystore`）：

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=/home/ben/Android/Sdk
export GRADLE_USER_HOME=/tmp/MiCalendarWidget/gradle-home
export ADB=$ANDROID_HOME/platform-tools/adb

# Debug 包
./gradlew :app:assembleDebug --no-daemon --console=plain
$ADB install -r app/build/outputs/apk/debug/app-debug.apk

# Release 包（开启 R8 混淆与资源压缩）
./gradlew :app:assembleRelease --no-daemon --console=plain
$ADB install -r app/build/outputs/apk/release/app-release.apk
```

**只允许 `adb install -r`。禁止 `adb uninstall`。**
卸载会让 APK 路径变化，MIUI 桌面会按旧路径加载资源，出现「载入窗口小部件时出现问题」。
必须卸载时，先让用户删掉桌面小部件，装完再加回来。

---

## 4. 验证方式

优先只读验证，其次看日志。

```bash
# 唯一需要关注的日志 tag
$ADB logcat -s CalendarWidget

# 手动刷新（自定义广播，不受 MIUI 拦截影响）
$ADB shell am broadcast \
  -a com.example.micalendarwidget.ACTION_REFRESH \
  -n com.example.micalendarwidget/.CalendarWidgetProvider

# 小部件状态
$ADB shell dumpsys appwidget | grep -B2 -A6 "micalendarwidget"

# Job 是否注册
$ADB shell dumpsys jobscheduler | grep -A22 "JOB #.*CalendarJobService"

# 包可见性
$ADB shell dumpsys package com.example.micalendarwidget | grep -A6 "^Queries:"
```

刷新日志格式：

```
I/CalendarWidget: refresh src=data changed=false forceList=false days=3 end=2026-11-08 wide=false
```

完整测试用例与观测方法见 `docs/TEST-CASES.md` 和 `docs/TEST-METHODS.md`。

---

## 5. 硬性约束

1. **不要造数据验证 UI。** UI 由用户本人在手机上验收。必须造数时，标题统一用 `__test_` 前缀，并在同一次会话内删除、确认无残留。
2. **不要用 `adb shell am start` 验证应用内的跳转。** shell 拥有全量包可见性，会得到假阳性；必须看真机点击行为或日志里的 `calendar component=...`。
3. **不要用 `adb shell am broadcast -a android.intent.action.PROVIDER_CHANGED` 验证过滤器。** shell 广播不带 `FLAG_RECEIVER_INCLUDE_BACKGROUND`，manifest receiver 会被跳过。看 `dumpsys activity broadcasts` 里真实 Provider 广播的投递记录。
4. **`APPWIDGET_UPDATE` 是受保护广播，shell 发不出去。** 用自定义 `ACTION_REFRESH`（需带 `-n` 显式发送）。
5. **不要把构建生成的 APK 提交到仓库**（`outputs/` 与 `app/build/` 均已忽略）。
6. **MIUI Greezer 会丢弃缓存进程的日历广播**，这是正常的，不要试图通过白名单解决；刷新由 JobScheduler 兜底。

---

## 6. 改动时的注意事项

- 刷新入口统一走 `WidgetRefresher.request(context, fullRoot, ..., forceList)`：
  - 数据变更用 `fullRoot = false`（只刷列表）
  - 日期 / 时区 / 周期刷新用 `fullRoot = true, forceList = false`（容器 + 变化时刷列表）
  - 手动刷新（`ACTION_REFRESH`）用 `fullRoot = true, forceList = true`（容器 + 强制刷列表）
- 数据窗口逻辑在 `CalendarRepository`，`AgendaSnapshot` 的 `signature`、`zoneId` 与 `temporalSignature` 是增量判定的核心，改动时要同步更新 `docs/TEST-CASES.md` 的 `TC-R*` 用例。
- `AndroidManifest.xml` 里的 `<queries>` 不能删，否则「打开日历」会回退到本应用。
- 内容触发的 Job 是一次性的，`CalendarJobService` 每次执行完都必须重新调用 `WidgetJob.scheduleIfNeeded()`（无小部件时自动取消）。
- 集合小部件没有行级更新 API，只能「不刷新」或「刷整个列表」。

---

## 7. 文档

| 文档 | 内容 |
|---|---|
| `README.md` | 项目总览、数据窗口、刷新机制、构建安装 |
| `docs/TEST-CASES.md` | 测试用例（前置条件 / 步骤 / 期望） |
| `docs/TEST-METHODS.md` | 测试方法（环境、观测命令、造数与清理） |
| `docs/ANDROID-CHEATSHEET.md` | Android 命令速查与概念对照 |
| `docs/TROUBLESHOOTING.md` | 已踩过的坑：现象、日志、根因、解法 |

改动行为或接口时，同步更新对应文档。
