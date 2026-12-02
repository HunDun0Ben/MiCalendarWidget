import React, { useEffect, useState } from 'react';
import {
  CalendarEvent,
  endText,
  futureDayTitle,
  startText,
} from '../utils/calendarRepository';
import { EVENT_COLORS } from '../utils/seedEvents';

interface CalendarDialogProps {
  open: boolean;
  initialDate: string;
  focusInsert?: boolean;
  highlightedEventId?: number | null;
  events: CalendarEvent[];
  onClose: () => void;
  onAddEvent: (event: Omit<CalendarEvent, 'id'>) => void;
  onDeleteEvent: (id: number) => void;
}

export const CalendarDialog: React.FC<CalendarDialogProps> = ({
  open,
  initialDate,
  focusInsert = false,
  highlightedEventId = null,
  events,
  onClose,
  onAddEvent,
  onDeleteEvent,
}) => {
  const [selectedDate, setSelectedDate] = useState(initialDate);
  const [title, setTitle] = useState('');
  const [allDay, setAllDay] = useState(false);
  const [startTime, setStartTime] = useState('10:00');
  const [endTime, setEndTime] = useState('11:00');
  const [color, setColor] = useState(EVENT_COLORS[0].hex);
  const [error, setError] = useState('');
  const titleInputRef = React.useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    if (open) {
      setSelectedDate(initialDate);
      setError('');
      if (focusInsert) {
        window.setTimeout(() => titleInputRef.current?.focus(), 0);
      }
    }
  }, [open, initialDate, focusInsert]);

  useEffect(() => {
    if (!open) return;
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', handleKey);
    return () => window.removeEventListener('keydown', handleKey);
  }, [open, onClose]);

  if (!open) return null;

  const dayEvents = events
    .filter((ev) => !ev.canceled && ev.date === selectedDate)
    .sort((a, b) => {
      if (a.allDay !== b.allDay) return a.allDay ? -1 : 1;
      return a.startTime.localeCompare(b.startTime);
    });

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = title.trim();
    if (!trimmed) {
      setError('请输入日程标题');
      return;
    }
    if (!allDay && endTime && endTime < startTime) {
      setError('结束时间不能早于开始时间');
      return;
    }

    onAddEvent({
      title: trimmed,
      date: selectedDate,
      startTime: allDay ? '' : startTime,
      endTime: allDay ? '' : endTime,
      color,
      allDay,
    });
    setTitle('');
    setAllDay(false);
    setError('');
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/45 p-4 backdrop-blur-xs"
      role="presentation"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="calendar-dialog-title"
        className="flex max-h-[88vh] w-full max-w-[460px] flex-col overflow-hidden rounded-[22px] border shadow-2xl"
        style={{
          backgroundColor: 'var(--app-card-bg)',
          borderColor: 'var(--app-card-border)',
          color: 'var(--widget-text)',
        }}
      >
        <div
          className="flex items-center justify-between border-b px-5 py-4"
          style={{ borderColor: 'var(--widget-divider)' }}
        >
          <div>
            <h2 id="calendar-dialog-title" className="text-[18px] font-bold">
              日历 · {futureDayTitle(selectedDate)}
            </h2>
            <p className="mt-0.5 text-[12px]" style={{ color: 'var(--widget-muted)' }}>
              新增或删除日程后，小部件将按数据窗口自动同步
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="关闭日历"
            className="flex h-8 w-8 items-center justify-center rounded-full text-[18px] transition-colors hover:bg-[var(--widget-ripple)]"
            style={{ color: 'var(--widget-muted)' }}
          >
            ×
          </button>
        </div>

        <div className="widget-scroll flex-1 overflow-y-auto px-5 py-4">
          {/* Date picker */}
          <div className="mb-4">
            <label
              htmlFor="calendar-date-input"
              className="mb-1.5 block text-[13px] font-medium"
              style={{ color: 'var(--widget-muted)' }}
            >
              选择日期
            </label>
            <input
              id="calendar-date-input"
              type="date"
              value={selectedDate}
              onChange={(e) => {
                if (e.target.value) setSelectedDate(e.target.value);
              }}
              className="w-full rounded-[12px] border px-3 py-2 text-[14px] focus:outline-2 focus:outline-[var(--widget-accent)]"
              style={{
                backgroundColor: 'var(--app-bg)',
                borderColor: 'var(--app-card-border)',
                color: 'var(--widget-text)',
              }}
            />
          </div>

          {/* Events on selected day */}
          <div className="mb-5">
            <h3
              className="mb-2 text-[13px] font-semibold"
              style={{ color: 'var(--widget-muted)' }}
            >
              当日日程（{dayEvents.length}）
            </h3>
            {dayEvents.length === 0 ? (
              <p
                className="rounded-[12px] border px-3.5 py-3 text-[13px]"
                style={{
                  borderColor: 'var(--app-card-border)',
                  color: 'var(--widget-muted)',
                }}
              >
                该日期暂无日程
              </p>
            ) : (
              <ul className="flex flex-col gap-2">
                {dayEvents.map((ev) => {
                  const end = endText(ev);
                  const isHighlighted = ev.id === highlightedEventId;
                  return (
                    <li
                      key={ev.id}
                      className="flex items-center justify-between gap-3 rounded-[12px] border px-3 py-2.5"
                      style={{
                        backgroundColor: 'var(--app-bg)',
                        borderColor: isHighlighted ? 'var(--widget-accent)' : 'var(--app-card-border)',
                      }}
                    >
                      <div className="flex min-w-0 flex-1 items-center gap-2.5">
                        <span
                          aria-hidden="true"
                          className="h-7 w-[3px] shrink-0 rounded-full"
                          style={{ backgroundColor: ev.color }}
                        />
                        <div className="min-w-0 flex-1">
                          <p className="truncate text-[14px] font-medium">{ev.title}</p>
                          <p
                            className="text-[12px] tabular-nums"
                            style={{ color: 'var(--widget-muted)' }}
                          >
                            {startText(ev)}
                            {end ? ` – ${end}` : ''}
                          </p>
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() => onDeleteEvent(ev.id)}
                        aria-label={`删除「${ev.title}」`}
                        className="shrink-0 rounded-[8px] px-2.5 py-1 text-[12px] font-medium text-[#EF4444] transition-colors hover:bg-[#EF4444]/10"
                      >
                        删除
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </div>

          {/* Add new event form */}
          <form
            onSubmit={handleSubmit}
            className="rounded-[16px] border p-4"
            style={{
              backgroundColor: 'var(--app-bg)',
              borderColor: 'var(--app-card-border)',
            }}
          >
            <h3 className="mb-3 text-[14px] font-bold">新建日程</h3>

            <div className="mb-3">
              <label
                htmlFor="event-title-input"
                className="mb-1 block text-[12px] font-medium"
                style={{ color: 'var(--widget-muted)' }}
              >
                标题
              </label>
              <input
                ref={titleInputRef}
                id="event-title-input"
                type="text"
                value={title}
                onChange={(e) => {
                  setTitle(e.target.value);
                  if (error) setError('');
                }}
                placeholder="例如：项目同步会"
                className="w-full rounded-[10px] border px-3 py-2 text-[14px] focus:outline-2 focus:outline-[var(--widget-accent)]"
                style={{
                  backgroundColor: 'var(--app-card-bg)',
                  borderColor: 'var(--app-card-border)',
                  color: 'var(--widget-text)',
                }}
              />
            </div>

            <label className="mb-3 flex cursor-pointer items-center gap-2 text-[13px]">
              <input
                type="checkbox"
                checked={allDay}
                onChange={(e) => setAllDay(e.target.checked)}
                className="h-4 w-4 accent-[var(--widget-accent)]"
              />
              <span>全天日程</span>
            </label>

            {!allDay ? (
              <div className="mb-3 grid grid-cols-2 gap-3">
                <div>
                  <label
                    htmlFor="event-start-input"
                    className="mb-1 block text-[12px] font-medium"
                    style={{ color: 'var(--widget-muted)' }}
                  >
                    开始时间
                  </label>
                  <input
                    id="event-start-input"
                    type="time"
                    value={startTime}
                    onChange={(e) => setStartTime(e.target.value)}
                    className="w-full rounded-[10px] border px-3 py-2 text-[14px]"
                    style={{
                      backgroundColor: 'var(--app-card-bg)',
                      borderColor: 'var(--app-card-border)',
                      color: 'var(--widget-text)',
                    }}
                  />
                </div>
                <div>
                  <label
                    htmlFor="event-end-input"
                    className="mb-1 block text-[12px] font-medium"
                    style={{ color: 'var(--widget-muted)' }}
                  >
                    结束时间
                  </label>
                  <input
                    id="event-end-input"
                    type="time"
                    value={endTime}
                    onChange={(e) => setEndTime(e.target.value)}
                    className="w-full rounded-[10px] border px-3 py-2 text-[14px]"
                    style={{
                      backgroundColor: 'var(--app-card-bg)',
                      borderColor: 'var(--app-card-border)',
                      color: 'var(--widget-text)',
                    }}
                  />
                </div>
              </div>
            ) : null}

            <div className="mb-4">
              <span
                className="mb-1.5 block text-[12px] font-medium"
                style={{ color: 'var(--widget-muted)' }}
              >
                色条颜色
              </span>
              <div className="flex items-center gap-2">
                {EVENT_COLORS.map((swatch) => {
                  const selected = color === swatch.hex;
                  return (
                    <button
                      key={swatch.hex}
                      type="button"
                      onClick={() => setColor(swatch.hex)}
                      aria-label={`选择颜色 ${swatch.name}`}
                      aria-pressed={selected}
                      className="h-6 w-6 rounded-full transition-transform"
                      style={{
                        backgroundColor: swatch.hex,
                        boxShadow: selected
                          ? `0 0 0 2px var(--app-card-bg), 0 0 0 4px ${swatch.hex}`
                          : 'none',
                        transform: selected ? 'scale(1.08)' : 'scale(1)',
                      }}
                    />
                  );
                })}
              </div>
            </div>

            {error ? (
              <p role="alert" className="mb-3 text-[13px] font-medium text-[#EF4444]">
                {error}
              </p>
            ) : null}

            <button
              type="submit"
              className="w-full rounded-[12px] px-4 py-2.5 text-[14px] font-bold text-white transition-opacity hover:opacity-90"
              style={{ backgroundColor: 'var(--widget-accent)' }}
            >
              添加到日历
            </button>
          </form>
        </div>
      </div>
    </div>
  );
};
