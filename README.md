# 日程小部件（MiCalendarWidget）

一款面向小米手机（HyperOS）的轻量桌面日程小部件，基于标准 Android API（`AppWidgetProvider` + `RemoteViews` + `RemoteViewsService`）实现，直接读取系统 `Calendar Provider` 数据，不侵入也不替换系统日历。

---

## 运行环境

| 项目 | 值 |
|---|---|
| 目标设备 | Xiaomi 15，Android 16（SDK 36），HyperOS 3 |
| compileSdk / targetSdk | 35 / 35 |
| minSdk | 26（Android 8.0） |
| 语言 | Kotlin |
| 构建 | Gradle 9.3.1 Wrapper（`./gradlew`）+ Java 17 |
| 系统日历 | `com.android.calendar` 17.10.9.0 |
| 日历入口 | `com.android.calendar/.homepage.AllInOneActivity` |

---

## 功能

- 浅色 / 深色自适应半透明通透玻璃卡片（头部微提亮并配贯通细分割线，`values-night` 自动跟随系统深浅色），根节点使用 `@android:id/background` 适配 Android 12+ 桌面启动过渡动画
- 头部拉开日期（21sp 粗体）与星期（14sp 中灰）层级，右上角为无底色极简细线 `＋` 按钮（按压时显示圆形有界水波纹反馈）
- 按天分组：**今天**直接接在头部分割线下方；未来天用「细分割线 + 主文字色 16sp 日期标题」（紧凑格式 `M月d日星期X`），日期胶囊带局部有界圆角水波纹
- 今天没有日程时显示 `今天没有日程`
- 全列严格左对齐：左侧粗体开始时间 / 中灰结束时间 + 3dp 圆角胶囊事件色竖条 + 15sp 标题，间距舒展；整行作为统一单张可点击卡片（不拆分左右区域），带 10dp 圆角有界水波纹反馈
- 色彩克制：仅保留事件色竖条与进行中开始时间高亮，已结束事件柔和弱化，全天事件排在当天定时事件之前
- 内容超出卡片高度时可滚动，右侧 3dp 主题化滚动条平时自动淡出、滑动时显示
- 点击左上角今日日期胶囊直接打开系统日历「今天」视图；点击未来天日期胶囊跳转到对应日期视图
- 点击右上角 `＋` 直接打开系统日历新建日程页（`ACTION_INSERT`，若当前日历应用不支持单义直达则安全回退到日历首页），不出现「笔记 / Google」选择框
- 点击事件行打开该日程详情页并附带本次实例的起止时间（若当前日历应用不支持单义直达则回退到该事件对应的时间/日期视图）
- 分割线、日期右侧空白区域与 `今天没有日程` 不可点击且无按压高亮（`listSelector="@android:color/transparent"`）
- 手动刷新保留在应用首页（`MainActivity`）「刷新小部件」按钮与内部 `ACTION_REFRESH` 广播中（不再通过点击小部件顶部日期触发）
- 日历数据变更后自动刷新（后台，无需回到桌面）；移除最后一个小部件时自动取消后台监听任务
- 适配 Android 12+ 小部件选择器静态预览（`4×3`）及应用首页实时预览卡片与深浅色系统栏

---

## 数据窗口规则

```
今天（无论有没有日程）
  + 之后最近 2 个「有日程」的天
  + 向后最多扫描 30 天
  + 最多 200 条事件
```

具体规则：

| 规则 | 说明 |
|---|---|
| 今天 | 永远显示。没有日程时插入一行 `今天没有日程` |
| 未来天 | 只显示「有日程」的天，空天直接跳过 |
| 窗口边界 | 最后一个显示日的日期记为 `windowEnd`，用于增量比对 |
| 全天事件 | 按 **UTC 零点**（Android `CalendarContract` 规范）归属日期，跨多天且覆盖今天时归到今天 |
| 跨夜定时事件 | 开始时间早于今天的，归到今天 |
| 已取消事件 | 过滤 |
| 隐藏日历 | 只读取 `CALENDAR_VISIBLE = 1` 的日历；如果该查询失败或返回空集合，则不做过滤 |
| 排序 | 日期升序 → 全天优先 → 开始时间升序 |
| 颜色 | `eventColor` → `calendarColor` → 默认蓝 |

