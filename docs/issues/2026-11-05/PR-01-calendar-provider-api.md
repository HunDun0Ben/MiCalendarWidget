# PR-01 技术调研：Android 原生日历数据读取能力与厂商扩展

> PR ID: `PR-01`
> 类型：技术调研（只读，无代码变更）
> 依据：`android-35/android.jar` 的 `javap` 签名核对 + AOSP 公开契约；设备未连接，厂商部分未实测

## 状态

调研完成，待评审。本文只描述平台能力与对当前实现的影响，不包含代码改动。

## 结论摘要

1. Android 没有公开的 SQL 接口，唯一入口是 `CalendarContract` 定义的 ContentProvider（AOSP authority：`com.android.calendar`）。
2. **单条**：支持，按 `Events.CONTENT_URI/<_ID>` 读写；一次取事件 + 参与人 + 提醒用 `EventsEntity`。
3. **批量**：写支持 `applyBatch` / `bulkInsert`；**读没有批量接口**，一次 query 一个 Cursor。
4. **范围查询**：支持，但是受限形态（projection / selection / sortOrder），没有 JOIN、GROUP BY、LIMIT。时间范围写在 URI path 里，必须走 `Instances` 才能展开重复日程。
5. 厂商（MIUI/HyperOS、One UI、EMUI 等）普遍保留 AOSP provider 以兼容 `CalendarContract`，额外能力放在私有 authority，没有公开契约，不应依赖。

## 一、接口边界

| 维度 | 能力 |
|---|---|
| 访问方式 | `ContentResolver.query/insert/update/delete/applyBatch/bulkInsert` |
| 查询语言 | 固定 URI + 列投影 + `WHERE` 形式的 selection + `ORDER BY` |
| 跨表 JOIN | 只有 provider 预置的 `Instances`（Events ⨝ Calendars）与 `*Entity`（主表 + 子表） |
| 聚合 / 子查询 / LIMIT | 不支持 |
| 直接 SQLite 文件访问 | 不允许（provider 私有目录） |

## 二、表与 URI

| 用途 | 契约类 | AOSP 路径 |
|---|---|---|
| 日历（账户、颜色、可见性） | `Calendars` | `calendars` |
| 事件主记录（含 `RRULE`） | `Events` | `events` |
| 展开后的实例 | `Instances` | `instances/when/<begin>/<end>` |
| 参与人 | `Attendees` | `attendees` |
| 提醒 | `Reminders` | `reminders` |
| 已排定闹钟 | `CalendarAlerts` | `calendar_alerts` |
| 颜色 | `Colors` | `colors` |
| 扩展属性 | `ExtendedProperties` | `extendedproperties` |
| 事件 + 子表 | `EventsEntity` | `event_entities` |
| 日历 + 子表 | `CalendarEntity` | `calendar_entities` |

`Instances` 实现 `EventsColumns` 与 `CalendarColumns`，因此事件列（`TITLE`、`ALL_DAY`、`RRULE`、`STATUS`…）和日历列（`CALENDAR_COLOR`、`VISIBLE`、`ACCOUNT_NAME`…）可以在同一次查询里直接取。

`Instances` 的公开辅助 API：

```java
Cursor query(ContentResolver cr, String[] projection, long begin, long end)
Cursor query(ContentResolver cr, String[] projection, long begin, long end, String searchQuery)
```

另有 `CONTENT_BY_DAY_URI`、`CONTENT_SEARCH_URI`、`CONTENT_SEARCH_BY_DAY_URI`，以及 Android for Work 的 `ENTERPRISE_*` 变体。

## 三、单个日程

```kotlin
val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
resolver.query(uri, projection, null, null, null)
```

- 单行 `query/update/delete` 都成立。
- **没有** `Events.CONTENT_LOOKUP_URI`（API 35 stub 实测没有该字段），不能像 Contacts 那样用 lookup key 定位。
- 一次拿全：`EventsEntity.CONTENT_URI` + `EventsEntity.newEntityIterator(cursor, resolver)`，子游标里是 attendees / reminders。
- 重复日程的「某一次」没有独立 ID，身份是 `(EVENT_ID, BEGIN)`；改/删单次必须走 `Events.CONTENT_EXCEPTION_URI`，配合 `ORIGINAL_ID` / `ORIGINAL_SYNC_ID` / `ORIGINAL_INSTANCE_TIME`。
- 事件可携带 `CUSTOM_APP_URI`、`UID_2445`，但 provider 不提供按其查询的 URI，需要自己写 selection。

## 四、批量

读：

- 没有 `applyBatch` 式的批量查询，也没有跨 URI 的 join。
- 「批量」只能是：一次查宽范围后内存分组（本项目做法），或多 URI 并发 + `CancellationSignal`。

写：

```kotlin
val ops = arrayOf(
    ContentProviderOperation.newInsert(Events.CONTENT_URI)
        .withValue(Events.CALENDAR_ID, calId)
        .withValue(Events.TITLE, "…")
        .build(),
    ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
        .withValueBackReference(Reminders.EVENT_ID, 0)
        .build()
)
resolver.applyBatch(CalendarContract.AUTHORITY, ops)
```

- 支持 `withValueBackReference`、`withYieldAllowed`。
- `bulkInsert` 只能插入，拿不到逐行结果。
- 原子性：AOSP 实现用 SQLite 事务，但公开契约不承诺跨 OEM 一致。

## 五、类 SQL 的范围查询

```kotlin
val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
    ContentUris.appendId(it, startMillis)
    ContentUris.appendId(it, endMillis)
}.build()

resolver.query(
    uri,
    projection,
    "${Instances.CALENDAR_ID} IN (?,?) AND ${Instances.STATUS} != ?",
    arrayOf(a, b, STATUS_CANCELED.toString()),
    "${Instances.BEGIN} ASC"
)
```

