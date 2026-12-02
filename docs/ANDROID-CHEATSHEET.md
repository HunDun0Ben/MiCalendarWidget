# Android 命令速查（写给没接触过 Android 的开发者）

假设你会 Java / 后端，但第一次接触 Android。本文分三部分：

1. 概念对照：把 Android 名词映射到你熟悉的东西
2. 命令：这次开发里实际用到的，按用途分组
3. 输出怎么读：`logcat` / `dumpsys` 的关键字段

---

## 一、概念对照

| Android 概念 | 你可以这样理解 |
|---|---|
| **APK** | 一个 jar 包 + 资源文件 + 签名，本质是 zip |
| **Gradle** | Maven，但构建脚本是 Kotlin DSL（`build.gradle.kts`） |
| **`AndroidManifest.xml`** | 应用的装配清单：声明有哪些组件、要什么权限、能被谁看见 |
| **Activity** | 一个页面（≈ 一个 Controller + 它的 View） |
| **Service** | 没有界面的后台组件 |
| **BroadcastReceiver** | 跨进程事件监听器，由系统或其它应用投递 Intent 触发 |
| **ContentProvider** | 用 `content://` URI 寻址的数据库 RPC |
| **Intent** | 一次「我要做什么」的请求（显式：点名组件；隐式：声明动作） |
| **PendingIntent** | 把一个 Intent 交给别人（桌面、系统）代你触发 |
| **AppWidget** | 桌面小部件，运行在**桌面进程**里，不在你的进程里 |
| **RemoteViews** | 跨进程 UI DSL：只能 `setText` / `setOnClickPendingIntent`，不能读 |
| **RemoteViewsService** | 给 ListView 这类「集合小部件」按需提供数据的服务 |
| **JobScheduler** | 系统托管的任务：满足条件（网络/充电/内容变化）才执行 |
| **Doze** | 系统省电模式，会推迟后台任务 |
| **MIUI Greezer** | 小米自己的应用冻结/广播拦截机制，比 AOSP 更激进 |

一个关键认知：

> 小部件的**视图**在桌面进程，**数据**在你的进程。
> 你只能把 RemoteViews「推」过去，桌面再按需绑定你的 Service 拉数据。

---

## 二、命令

### 2.1 环境变量

以下为 Linux 宿主机示例（请按本机 JDK 17 与 Android SDK 实际路径替换）：

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=/home/ben/Android/Sdk
export GRADLE_USER_HOME=/tmp/MiCalendarWidget/gradle-home
export ADB=$ANDROID_HOME/platform-tools/adb
```

| 变量 | 作用 | 为什么这么设 |
|---|---|---|
| `JAVA_HOME` | 指定 JDK | AGP 8.x 需要 JDK 17 |
| `ANDROID_HOME` | 指定 Android SDK | Gradle 找不到 SDK 时会报 `SDK location not found` |
| `GRADLE_USER_HOME` | Gradle 缓存目录 | 可选，放到 `/tmp` 避免污染 `~/.gradle` |
| `ADB` | 方便调用 | 避免每次写全路径 |

本地 `local.properties`（已被 `.gitignore` 忽略）中也可指定 SDK 路径：

```properties
sdk.dir=/你的/Android/Sdk路径
```

### 2.2 构建

项目已自带 Gradle Wrapper（`gradlew`，对应 `gradle/wrapper/gradle-wrapper.properties` 中的 **Gradle 9.3.1**），无需本机单独安装 Gradle：

```bash
# Debug 包（开发调试）
./gradlew :app:assembleDebug --no-daemon --console=plain

# Release 包（开启 R8 混淆与资源压缩）
./gradlew :app:assembleRelease --no-daemon --console=plain
```

| 参数 | 作用 |
|---|---|
| `:app:assembleDebug` | 构建 app 模块的 debug 变体 |
| `:app:assembleRelease` | 构建 app 模块的 release 变体（开启 `isMinifyEnabled` / `isShrinkResources`） |
| `--no-daemon` | 不常驻守护进程（CI / 脚本里更稳） |
| `--console=plain` | 日志不打进度条，方便 grep |

产物：

```
app/build/outputs/apk/debug/app-debug.apk
app/build/outputs/apk/release/app-release.apk
```

常用变体：

```bash
# 只看编译错误
./gradlew :app:compileDebugKotlin --no-daemon --console=plain 2>&1 | grep -E "^e:"

