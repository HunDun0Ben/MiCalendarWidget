import React from 'react';
import {
  AgendaSnapshot,
  CalendarEvent,
  endText,
  EventTemporalState,
  futureDayTitle,
  headerDateText,
  headerWeekdayText,
  startText,
  temporalState,
} from '../utils/calendarRepository';

interface CalendarWidgetCardProps {
  snapshot: AgendaSnapshot;
  now: Date;
  hasPermission: boolean;
  onOpenCalendar: (date?: string) => void;
  onInsertEvent: (date?: string) => void;
  onOpenEvent: (date: string, event: CalendarEvent) => void;
  onRequestPermission: () => void;
}

export const CalendarWidgetCard: React.FC<CalendarWidgetCardProps> = ({
  snapshot,
  now,
  hasPermission,
  onOpenCalendar,
  onInsertEvent,
  onOpenEvent,
  onRequestPermission,
}) => {
  const todayGroup = snapshot.days[0];
  const futureGroups = snapshot.days.slice(1);

  const renderEventRow = (date: string, event: CalendarEvent) => {
    const state = temporalState(event, date, snapshot.today, now);
    const titleColor =
      state === EventTemporalState.PAST ? 'var(--widget-past-text)' : 'var(--widget-text)';
    const startColor =
      state === EventTemporalState.ONGOING
        ? 'var(--widget-accent)'
        : state === EventTemporalState.PAST
          ? 'var(--widget-past-text)'
          : 'var(--widget-time)';
    const endColor =
      state === EventTemporalState.PAST ? 'var(--widget-past-text)' : 'var(--widget-muted)';
    const end = endText(event);

    return (
      <button
        key={`${date}-${event.id}`}
        type="button"
        onClick={() => onOpenEvent(date, event)}
        aria-label={`查看日程 ${event.title}，${startText(event)}${end ? `至${end}` : ''}`}
        className="group flex w-full items-center rounded-[10px] px-2 py-2 text-left transition-colors hover:bg-[var(--widget-ripple)] active:bg-[var(--widget-ripple)] focus-visible:outline-2 focus-visible:outline-[var(--widget-accent)]"
      >
        <div className="flex w-[46px] shrink-0 flex-col items-start leading-tight">
          <span
            className="text-[14px] font-bold tabular-nums"
            style={{ color: startColor }}
          >
            {startText(event)}
          </span>
          {end ? (
            <span
              className="mt-[2px] text-[13px] tabular-nums"
              style={{ color: endColor }}
            >
              {end}
            </span>
          ) : null}
        </div>

        <span
          aria-hidden="true"
          className="ml-[10px] mr-[12px] h-[34px] w-[3px] shrink-0 rounded-full"
          style={{ backgroundColor: event.color }}
        />

        <span
          className="min-w-0 flex-1 truncate text-[15px] font-normal"
          style={{ color: titleColor }}
        >
          {event.title}
        </span>
      </button>
    );
  };

  return (
    <section
      aria-label="桌面日程小部件"
      data-testid="calendar-widget-card"
      className="flex w-full max-w-[360px] flex-col overflow-hidden rounded-[24px] border shadow-[0_18px_42px_rgba(12,26,56,0.22)] backdrop-blur-xl transition-colors"
      style={{
        backgroundColor: 'var(--widget-bg)',
        borderColor: 'var(--widget-border)',
      }}
    >
      {/* Header matching widget_calendar.xml */}
      <div
        className="flex items-center pl-3 pt-[10px] pr-[14px] pb-2"
        style={{ backgroundColor: 'var(--widget-header-bg)' }}
      >
        <div className="flex min-w-0 flex-1 items-center justify-start">
          <button
            type="button"
            onClick={() => onOpenCalendar(snapshot.today)}
            aria-label="打开今天日历"
            className="inline-flex items-baseline rounded-[10px] pl-2 pr-[10px] py-1 text-left transition-colors hover:bg-[var(--widget-ripple)] active:bg-[var(--widget-ripple)] focus-visible:outline-2 focus-visible:outline-[var(--widget-accent)]"
          >
            <span
              className="text-[21px] font-bold leading-none tracking-[-0.01em]"
              style={{ color: 'var(--widget-text)' }}
            >
              {headerDateText(snapshot.today)}
            </span>
            <span
              className="ml-2 text-[14px] font-normal leading-none"
              style={{ color: 'var(--widget-muted)' }}
            >
              {headerWeekdayText(snapshot.today)}
            </span>
          </button>
        </div>

        <button
          type="button"
          onClick={() => onInsertEvent(snapshot.today)}
          aria-label="新建日程"
          className="flex h-[34px] w-[34px] shrink-0 items-center justify-center rounded-full transition-colors hover:bg-[var(--widget-ripple)] active:bg-[var(--widget-ripple)] focus-visible:outline-2 focus-visible:outline-[var(--widget-accent)]"
          style={{ color: 'var(--widget-add-icon)' }}
        >
          <svg
            width="18"
            height="18"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.9"
            strokeLinecap="round"
            aria-hidden="true"
          >
            <path d="M12 5v14M5 12h14" />
          </svg>
        </button>
      </div>

      {/* Full-width divider */}
      <div className="h-[1px] w-full" style={{ backgroundColor: 'var(--widget-divider)' }} />

      {/* Content area matching widget_list / widget_message_box */}
      {!hasPermission ? (
        <div
          data-testid="widget-permission-empty"
          className="flex min-h-[248px] flex-col items-center justify-center px-5 pb-3 text-center"
        >
          <p className="text-[14px] leading-relaxed" style={{ color: 'var(--widget-muted)' }}>
            需要读取日历权限以展示日程
          </p>
          <button
            type="button"
            onClick={onRequestPermission}
            className="mt-[10px] rounded-full px-[14px] py-[6px] text-[13px] font-bold transition-opacity hover:opacity-85 focus-visible:outline-2 focus-visible:outline-[var(--widget-accent)]"
            style={{
              backgroundColor: 'var(--widget-add-bg)',
              color: 'var(--widget-accent)',
            }}
          >
            前往开启日历权限
          </button>
        </div>
      ) : (
        <div
          data-testid="widget-agenda-list"
          className="widget-scroll max-h-[304px] min-h-[248px] overflow-y-auto px-3 pt-1 pb-3"
        >
          {/* Today's events (no header, matching Android RemoteViewsFactory) */}
          {todayGroup && todayGroup.events.length > 0 ? (
            <div className="flex flex-col">
              {todayGroup.events.map((event) => renderEventRow(todayGroup.date, event))}
            </div>
          ) : (
            <p
              className="pl-2 pr-1 py-[14px] text-[14px]"
              style={{ color: 'var(--widget-muted)' }}
            >
              今天没有日程
            </p>
          )}

          {/* Future days (nearest 2 days with events within 30 days) */}
          {futureGroups.map((group) => (
            <div key={group.date} className="pt-[10px]">
              <div
                className="ml-2 mr-1 h-[1px]"
                style={{ backgroundColor: 'var(--widget-divider)' }}
              />
              <button
                type="button"
                onClick={() => onOpenCalendar(group.date)}
                className="mt-[9px] mb-[1px] inline-block rounded-[10px] pl-2 pr-[10px] py-[5px] text-left text-[16px] font-medium leading-snug transition-colors hover:bg-[var(--widget-ripple)] active:bg-[var(--widget-ripple)] focus-visible:outline-2 focus-visible:outline-[var(--widget-accent)]"
                style={{ color: 'var(--widget-text)' }}
              >
                {futureDayTitle(group.date)}
              </button>
              <div className="flex flex-col">
                {group.events.map((event) => renderEventRow(group.date, event))}
              </div>
            </div>
          ))}
        </div>
      )}
    </section>
  );
};