---

## 刷新机制

### 三条触发源

| 触发源 | 入口 | 作用范围 |
|---|---|---|
| 日历数据变更广播 `PROVIDER_CHANGED` | `CalendarWidgetProvider` | 进程活着时立即刷新 |
| JobScheduler 内容变化触发 | `CalendarJobService` | 进程被 MIUI 冻结时也能唤醒 |
| 系统周期 `APPWIDGET_UPDATE`（30 分钟） | `CalendarWidgetProvider.onUpdate()` | 兜底 |

另外还会监听 `TIME_SET` / `TIMEZONE_CHANGED` / `DATE_CHANGED`，以及应用内部显式发送的 `ACTION_REFRESH`（已从公开 `<intent-filter>` 移除以收紧暴露面）。当桌面上最后一个小部件被移除时，`CalendarWidgetProvider.onDisabled()` 会自动取消 JobScheduler 任务并清空内存缓存；`BootReceiver` 仅响应系统 `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` 且仅在存在小部件时才注册任务。

> **为什么需要 JobScheduler：** MIUI 的 Greezer 会直接丢弃发给「已缓存进程」的
> `PROVIDER_CHANGED` 广播（日志 `Greezer Denial`）。系统日历组件是系统应用，
> 不受影响；第三方应用只能靠 JobScheduler 这类由 `system_server` 调度的机制。

### 完整链路

```
日历写库
  ├─ 广播路径（进程活着）
  │    PROVIDER_CHANGED → onReceive → WidgetRefresher.request(fullRoot=false)
  │
  └─ 任务路径（进程被冻结）
       内容变化 → JobScheduler → CalendarJobService
       → WidgetRefresher.request(fullRoot=false)

WidgetRefresher（单线程队列，40ms 合并窗口）
  ├─ fullRoot=false：增量刷新
  │    ├─ 只查 [today, windowEnd]
  │    ├─ 数据指纹、时区与今日时间状态均未变 → 什么都不做（0 次桌面重绘）
  │    └─ 数据、时区或今日进行中/已结束状态有变化 → 重建列表 + notifyAppWidgetViewDataChanged
  │
  └─ fullRoot=true：容器 + 数据
       ├─ 全量重建快照
       ├─ updateAppWidget（今日跳转胶囊、＋ 新建入口、adapter 与列表路由模板）
       └─ 数据/时区/今日时间状态变化，或手动刷新（forceList=true）时 notifyAppWidgetViewDataChanged
```

### 增量判定

缓存里保存 `[today, windowEnd]` 内所有实例的指纹，同时记录当前时区 ID（`zoneId`）与今天定时日程的时间状态签名（`temporalSignature`：未开始 / 进行中 / 已结束）：

```
EVENT_ID | 标题 | 开始 | 结束 | 颜色 | 全天
```

每次数据变更只查这一段并比对：指纹、时区和今日时间状态都相同就完全不刷新。这样「修改窗口外的日程」不会引起任何桌面重绘；同时当今天的定时日程跨过开始/结束时间，或用户手动点击刷新时，列表会及时更新高亮与灰态。

### 缓存

`AgendaCache` 是进程内缓存：

- 刷新时先查好数据放进缓存，桌面绑定 `CalendarWidgetService` 时直接命中；
- 缓存超过 3 秒（`FRESH_MS`）或日期 / 时区（`today` / `zoneId`）发生变化就当不可信，绑定阶段会做一次增量校验，保证不显示旧数据；
- 只放内存、不落盘：进程被回收时最坏情况是回到「绑定时再查」。

### 刷新日志

唯一需要关注的日志 tag 是 `CalendarWidget`：

```
I/CalendarWidget: refresh src=data changed=false forceList=false days=3 end=2026-11-08 wide=false
I/CalendarWidget: refresh src=container changed=true forceList=true days=3 end=2026-11-08 wide=false
I/CalendarWidget: calendar component=ComponentInfo{com.android.calendar/com.android.calendar.homepage.AllInOneActivity} (explicit)
```

