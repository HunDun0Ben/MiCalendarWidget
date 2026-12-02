import React from 'react';

interface CompanionPanelProps {
  hasPermission: boolean;
  isDark: boolean;
  onToggleTheme: () => void;
  onOpenCalendar: () => void;
  onRefresh: () => void;
  onTogglePermission: () => void;
}

export const CompanionPanel: React.FC<CompanionPanelProps> = ({
  hasPermission,
  isDark,
  onToggleTheme,
  onOpenCalendar,
  onRefresh,
  onTogglePermission,
}) => {
  return (
    <div className="flex w-full flex-col">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h1
            className="text-[26px] font-bold leading-tight tracking-[-0.015em]"
            style={{ color: 'var(--widget-text)' }}
          >
            日程小部件
          </h1>
          <p
            className="mt-2 text-[14px] leading-relaxed"
            style={{ color: 'var(--widget-muted)' }}
          >
            {hasPermission
              ? '日历权限已开启，可在左侧直接交互预览「日程小部件」。'
              : '需要读取日历权限，才能在桌面显示手机上的日程。'}
          </p>
        </div>

        <button
          type="button"
          onClick={onToggleTheme}
          aria-label={isDark ? '切换到浅色模式' : '切换到深色模式'}
          className="shrink-0 rounded-[12px] border px-3 py-2 text-[13px] font-medium transition-opacity hover:opacity-85 focus-visible:outline-2 focus-visible:outline-[var(--widget-accent)]"
          style={{
            backgroundColor: 'var(--app-card-bg)',
            borderColor: 'var(--app-card-border)',
            color: 'var(--widget-text)',
          }}
        >
          {isDark ? '浅色外观' : '深色外观'}
        </button>
      </div>

      {/* Companion control card matching MainActivity.kt */}
      <section
        aria-label="权限与控制"
        className="mt-5 flex flex-col rounded-[20px] border p-[18px]"
        style={{
          backgroundColor: 'var(--app-card-bg)',
          borderColor: 'var(--app-card-border)',
        }}
      >
        <p
          className="text-[13px] font-bold"
          style={{ color: hasPermission ? 'var(--widget-accent)' : 'var(--widget-muted)' }}
        >
          {hasPermission ? '权限状态 · 已开启' : '权限状态 · 未开启'}
        </p>

        <p
          className="mt-[6px] mb-4 text-[13px] leading-relaxed"
          style={{ color: 'var(--widget-muted)' }}
        >
          {hasPermission
            ? '点击小部件日期可跳转对应日历，点击日程可打开详情，点击右上角 ＋ 可新建日程。'
            : '仅申请只读日历权限，不会修改或上传你的日程数据。'}
        </p>

        {hasPermission ? (
          <div className="flex flex-col gap-[10px]">
            <button
              type="button"
              onClick={onOpenCalendar}
              className="w-full rounded-[14px] px-4 py-[13px] text-[15px] font-bold text-white transition-opacity hover:opacity-90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--widget-accent)]"
              style={{ backgroundColor: 'var(--widget-accent)' }}
            >
              打开日历
            </button>

            <button
              type="button"
              onClick={onRefresh}
              className="w-full rounded-[14px] px-4 py-[13px] text-[15px] font-bold transition-opacity hover:opacity-90 focus-visible:outline-2 focus-visible:outline-[var(--widget-accent)]"
              style={{
                backgroundColor: 'var(--app-secondary-btn-bg)',
                color: 'var(--app-secondary-btn-text)',
              }}
            >
              刷新小部件
            </button>

            <button
              type="button"
              onClick={onTogglePermission}
              className="mt-1 self-start text-[12px] underline-offset-4 hover:underline focus-visible:outline-2 focus-visible:outline-[var(--widget-accent)]"
              style={{ color: 'var(--widget-muted)' }}
            >
              预览未授权状态
            </button>
          </div>
        ) : (
          <button
            type="button"
            onClick={onTogglePermission}
            className="w-full rounded-[14px] px-4 py-[13px] text-[15px] font-bold text-white transition-opacity hover:opacity-90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--widget-accent)]"
            style={{ backgroundColor: 'var(--widget-accent)' }}
          >
            授予日历权限
          </button>
        )}
      </section>
    </div>
  );
};