# 清理重建
./gradlew clean :app:assembleDebug --no-daemon --console=plain
```

### 2.3 设备与安装

| 命令 | 作用 |
|---|---|
| `adb devices` | 列出已连接设备；`device` 才是可用状态 |
| `adb install -r x.apk` | **覆盖安装**（保留数据） |
| `adb uninstall <pkg>` | 卸载（**本项目不要用**，见 TROUBLESHOOTING 第 1 条） |
| `adb shell pm path <pkg>` | 查 APK 实际路径 |
| `adb shell pm list packages \| grep xxx` | 查包是否安装 |
| `adb shell dumpsys package <pkg>` | 包的完整信息：版本、权限、组件、可见性 |

### 2.4 日志

| 命令 | 作用 |
|---|---|
| `adb logcat -c` | 清空日志缓冲区（每次测试前先做） |
| `adb logcat -d` | 一次性打印当前缓冲（不阻塞） |
| `adb logcat -s TAG` | 只看某个 tag（本项目 `CalendarWidget`） |
| `adb logcat -v time` | 带时间戳 |
| `adb logcat -d -v time \| grep xxx` | 最常用的组合 |

日志级别：`V` < `D` < `I` < `W` < `E` < `F`。

### 2.5 组件控制

| 命令 | 作用 |
|---|---|
| `adb shell am start -n <pkg>/<activity>` | 启动页面 |
| `adb shell am broadcast -a <action> -n <pkg>/<receiver>` | 发广播 |
| `adb shell am force-stop <pkg>` | 强制停止应用 |
| `adb shell am kill <pkg>` | 只杀后台进程（前台无效） |
| `adb shell input keyevent KEYCODE_HOME` | 按 Home |
| `adb shell input keyevent KEYCODE_WAKEUP` | 点亮屏幕 |
| `adb shell input keyevent KEYCODE_SLEEP` | 熄灭屏幕 |

### 2.6 系统状态（`dumpsys`）

`dumpsys` 是「把某个系统服务的内部状态打印出来」，输出很大，通常要 grep。

| 命令 | 看什么 |
|---|---|
| `dumpsys appwidget` | 小部件实例、宿主、RemoteViews、是否有僵尸 |
| `dumpsys jobscheduler` | Job 注册、约束是否满足、执行历史 |
| `dumpsys activity broadcasts` | 广播投递记录：谁收到了、谁被跳过、为什么 |
| `dumpsys activity processes` | 进程状态（cached / frozen / adj） |
| `dumpsys power` | 屏幕状态（`mWakefulness=Awake/Dozing`） |
| `dumpsys deviceidle` | Doze 白名单 |
| `dumpsys package <pkg>` | 权限、组件、`Queries`（包可见性） |

### 2.7 数据（ContentProvider）

| 命令 | 作用 |
|---|---|
| `content query --uri <uri> --projection a:b:c` | 查 |
| `content insert --uri <uri> --bind k:s:v` | 插 |
| `content delete --uri <uri>/<id>` | 删 |
| `content update --uri <uri>/<id> --bind k:i:1` | 改 |

`--bind` 的类型前缀：

| 前缀 | 类型 |
|---|---|
| `s` | String |
| `i` | int |
| `l` | long |
| `f` | float |
| `b` | boolean |

### 2.8 本项目专用

```bash
export PKG=com.example.micalendarwidget

# 手动刷新小部件（最常用）
$ADB shell am broadcast -a com.example.micalendarwidget.ACTION_REFRESH \
  -n $PKG/.CalendarWidgetProvider

# 只看我们的日志
$ADB logcat -s CalendarWidget

# 小部件状态
$ADB shell dumpsys appwidget | grep -B2 -A6 "micalendarwidget"

# Job 状态
$ADB shell dumpsys jobscheduler | grep -A22 "JOB #.*CalendarJobService"

# 包可见性（打不开日历先看这个）
$ADB shell dumpsys package $PKG | grep -A8 "^Queries:"

# 日历原始数据
$ADB shell content query --uri content://com.android.calendar/events \
  --projection _id:title:dtstart:dtend:allDay

# 桌面容器重绘次数（仅统计 updateAppWidget，列表重绑需看 logcat 的 changed/forceList）
$ADB logcat -d -v time | grep -c "updateAppWidgetInstanceLocked.*micalendarwidget"