能做：

- 参数化 selection，支持 `=`、`!=`、`IN`、`LIKE`、`BETWEEN`；
- 多列 sortOrder；
- 按天范围（`CONTENT_BY_DAY_URI`，Julian day）；
- 关键字搜索（`CONTENT_SEARCH_URI`）。

不能做 / 有坑：

| 项 | 说明 |
|---|---|
| `LIMIT/OFFSET` | 无公开支持。AOSP 把 sortOrder 原样拼进 SQL，`"BEGIN ASC LIMIT 50"` 在原生 ROM 可跑，属未文档化行为，不依赖 |
| 聚合 / 分组 | 不支持 |
| 重复日程展开 | 只有 `Instances` 会展开；`events` 只有 master 行 |
| 展开成本 | provider 取范围内事件后逐条展开，范围越宽越慢；AOSP 对单次展开数量有实现上限，超宽范围可能静默截断 |
| 全天事件 | `BEGIN` 是 UTC 零点，负时区用本地日期会退一天；应按 `START_DAY`（Julian day）归日 |
| 实例身份 | 不要用 `_ID` 标识一次发生，用 `(EVENT_ID, BEGIN)` |
| `events` 直查 | 需自行过滤 `DELETED=0`，否则会看到墓碑行 |

## 六、权限与可见性

- `READ_CALENDAR` / `WRITE_CALENDAR`，危险权限，运行时申请。
- provider 不会自动过滤用户取消勾选的日历，`Calendars.VISIBLE=1` 要自己加。
- 写操作还受 `Calendars.CALENDAR_ACCESS_LEVEL` 限制。
- 直连 authority 的 `ContentResolver.query()` 不受 Android 11 包可见性限制（本项目 `<queries>` 只声明了日历 App，未声明 provider authority，仍可查询）；包可见性影响的是 `resolveContentProvider` 这类隐式查找。
- 失败形态：provider 不存在 → `IllegalArgumentException`；无权限 → `SecurityException`；账户被删 → 空游标。

## 七、对当前实现的影响

| 现状 | 评价 |
|---|---|
| `Instances/when/<begin>/<end>` 范围查询 | 正确，重复日程唯一可行路径 |
| 单独查 `Calendars` 取 `VISIBLE=1` | 正确，provider 不代劳 |
| 内存过滤 `STATUS_CANCELED`、`CALENDAR_ID` | 可用；下沉到 selection 可减少游标行数 |
| 读游标计数到 `MAX_EVENTS=200` 停止 | 合理，规避无 LIMIT 的限制；游标已按 `BEGIN ASC` 排序，截断方向正确 |
| 全天事件按本地时区换算日期 | 中国区无问题；跨时区应改用 `START_DAY` |
| `getColumnIndexOrThrow` 取标准列 | 标准列安全；取厂商扩展列时需改为可空判断 |
| `WRITE_CALENDAR` 已声明 | 当前无写操作，可评估是否收紧 |

可选后续（不在本 PR 范围）：

1. 把 `CALENDAR_ID IN (...)`、`STATUS != CANCELED` 下沉到 selection；
2. 全天事件改用 `START_DAY` 归日；
3. 补一条用例，覆盖「跨时区/负时区下全天事件归日」。

## 八、厂商定制扩展

官方预留的扩展口（跨 ROM 可用）：

| 机制 | 用途 |
|---|---|
| `ExtendedProperties` | 每事件/日历的任意 key-value（iCalendar `X-` 属性落点）；第三方通常只读 |
| `Events.CUSTOM_APP_URI` | 事件拥有者放自己的 URI，供回跳 |
| `Events.UID_2445` | iCalendar UID |
| `SyncColumns` + sync adapter | 厂商云同步写入同一个 provider 的官方方式 |

厂商现状（观察，无公开契约）：

| 系统 | 情况 |
|---|---|
| AOSP / Pixel | `com.android.providers.calendar` + `com.android.calendar`，最干净 |
| MIUI / HyperOS | 保留 AOSP provider；小米账号日程、农历/节假日、订阅日历多在私有表/私有 authority，不经 `CalendarContract` 暴露；后台读取受 Greezer 限制 |
| One UI | 保留 AOSP provider，另有 `com.samsung.android.calendar` 组件 |
| EMUI / HarmonyOS | 自有 calendar provider 与 AOSP authority 并存 |
| 其它国产 ROM | 普遍「AOSP + 自有 provider」，个别改字段语义、加权限弹窗、限制后台 |

结论：只使用 `CalendarContract`；不读写 `com.miui.calendar`、`com.huawei.calendar` 等私有 authority；对新增列与可选列做防御式读取；后台刷新保留 JobScheduler / 周期兜底。

## 九、未验证事项

1. AOSP `Instances` 单次展开上限的具体常量（随版本变化）。
2. MIUI/HyperOS 是否在 `Instances` 上新增列、是否限制第三方后台查询（设备未连接）。
3. Android for Work 的 `ENTERPRISE_*` URI 在国产 ROM 上的可用性。
4. `applyBatch` 在厂商 provider 上的原子性。

## 关联

- `app/src/main/java/com/example/micalendarwidget/CalendarRepository.kt`（`queryInstances` / `visibleCalendarIds` / `assemble`）
- `README.md` 数据窗口规则
- `docs/TEST-CASES.md` TC-R*（刷新与窗口用例）
- `docs/ANDROID-CHEATSHEET.md` §2.7（`content` 命令）
- `docs/issues/2026-11-05/ISSUE-00-index.md`（命名约定）
