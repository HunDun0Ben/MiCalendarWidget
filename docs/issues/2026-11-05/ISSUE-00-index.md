# Code Review Issues — 2026-11-05

审查范围：仓库全部提交（`86cc040` 初始化、`1c22b1a` 清理 `.gitignore`、`3797e95` 新增 `AGENTS.md`）。
后两个提交只涉及配置/文档，下列问题全部来自初始化提交中的 `app/src/main`。

## 命名约定

本目录所有文档统一使用 `ISSUE-NN-<slug>.md` 前缀，用于和 PR 描述、PR 评论等文档区分；引用时直接写 Issue ID（如 `ISSUE-03`）。

| 编号 | 标题 | 级别 | 类型 |
|---|---|---|---|
| [ISSUE-01](ISSUE-01-viewtype-count.md) | `getViewTypeCount()` 返回 1，日期标题/空状态行被框架丢弃 | 高 | 渲染错误（必现） |
| [ISSUE-02](ISSUE-02-timezone-no-rebind.md) | 时区变更后列表不重绑，事件时间仍是旧时区 | 中 | 刷新逻辑（特定条件） |
| [ISSUE-03](ISSUE-03-no-ondisabled-job-leak.md) | 缺少 `onDisabled`，删除最后一个部件后 Job 持续唤醒进程 | 中低 | 资源/耗电 |
| [ISSUE-04](ISSUE-04-tail-scan-duplicate-event.md) | 尾部补扫把跨窗口的长时事件重复算到两天 | 低 | 边界重复 |
| [ISSUE-05](ISSUE-05-pending-result-held.md) | 广播 `PendingResult` 要等整个队列排空才 finish | 低 | 超时风险 |

## 未收录（已在对话中说明为「行为确认 / 非 bug」）

- 隐藏全部日历时不做过滤（README 已明确写成设计）。
- `getViewAt` 越界时兜底显示「今天没有日程」。
- 未使用资源 `res/drawable/event_time_background.xml`、未使用依赖 `androidx.appcompat`。
- `AgendaCache` 双字段写入非原子（影响为偶发一次过期命中）。

以上如需单独立项，可以复制本目录的文件格式追加。
