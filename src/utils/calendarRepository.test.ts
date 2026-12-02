import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildSnapshot,
  CalendarEvent,
  EventTemporalState,
  futureDayTitle,
  headerDateText,
  headerWeekdayText,
  refreshSnapshot,
  startText,
  endText,
  temporalState,
} from './calendarRepository';

test('Chinese date formatting matches Android CalendarRepository', () => {
  assert.equal(headerDateText('2026-11-04'), '11月4日');
  assert.equal(headerWeekdayText('2026-11-04'), '星期三');
  assert.equal(futureDayTitle('2026-11-05'), '11月5日星期四');
  assert.equal(futureDayTitle('2026-11-08'), '11月8日星期日');
});

test('window includes today even when empty plus nearest 2 future days with events within 30 days', () => {
  const today = '2026-11-04';
  const now = new Date(2026, 10, 4, 10, 0, 0);
  const events: CalendarEvent[] = [
    { id: 1, title: 'Past day event', date: '2026-11-03', startTime: '09:00', endTime: '10:00', color: '#2F6BFF', allDay: false },
    { id: 2, title: '产品评审会', date: '2026-11-05', startTime: '09:30', endTime: '10:30', color: '#2CA8FF', allDay: false },
    { id: 3, title: '周末户外徒步', date: '2026-11-08', startTime: '14:00', endTime: '15:30', color: '#2CA8FF', allDay: false },
    { id: 4, title: 'Third future day (excluded)', date: '2026-11-10', startTime: '10:00', endTime: '11:00', color: '#10B981', allDay: false },
    { id: 5, title: 'Beyond 30 days (excluded)', date: '2026-12-20', startTime: '10:00', endTime: '11:00', color: '#10B981', allDay: false },
  ];

  const snapshot = buildSnapshot(events, today, now, true, 'Asia/Shanghai');
  assert.equal(snapshot.days.length, 3);
  assert.equal(snapshot.days[0].date, '2026-11-04');
  assert.equal(snapshot.days[0].events.length, 0);
  assert.equal(snapshot.days[1].date, '2026-11-05');
  assert.equal(snapshot.days[2].date, '2026-11-08');
  assert.equal(snapshot.windowEnd, '2026-11-08');
  assert.equal(snapshot.needsWideScan, false);
});

test('sorts all-day events before timed events and sorts timed events by start time', () => {
  const today = '2026-11-04';
  const now = new Date(2026, 10, 4, 8, 0, 0);
  const events: CalendarEvent[] = [
    { id: 1, title: '晚间复盘', date: today, startTime: '20:00', endTime: '21:00', color: '#2F6BFF', allDay: false },
    { id: 2, title: '全天休假', date: today, startTime: '', endTime: '', color: '#10B981', allDay: true },
    { id: 3, title: '晨会', date: today, startTime: '09:00', endTime: '09:30', color: '#2CA8FF', allDay: false },
  ];

  const snapshot = buildSnapshot(events, today, now, true, 'Asia/Shanghai');
  assert.deepEqual(
    snapshot.days[0].events.map((e) => e.title),
    ['全天休假', '晨会', '晚间复盘']
  );
  assert.equal(startText(snapshot.days[0].events[0]), '全天');
  assert.equal(endText(snapshot.days[0].events[0]), '');
});

test('computes temporal states for today timed events and detects incremental changes', () => {
  const today = '2026-11-04';
  const ev: CalendarEvent = {
    id: 10,
    title: '评审会',
    date: today,
    startTime: '10:00',
    endTime: '11:00',
    color: '#2F6BFF',
    allDay: false,
  };

  assert.equal(temporalState(ev, today, today, new Date(2026, 10, 4, 9, 30)), EventTemporalState.UPCOMING);
  assert.equal(temporalState(ev, today, today, new Date(2026, 10, 4, 10, 15)), EventTemporalState.ONGOING);
  assert.equal(temporalState(ev, today, today, new Date(2026, 10, 4, 11, 0)), EventTemporalState.PAST);

  const initial = buildSnapshot([ev], today, new Date(2026, 10, 4, 9, 30), true, 'Asia/Shanghai');
  // Unchanged at 09:45
  const same = refreshSnapshot([ev], initial, today, new Date(2026, 10, 4, 9, 45), true, false, 'Asia/Shanghai');
  assert.equal(same.changed, false);
  // Transitions to ONGOING at 10:05
  const transitioned = refreshSnapshot([ev], initial, today, new Date(2026, 10, 4, 10, 5), true, false, 'Asia/Shanghai');
  assert.equal(transitioned.changed, true);
});

test('filters out canceled events and respects permission flag', () => {
  const today = '2026-11-04';
  const now = new Date(2026, 10, 4, 9, 0);
  const events: CalendarEvent[] = [
    { id: 1, title: '已取消会议', date: today, startTime: '10:00', endTime: '11:00', color: '#2F6BFF', allDay: false, canceled: true },
    { id: 2, title: '有效会议', date: today, startTime: '12:00', endTime: '13:00', color: '#2F6BFF', allDay: false },
  ];

  const granted = buildSnapshot(events, today, now, true, 'Asia/Shanghai');
  assert.deepEqual(granted.days[0].events.map((e) => e.title), ['有效会议']);

  const denied = buildSnapshot(events, today, now, false, 'Asia/Shanghai');
  assert.equal(denied.days.length, 1);
  assert.equal(denied.days[0].events.length, 0);
});
