export enum EventTemporalState {
  UPCOMING = 'UPCOMING',
  ONGOING = 'ONGOING',
  PAST = 'PAST',
}

export interface CalendarEvent {
  id: number;
  title: string;
  /** Local date in YYYY-MM-DD format */
  date: string;
  /** Local start time in HH:mm format (empty when allDay is true) */
  startTime: string;
  /** Local end time in HH:mm format (empty when allDay is true) */
  endTime: string;
  color: string;
  allDay: boolean;
  calendarVisible?: boolean;
  canceled?: boolean;
}

export interface DayGroup {
  date: string;
  events: CalendarEvent[];
}

export interface AgendaSnapshot {
  today: string;
  windowEnd: string;
  days: DayGroup[];
  signature: string[];
  needsWideScan: boolean;
  zoneId: string;
  temporalSignature: string[];
}

export interface RefreshResult {
  snapshot: AgendaSnapshot;
  changed: boolean;
}

export const SCAN_DAYS = 30;
export const FUTURE_DAYS = 2;
export const MAX_EVENTS = 200;
export const DEFAULT_EVENT_COLOR = '#2F6BFF';

const WEEKDAYS_ZH = ['星期日', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六'];

export function formatLocalDate(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function parseLocalDate(dateStr: string): Date {
  const [y, m, d] = dateStr.split('-').map(Number);
  return new Date(y, (m || 1) - 1, d || 1, 0, 0, 0, 0);
}

export function addDays(dateStr: string, days: number): string {
  const dt = parseLocalDate(dateStr);
  dt.setDate(dt.getDate() + days);
  return formatLocalDate(dt);
}

export function headerDateText(dateStr: string): string {
  const dt = parseLocalDate(dateStr);
  return `${dt.getMonth() + 1}月${dt.getDate()}日`;
}

export function headerWeekdayText(dateStr: string): string {
  const dt = parseLocalDate(dateStr);
  return WEEKDAYS_ZH[dt.getDay()];
}

export function futureDayTitle(dateStr: string): string {
  return `${headerDateText(dateStr)}${headerWeekdayText(dateStr)}`;
}

export function startText(event: CalendarEvent): string {
  return event.allDay ? '全天' : event.startTime || '00:00';
}

export function endText(event: CalendarEvent): string {
  if (event.allDay) return '';
  if (!event.endTime || event.endTime <= event.startTime) return '';
  return event.endTime;
}

export function timeToMinutes(hhmm: string): number {
  const [h, m] = hhmm.split(':').map(Number);
  return (h || 0) * 60 + (m || 0);
}

export function eventSignature(event: CalendarEvent): string {
  const title = event.title.trim() || '无标题日程';
  return `${event.id}|${title}|${event.date}|${event.startTime}|${event.endTime}|${event.color}|${event.allDay}`;
}

export function temporalState(
  event: CalendarEvent,
  eventDate: string,
  today: string,
  now: Date = new Date()
): EventTemporalState {
  if (event.allDay || eventDate !== today) {
    return EventTemporalState.UPCOMING;
  }
  const nowMinutes = now.getHours() * 60 + now.getMinutes();
  const startMin = timeToMinutes(event.startTime);
  const endMin = event.endTime && event.endTime > event.startTime
    ? timeToMinutes(event.endTime)
    : startMin;

  if (endMin > startMin && nowMinutes >= startMin && nowMinutes < endMin) {
    return EventTemporalState.ONGOING;
  }
  if (endMin <= nowMinutes) {
    return EventTemporalState.PAST;
  }
  return EventTemporalState.UPCOMING;
}

function normalizeEvent(event: CalendarEvent): CalendarEvent {
  return {
    ...event,
    title: event.title.trim() || '无标题日程',
    color: event.color || DEFAULT_EVENT_COLOR,
    startTime: event.allDay ? '' : event.startTime || '09:00',
    endTime: event.allDay ? '' : event.endTime || '',
  };
}

function sortEventsForDay(events: CalendarEvent[]): CalendarEvent[] {
  return [...events].sort((a, b) => {
    if (a.allDay !== b.allDay) return a.allDay ? -1 : 1;
    if (a.startTime !== b.startTime) return a.startTime.localeCompare(b.startTime);
    return a.id - b.id;
  });
}

function temporalSignatureOf(days: DayGroup[], today: string, now: Date): string[] {
  const todayGroup = days[0];
  if (!todayGroup || todayGroup.date !== today) return [];
  return todayGroup.events
    .filter((ev) => !ev.allDay)
    .map((ev) => {
      const state = temporalState(ev, today, today, now);
      return `${ev.id}|${ev.startTime}|${ev.endTime}|${state}`;
    });
}

function emptySnapshot(today: string, zoneId: string): AgendaSnapshot {
  return {
    today,
    windowEnd: today,
    days: [{ date: today, events: [] }],
    signature: [],
    needsWideScan: false,
    zoneId,
    temporalSignature: [],
  };
}

function arraysEqual(a: string[], b: string[]): boolean {
  if (a.length !== b.length) return false;
  for (let i = 0; i < a.length; i++) {
    if (a[i] !== b[i]) return false;
  }
  return true;
}

export function buildSnapshot(
  events: CalendarEvent[],
  today: string = formatLocalDate(new Date()),
  now: Date = new Date(),
  hasPermission = true,
  zoneId: string = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Shanghai'
): AgendaSnapshot {
  if (!hasPermission) {
    return emptySnapshot(today, zoneId);
  }

  const maxDate = addDays(today, SCAN_DAYS);
  const hasVisibleCalendar = events.some((ev) => ev.calendarVisible !== false);

  const filtered = events
    .filter((ev) => {
      if (ev.canceled) return false;
      if (hasVisibleCalendar && ev.calendarVisible === false) return false;
      return ev.date >= today && ev.date <= maxDate;
    })
    .slice(0, MAX_EVENTS)
    .map(normalizeEvent);

  const byDate = new Map<string, CalendarEvent[]>();
  for (const ev of filtered) {
    const list = byDate.get(ev.date) ?? [];
    list.push(ev);
    byDate.set(ev.date, list);
  }

  const sortedDates = Array.from(byDate.keys()).sort();
  const days: DayGroup[] = [
    { date: today, events: sortEventsForDay(byDate.get(today) ?? []) },
  ];

  let futureDays = 0;
  for (const date of sortedDates) {
    if (date <= today) continue;
    const dayEvents = sortEventsForDay(byDate.get(date) ?? []);
    if (dayEvents.length === 0) continue;
    days.push({ date, events: dayEvents });
    futureDays++;
    if (futureDays >= FUTURE_DAYS) break;
  }

  const windowEnd = days[days.length - 1].date;
  const signature = filtered
    .filter((ev) => ev.date <= windowEnd)
    .map(eventSignature)
    .sort();

  return {
    today,
    windowEnd,
    days,
    signature,
    needsWideScan: futureDays < FUTURE_DAYS,
    zoneId,
    temporalSignature: temporalSignatureOf(days, today, now),
  };
}

export function refreshSnapshot(
  events: CalendarEvent[],
  previous: AgendaSnapshot | null,
  today: string = formatLocalDate(new Date()),
  now: Date = new Date(),
  hasPermission = true,
  force = false,
  zoneId: string = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Shanghai'
): RefreshResult {
  const next = buildSnapshot(events, today, now, hasPermission, zoneId);
  if (
    force ||
    !previous ||
    previous.today !== next.today ||
    previous.zoneId !== next.zoneId ||
    previous.windowEnd !== next.windowEnd ||
    previous.needsWideScan !== next.needsWideScan ||
    !arraysEqual(previous.signature, next.signature) ||
    !arraysEqual(previous.temporalSignature, next.temporalSignature)
  ) {
    return { snapshot: next, changed: true };
  }
  return { snapshot: previous, changed: false };
}
