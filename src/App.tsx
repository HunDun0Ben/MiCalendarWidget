import React, { useEffect, useMemo, useRef, useState } from 'react';
import { CalendarDialog } from './components/CalendarDialog';
import { CalendarWidgetCard } from './components/CalendarWidgetCard';
import { CompanionPanel } from './components/CompanionPanel';
import {
  AgendaSnapshot,
  CalendarEvent,
  formatLocalDate,
  refreshSnapshot,
} from './utils/calendarRepository';
import { createSeedEvents } from './utils/seedEvents';

const STORAGE_EVENTS_KEY = 'micalendarwidget:events:v1';
const STORAGE_THEME_KEY = 'micalendarwidget:theme:v1';

function loadStoredEvents(): CalendarEvent[] {
  try {
    const raw = window.localStorage.getItem(STORAGE_EVENTS_KEY);
    if (!raw) return createSeedEvents();
    const parsed = JSON.parse(raw);
    if (Array.isArray(parsed)) return parsed;
  } catch {
    // Fallback to deterministic seed events
  }
  return createSeedEvents();
}

export const App: React.FC = () => {
  const [events, setEvents] = useState<CalendarEvent[]>(loadStoredEvents);
  const [hasPermission, setHasPermission] = useState(true);
  const [isDark, setIsDark] = useState<boolean>(() => {
    try {
      return window.localStorage.getItem(STORAGE_THEME_KEY) === 'dark';
    } catch {
      return false;
    }
  });
  const [now, setNow] = useState<Date>(() => new Date());
  const [toast, setToast] = useState<string | null>(null);
  const [calendarOpen, setCalendarOpen] = useState(false);
  const [calendarDate, setCalendarDate] = useState<string>(() => formatLocalDate(new Date()));
  const [calendarFocusInsert, setCalendarFocusInsert] = useState(false);
  const [highlightedEventId, setHighlightedEventId] = useState<number | null>(null);

  const previousSnapshotRef = useRef<AgendaSnapshot | null>(null);
  const toastTimerRef = useRef<number | null>(null);

  useEffect(() => {
    document.documentElement.classList.toggle('dark', isDark);
    try {
      window.localStorage.setItem(STORAGE_THEME_KEY, isDark ? 'dark' : 'light');
    } catch {
      // Ignore storage errors
    }
  }, [isDark]);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_EVENTS_KEY, JSON.stringify(events));
    } catch {
      // Ignore storage errors
    }
  }, [events]);

  // Keep today's temporal states (ONGOING / PAST / UPCOMING) up to date every 30s
  useEffect(() => {
    const timer = window.setInterval(() => setNow(new Date()), 30_000);
    return () => window.clearInterval(timer);
  }, []);

  const today = formatLocalDate(now);

  const snapshot = useMemo(() => {
    const result = refreshSnapshot(
      events,
      previousSnapshotRef.current,
      today,
      now,
      hasPermission,
      false
    );
    previousSnapshotRef.current = result.snapshot;
    return result.snapshot;
  }, [events, today, now, hasPermission]);

  const showToast = (message: string) => {
    setToast(message);
    if (toastTimerRef.current) window.clearTimeout(toastTimerRef.current);
    toastTimerRef.current = window.setTimeout(() => setToast(null), 2000);
  };

  const handleManualRefresh = () => {
    const current = new Date();
    setNow(current);
    const result = refreshSnapshot(
      events,
      previousSnapshotRef.current,
      formatLocalDate(current),
      current,
      hasPermission,
      true
    );
    previousSnapshotRef.current = result.snapshot;
    showToast('已请求刷新');
  };

  const handleOpenCalendar = (date?: string) => {
    setCalendarDate(date || today);
    setCalendarFocusInsert(false);
    setHighlightedEventId(null);
    setCalendarOpen(true);
  };

  const handleInsertEvent = (date?: string) => {
    setCalendarDate(date || today);
    setCalendarFocusInsert(true);
    setHighlightedEventId(null);
    setCalendarOpen(true);
  };

  const handleOpenEvent = (date: string, event: CalendarEvent) => {
    setCalendarDate(date);
    setCalendarFocusInsert(false);
    setHighlightedEventId(event.id);
    setCalendarOpen(true);
  };

  const handleAddEvent = (draft: Omit<CalendarEvent, 'id'>) => {
    const nextId = events.reduce((max, ev) => Math.max(max, ev.id), 100) + 1;
    setEvents((prev) => [...prev, { ...draft, id: nextId }]);
    showToast('已添加日程并同步小部件');
  };

  const handleDeleteEvent = (id: number) => {
    setEvents((prev) => prev.filter((ev) => ev.id !== id));
    showToast('已删除日程');
  };

  return (
    <div
      className="min-h-screen w-full transition-colors"
      style={{ backgroundColor: 'var(--app-bg)' }}
    >
      <main className="mx-auto flex min-h-screen max-w-[960px] flex-col items-center justify-center gap-7 px-5 py-8 md:flex-row md:items-center md:gap-10 md:px-8">
        {/* HyperOS wallpaper showcase frame with live translucent widget */}
        <div
          className={`flex w-full max-w-[420px] shrink-0 flex-col items-center justify-center rounded-[32px] p-6 shadow-[0_24px_56px_rgba(15,23,42,0.16)] sm:p-8 ${
            isDark ? 'wallpaper-dark' : 'wallpaper-light'
          }`}
        >
          <CalendarWidgetCard
            snapshot={snapshot}
            now={now}
            hasPermission={hasPermission}
            onOpenCalendar={handleOpenCalendar}
            onInsertEvent={handleInsertEvent}
            onOpenEvent={handleOpenEvent}
            onRequestPermission={() => {
              setHasPermission(true);
              showToast('已开启日历权限');
            }}
          />
        </div>

        {/* Companion MainActivity control panel */}
        <div className="w-full max-w-[420px] flex-1">
          <CompanionPanel
            hasPermission={hasPermission}
            isDark={isDark}
            onToggleTheme={() => setIsDark((d) => !d)}
            onOpenCalendar={() => handleOpenCalendar(today)}
            onRefresh={handleManualRefresh}
            onTogglePermission={() => {
              setHasPermission((prev) => {
                const next = !prev;
                showToast(next ? '已开启日历权限' : '已切换为未授权状态');
                return next;
              });
            }}
          />
        </div>
      </main>

      <CalendarDialog
        open={calendarOpen}
        initialDate={calendarDate}
        focusInsert={calendarFocusInsert}
        highlightedEventId={highlightedEventId}
        events={events}
        onClose={() => setCalendarOpen(false)}
        onAddEvent={handleAddEvent}
        onDeleteEvent={handleDeleteEvent}
      />

      {toast ? (
        <div
          role="status"
          aria-live="polite"
          className="fixed bottom-6 left-1/2 z-50 -translate-x-1/2 rounded-full bg-[#1A1D24]/90 px-4 py-2 text-[13px] font-medium text-white shadow-lg"
        >
          {toast}
        </div>
      ) : null}
    </div>
  );
};

export default App;