| 字段 | 含义 |
|---|---|
| `src` | `data` = 只刷列表；`container` = 容器 + 列表 |
| `changed` | 数据指纹、时区或今日时间状态是否变化；`false` 且 `forceList=false` 时不触发桌面重绘 |
| `forceList` | 是否强制重绑列表（仅手动刷新 `ACTION_REFRESH` 为 `true`） |
| `days` | 当前显示的天数（今天 + 最多 2 个未来天） |
| `end` | `windowEnd` |
| `wide` | 30 天内不足 2 个有日程的天，任何变更都会全量重算 |

---

## 目录结构

```
app/src/main/
├── AndroidManifest.xml                    权限、组件、包可见性 <queries>
├── java/com/example/micalendarwidget/
│   ├── CalendarWidgetProvider.kt          广播入口（APPWIDGET_UPDATE / PROVIDER_CHANGED / 时间变更）
│   ├── WidgetRefresher.kt                 刷新队列 + 增量刷新 + RemoteViews 组装
│   ├── CalendarWidgetService.kt           ListView 的 RemoteViewsFactory，负责行渲染
│   ├── CalendarRepository.kt              数据窗口、增量比对、Calendar Provider 查询
│   ├── AgendaCache.kt                     进程内快照缓存（含 3 秒新鲜度）
│   ├── CalendarLauncher.kt                日历组件解析、新建/详情路由与安全回退
│   ├── WidgetJob.kt                       JobScheduler 注册（内容变化触发）
│   ├── CalendarJobService.kt              内容变化时被系统拉起
│   ├── BootReceiver.kt                    开机 / 覆盖安装后重新注册任务
│   └── MainActivity.kt                    权限申请、手动刷新入口
└── res/
    ├── layout/widget_calendar.xml         卡片根布局（@android:id/background + 今日胶囊 + ListView + 权限引导）
    ├── layout/widget_calendar_preview.xml 小部件选择器与首页内嵌的静态预览布局
    ├── layout/widget_event_row.xml        事件行（两行时间 + 圆角色条 + 标题，统一卡片点击态）
    ├── layout/widget_day_header.xml       天标题（独立分割线 + 紧凑日期胶囊）
    ├── layout/widget_empty_state.xml      `今天没有日程`
    ├── drawable/widget_background.xml     半透明圆角背景 + 1dp 高光边框
    ├── drawable/widget_header_bg.xml      头部微提亮顶部圆角背景
    ├── drawable/widget_scrollbar.xml      3dp 主题化滚动条
    ├── drawable/event_color_bar.xml       圆角胶囊事件色条模板
    ├── drawable/ic_widget_add.xml         右上角极简细线矢量加号图标
    ├── drawable/widget_add_bg.xml         右上角圆形有界水波纹背景
    ├── drawable/widget_chip_ripple.xml    日期胶囊 10dp 圆角有界水波纹
    ├── drawable/widget_row_ripple.xml     事件行统一 10dp 圆角有界水波纹
    ├── drawable/widget_cta_pill_bg.xml    未授权态引导按钮底色
    ├── values/colors.xml                  浅色主题配色
    ├── values/strings.xml                 小部件描述文案
    ├── values/styles.xml                  浅色应用主题
    ├── values-night/colors.xml            深色主题配色
    ├── values-night/styles.xml            深色应用主题
    └── xml/calendar_widget_info.xml       尺寸、预览布局、描述与 30 分钟更新周期
```

---

## 构建与安装

仓库已内置 Gradle 9.3.1 Wrapper（`./gradlew`）与常用 [Makefile](Makefile)，本地只需准备 JDK 17 与 Android SDK：

### 方式一：使用 `Makefile`（推荐）

设置好 `JAVA_HOME` 与 `ANDROID_HOME` 后可直接执行：

