# ISSUE-01 高：`getViewTypeCount()` 返回 1，日期标题/空状态行被框架丢弃

> Issue ID: `ISSUE-01`

## 状态

待修复（本 issue 创建时未修复）。

## 位置

- `app/src/main/java/com/example/micalendarwidget/CalendarWidgetService.kt:88`

```kotlin
override fun getViewTypeCount(): Int = 1
```

## 现象

小部件里只有 **一种** 行能正常渲染，另外两类行是空白/占位：

- 今天没有日程时：只能看到「今天没有日程」，下面的日期标题和未来天事件全部空白。
- 今天有日程时：事件行正常，但未来天的「分割线 + 日期标题」缺失，未来天的事件看起来接在今天下面。

系统日志（`logcat` 不过滤 tag 时）会出现：

```
E/RemoteViewsAdapter: Error: widget's RemoteViewsFactory returns more view types than indicated by getViewTypeCount()
```

## 触发条件

必现。`getViewAt()` 返回了三种不同布局：

| 行 | 布局 |
|---|---|
| `Row.Header` | `R.layout.widget_day_header` |
| `Row.Event` | `R.layout.widget_event_row` |
| `Row.EmptyToday`（含越界兜底） | `R.layout.widget_empty_state` |

只要窗口内同时存在两类行（按设计几乎总是如此：今天 + 至少 1 个未来天，或今天为空 + 未来天有日程），就会出现缺失。

## 根因

AOSP `RemoteViewsAdapter` 用 layout id 的「首次出现顺序」做类型映射：

1. `updateTemporaryMetaData()` 里 `tmpMetaData.viewTypeCount = factory.getViewTypeCount() + 1`（+1 是 loading view），所以工厂返回 1 时适配器的 `viewTypeCount` 为 **2**。
2. `RemoteViewsMetaData.getMappedViewType(layoutId)` 把每个新出现的 layout id 依次映射成 1、2、3……
3. `isViewTypeInRange(layoutId)` 的判定是 `mappedType < viewTypeCount`。
4. `updateRemoteViews()` 在类型越界时 **不缓存** 该 RemoteViews，只打一条 `Log.e`，`getView()` 于是回退到 loading 视图。

因此映射为 1 的布局正常，映射为 2、3 的两种布局全部被丢弃。哪一类先被映射，取决于首次加载的位置（通常是 position 0，即事件行或空状态行）。

参考：`frameworks/base/core/java/android/widget/RemoteViewsAdapter.java`
`updateTemporaryMetaData()` / `RemoteViewsMetaData` / `updateRemoteViews()`。

## 期望

三种行都能渲染，符合文档：

- `docs/TEST-CASES.md` TC-D1：今天无日程时显示空状态 + 下一组日期标题。
- TC-D3：每个未来天前有分割线 + `11月6日 星期五`。
- TC-D4：只出现有日程的两组，中间空天不出现标题或占位。

## 修复建议

工厂实际返回 3 种布局，声明 3 种即可（框架会按 layout id 自动分配类型，不需要实现 `getItemViewType`）：

```kotlin
/** 与 getViewAt() 返回的布局种类数保持一致：header / event / empty */
override fun getViewTypeCount(): Int = 3
```

如果后续布局种类变化，记得同步这里；可以在 `getViewAt` 旁边加注释互相引用。

## 验证

1. 构建安装（按 AGENTS.md：`adb install -r`，禁止卸载）。
2. 清空今天的日程、未来第 1 天放 1 条日程 → 应看到「今天没有日程」+ 分割线 + 日期标题 + 事件行（TC-D1）。
3. 今天放 2 条、未来第 1/3 天各放 1 条 → 应看到今天无标题、未来两天各有标题且跳过空天（TC-D3、TC-D4）。
4. `adb logcat | grep RemoteViewsAdapter`，不应再出现 `returns more view types`。
5. 滚动到超出卡片的行数，确认没有行消失（TC-D8）。

## 关联

- `CalendarWidgetService.kt:55-99`（`getViewAt` / `getItemId`）
- 渲染用例：TC-D1、TC-D2、TC-D3、TC-D4、TC-D5、TC-D8