# 快速切换系统深色 / 浅色模式（验证 values-night 与 RemoteViews.setColorStateList）
$ADB shell cmd uimode night yes   # 切深色
$ADB shell cmd uimode night no    # 切浅色
$ADB shell cmd uimode night auto  # 恢复自动
```

---

## 三、输出怎么读

### 3.1 logcat 一行

```
11-04 06:42:04.228 I/CalendarWidget(24295): refresh src=data changed=false forceList=false ...
 │        │         │       │        │         │
 │        │         │       │        │         └─ 消息
 │        │         │       │        └─ 进程 pid
 │        │         │       └─ tag
 │        │         └─ 级别 I
 │        └─ 时间
 └─ 日期
```

### 3.2 `dumpsys appwidget` 关键字段

```
[1] id=14
  host=HostId{... pkg=com.miui.home}        ← 宿主是桌面
  provider=ProviderId{... micalendarwidget}  ← 我们的 Provider
  views=android.widget.RemoteViews@...       ← 容器已下发
```

出现 `isZombie=true` 或 `views=null` 说明状态异常。

### 3.3 `dumpsys jobscheduler` 关键字段

```
JOB #u0a392/3233: ... CalendarJobService
  JobInfo:
    Trigger content URIs:
      1 content://com.android.calendar
  Satisfied constraints: ... CONTENT_TRIGGER ...
  Tracking: CONTENT QUOTA
```

`ContentTrigger` 在「满足」里 = 已经检测到内容变化。

### 3.4 `dumpsys activity broadcasts` 关键字段

```
DELIVERED scheduled +1ms terminal +4ms (2) #2: (manifest)
  name=com.example.micalendarwidget.CalendarWidgetProvider
```

或：

```
SKIPPED terminal-enq +13ms (10) #10: (manifest)
  reason: Greezer Denial
```

---

## 四、容易踩的坑（命令层面）

| 现象 | 原因 | 正确做法 |
|---|---|---|
| `am broadcast` 成功但应用没反应 | 广播没带 `FLAG_RECEIVER_INCLUDE_BACKGROUND`，系统跳过 manifest receiver | 用真实数据变更触发，或改用自定义 ACTION_REFRESH |
| `am start` 能打开日历，但应用里打不开 | shell 有全量包可见性，应用没有 | 检查 `<queries>`，用 `dumpsys package ... Queries` 确认 |
| 日志里没有自己的 tag | 进程没被拉起，或 `logcat -c` 之后没触发 | 先 `am broadcast` 手动触发一次 |
| `install` 后小部件显示错误 | 卸载重装导致 APK 路径变化，桌面缓存旧路径 | 用 `install -r`；必要时重启桌面 |
| `dumpsys` 输出找不到目标 | 输出太大被截断 | 重定向到文件再 grep |
| `content insert` 时间全错 | `dtstart` 需要毫秒时间戳，且 `--bind` 用 `l` | `$(date -d '...' +%s)000` + `dtstart:l:` |
| `am kill` 杀不掉 | 应用在前台 | 先按 Home，再杀 |

---

## 五、术语补充

| 术语 | 说明 |
|---|---|
| debug / release 变体 | `debug` 用于开发调试，`release` 开启 `isMinifyEnabled`（R8 混淆）与 `isShrinkResources`（资源压缩）；两者均使用 `debug` 签名配置（根目录存在 `debug.keystore` 时优先使用，否则自动回退到 AGP 默认生成的 `~/.android/debug.keystore`），可直接覆盖安装 |
| `R.id.xxx` | 资源 id，编译期生成，运行时是一个 int |
| `resource id` 冲突 | 覆盖安装时资源 id 可能变化；桌面缓存旧 id 会 `Resources$NotFoundException` |
| `exported` | 组件是否允许其它应用调用；Android 12+ 必须显式声明 |
| `targetSdk` | 声明「我按哪个版本的规则运行」，影响权限/后台限制 |
| `FLAG_IMMUTABLE` | PendingIntent 不可被填充方修改（安全要求） |
| `FLAG_MUTABLE` | 允许 fill-in Intent 补充数据（集合小部件的行点击需要） |
| `goAsync()` | BroadcastReceiver 里做异步工作，避免 10 秒超时 ANR |
