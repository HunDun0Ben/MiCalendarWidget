import { addDays, CalendarEvent, formatLocalDate } from './calendarRepository';

export const EVENT_COLORS = [
  { name: '天蓝', hex: '#2CA8FF' },
  { name: '品牌蓝', hex: '#2F6BFF' },
  { name: '翡翠绿', hex: '#10B981' },
  { name: '琥珀橙', hex: '#F59E0B' },
  { name: '珊瑚红', hex: '#EF4444' },
  { name: '紫罗兰', hex: '#8B5CF6' },
];

export function createSeedEvents(now: Date = new Date()): CalendarEvent[] {
  const today = formatLocalDate(now);
  const currentHour = now.getHours();
  const ongoingStart = `${String(currentHour).padStart(2, '0')}:00`;
  const ongoingEnd = `${String(Math.min(currentHour + 1, 23)).padStart(2, '0')}:59`;

  const dayPlus1 = addDays(today, 1);
  const dayPlus4 = addDays(today, 4);
  const dayPlus7 = addDays(today, 7);

  const events: CalendarEvent[] = [
    {
      id: 101,
      title: '团队周会与迭代同步',
      date: today,
      startTime: ongoingStart,
      endTime: ongoingEnd,
      color: '#2F6BFF',
      allDay: false,
    },
    {
      id: 102,
      title: '产品评审会',
      date: dayPlus1,
      startTime: '09:30',
      endTime: '10:30',
      color: '#2CA8FF',
      allDay: false,
    },
    {
      id: 103,
      title: '设计走查与动效确认',
      date: dayPlus1,
      startTime: '15:00',
      endTime: '16:30',
      color: '#10B981',
      allDay: false,
    },
    {
      id: 104,
      title: '周末户外徒步',
      date: dayPlus4,
      startTime: '14:00',
      endTime: '15:30',
      color: '#2CA8FF',
      allDay: false,
    },
    {
      id: 105,
      title: '提交月度复盘文档',
      date: dayPlus7,
      startTime: '',
      endTime: '',
      color: '#F59E0B',
      allDay: true,
    },
  ];

  // Add an earlier completed event if it's after 09:00 so past-event dimming is immediately visible
  if (currentHour >= 9) {
    events.unshift({
      id: 100,
      title: '晨间站会',
      date: today,
      startTime: '08:00',
      endTime: '08:30',
      color: '#8B5CF6',
      allDay: false,
    });
  }

  return events;
}