```bash
make help             # 查看所有可用目标
make check-env        # 检查 JDK (>=17)、Android SDK 35 与 ./gradlew (>=8)
make debug            # 构建 Debug APK 并汇总到 outputs/MiCalendarWidget-debug.apk
make release          # 构建 Release APK（R8 混淆+资源压缩）并汇总到 outputs/MiCalendarWidget-release.apk
make install          # 构建 Debug 并通过 adb install -r 覆盖安装
make install-release  # 构建 Release 并通过 adb install -r 覆盖安装
make refresh          # 发送 ACTION_REFRESH 广播手动刷新桌面小部件
make log              # 查看 CalendarWidget 日志
make status           # 查看小部件、JobScheduler 及包可见性状态
make clean            # 清理 Gradle 构建产物（保留 outputs/ 成品）
make clean-tmp        # 清理构建日志临时目录 (/tmp/MiCalendarWidget)
```

> `Makefile` 默认将构建日志写入 `/tmp/MiCalendarWidget/`，将 Gradle 缓存放在 `.gradle-home/`（已在 `.gitignore` 中忽略，系统重启不丢缓存），并将成品 APK 复制到已忽略的 `outputs/` 目录。

### 方式二：直接调用 `./gradlew`

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=/home/ben/Android/Sdk
export GRADLE_USER_HOME=/tmp/MiCalendarWidget/gradle-home

# Debug 包
./gradlew :app:assembleDebug --no-daemon --console=plain
$ANDROID_HOME/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk

# Release 包（开启 R8 混淆与资源压缩）
./gradlew :app:assembleRelease --no-daemon --console=plain
$ANDROID_HOME/platform-tools/adb install -r app/build/outputs/apk/release/app-release.apk
```

> 签名回退：仓库根目录存在 `debug.keystore` 时优先使用它；否则自动沿用 AGP 默认的 `~/.android/debug.keystore`（不存在时自动生成）。`outputs/` 目录已加入 `.gitignore`，直接调用 `./gradlew` 时从 `app/build/outputs/apk/` 安装即可。

**务必使用 `install -r` 覆盖安装，不要卸载重装。** 卸载会让 APK 路径变化，MIUI 桌面可能继续按旧路径加载资源，表现为「载入窗口小部件时出现问题」（详见 `docs/TROUBLESHOOTING.md` 第 1 条）。

首次使用：

1. 打开应用，授予日历权限；
2. 回到桌面长按空白处 → 小部件 → 添加「日程小部件」。

---

## 权限

| 权限 | 用途 |
|---|---|
| `android.permission.READ_CALENDAR` | 读取日程（必需） |
| `android.permission.RECEIVE_BOOT_COMPLETED` | 开机后按需重新注册 JobScheduler 任务 |

`AndroidManifest.xml` 里的 `<queries>` 是 Android 11+ 的包可见性声明。缺少它会导致 `getActivityInfo(com.android.calendar)` 抛异常，「打开日历」回退到本应用自己的 Activity。

---

## 已知限制

- **MIUI Greezer**：缓存进程收不到日历广播，只能靠 JobScheduler 兜底，延迟约 1–5 秒。
- **屏幕熄灭时 Job 会被推迟**：点亮屏幕 / 回到桌面时，绑定阶段会做一次增量校验，数据仍然正确。
- **进程被杀后的第一次刷新**：缓存为空，会做一次全量重建并重绘一次，之后恢复增量。
- **小部件集合没有「只更新某一行」的 API**：只能选择「完全刷新」或「只刷列表不刷容器」。
- **桌面缓存 APK 路径**：卸载重装后可能需要重启一次桌面。

---

## 相关文档

| 文档 | 内容 |
|---|---|
| [`docs/TEST-CASES.md`](docs/TEST-CASES.md) | 测试用例：前置条件、步骤、期望结果 |
| [`docs/TEST-METHODS.md`](docs/TEST-METHODS.md) | 测试方法：环境准备、观测命令、数据造数与清理 |
| [`docs/ANDROID-CHEATSHEET.md`](docs/ANDROID-CHEATSHEET.md) | 面向零 Android 经验的命令速查与概念对照 |
| [`docs/TROUBLESHOOTING.md`](docs/TROUBLESHOOTING.md) | 本次开发踩过的坑：现象、日志、根因、解法 |
| [`docs/issues/2026-11-05/ISSUE-00-index.md`](docs/issues/2026-11-05/ISSUE-00-index.md) | 历史问题排查与 API 调研归档（2026-11-05） |
