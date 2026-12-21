// Inline SVG icon set (24x24 grid, 1.75 stroke, currentColor). No dependency, nothing is fetched. Icons are decorative by default (aria-hidden);
// pass `label` when an icon stands alone so it gets role="img" and an accessible name.
const P = {
  home: 'M3 11.5 12 4l9 7.5M5.5 10v9.5h13V10M10 19.5v-5h4v5',
  grid: 'M4 4h6.5v6.5H4zM13.5 4H20v6.5h-6.5zM4 13.5h6.5V20H4zM13.5 13.5H20V20h-6.5z',
  finance: 'M4 19.5h16M6 16V10M10 16V6M14 16v-4M18 16V8',
  ledger: 'M6 3.5h10.5a1.5 1.5 0 0 1 1.5 1.5v14.5H7.5A1.5 1.5 0 0 1 6 18zM6 18a1.5 1.5 0 0 0 1.5 1.5M9.5 8h5M9.5 12h5',
  box: 'M12 3 20 7.5v9L12 21l-8-4.5v-9zM4 7.5l8 4.5 8-4.5M12 12v9',
  warehouse: 'M3 10 12 4l9 6v10H3zM8 20v-6h8v6M8 17h8',
  users: 'M9 11a3.2 3.2 0 1 0 0-6.4A3.2 3.2 0 0 0 9 11zM3 19.5c0-3 2.7-5 6-5s6 2 6 5M16 4.8a3 3 0 0 1 0 5.8M18 14.8c1.8.6 3 2.2 3 4.7',
  user: 'M12 11.5a3.6 3.6 0 1 0 0-7.2 3.6 3.6 0 0 0 0 7.2zM4.5 20c0-3.6 3.4-6 7.5-6s7.5 2.4 7.5 6',
  handshake: 'M3 12l4-4 4 2 3-2 4 4-5 6-3.5-2L7 18zM3 12v4M21 12v4',
  cart: 'M3 4h2.5l2 11h10l2-8H7M9.5 19.5h.01M16.5 19.5h.01',
  factory: 'M3 20V9l5 3V9l5 3V6h3v14zM3 20h18M16 10V4h3v6',
  flask: 'M9.5 3.5h5M10.5 3.5v5.2L5 18a2 2 0 0 0 1.7 3h10.6a2 2 0 0 0 1.7-3l-5.5-9.3V3.5M7.5 15h9',
  wrench: 'M14.5 6.5a4 4 0 0 0 5 5L20 12 12 20a2.1 2.1 0 0 1-3-3l8-8zM8 5l2 2-2.5 2.5-2-2z',
  folder: 'M3.5 6.5a1.5 1.5 0 0 1 1.5-1.5h4l2 2.5h8a1.5 1.5 0 0 1 1.5 1.5v8.5a1.5 1.5 0 0 1-1.5 1.5H5a1.5 1.5 0 0 1-1.5-1.5z',
  briefcase: 'M4 8h16v11H4zM9 8V5.5h6V8M4 13h16',
  bars: 'M5 20V11M10 20V5M15 20v-6M20 20V8',
  pie: 'M12 3v9h9a9 9 0 1 1-9-9zM15.5 3.6A9 9 0 0 1 20.4 8.5H15.5z',
  trend: 'M3.5 17 9 11.5l4 4L20.5 7M15 7h5.5v5.5',
  settings: 'M12 15.2a3.2 3.2 0 1 0 0-6.4 3.2 3.2 0 0 0 0 6.4zM19 12a7 7 0 0 0-.1-1.3l2-1.5-2-3.4-2.3.9a7 7 0 0 0-2.2-1.3L14 3h-4l-.4 2.4a7 7 0 0 0-2.2 1.3l-2.3-.9-2 3.4 2 1.5A7 7 0 0 0 5 12c0 .4 0 .9.1 1.3l-2 1.5 2 3.4 2.3-.9a7 7 0 0 0 2.2 1.3L10 21h4l.4-2.4a7 7 0 0 0 2.2-1.3l2.3.9 2-3.4-2-1.5c.1-.4.1-.9.1-1.3z',
  search: 'M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13zM20 20l-4.8-4.8',
  bell: 'M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15zM10 20.5a2 2 0 0 0 4 0',
  menu: 'M4 6.5h16M4 12h16M4 17.5h16',
  'chevron-down': 'm6 9 6 6 6-6', 'chevron-right': 'm9 6 6 6-6 6', 'chevron-left': 'm15 6-6 6 6 6', 'chevron-up': 'm6 15 6-6 6 6',
  'chevrons-left': 'm12 6-6 6 6 6M18 6l-6 6 6 6', 'chevrons-right': 'm6 6 6 6-6 6M12 6l6 6-6 6',
  check: 'm5 12.5 4.5 4.5L19 7.5', x: 'M6 6l12 12M18 6 6 18', plus: 'M12 5v14M5 12h14', minus: 'M5 12h14',
  alert: 'M12 4 21.5 20h-19zM12 10v4.5M12 17.2h.01',
  info: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 11v5.5M12 7.8h.01',
  'check-circle': 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM8 12.2l2.9 2.9L16.2 9.5',
  'x-circle': 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM9 9l6 6M15 9l-6 6',
  sun: 'M12 16.5a4.5 4.5 0 1 0 0-9 4.5 4.5 0 0 0 0 9zM12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4',
  moon: 'M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z',
  monitor: 'M3.5 5h17v11h-17zM9 20h6M12 16v4',
  logout: 'M10 4.5H5.5v15H10M15 8l4 4-4 4M19 12H9',
  filter: 'M4 5h16l-6.2 7.5V19l-3.6-1.8v-4.7z',
  columns: 'M4 5h16v14H4zM9.3 5v14M14.7 5v14',
  bookmark: 'M7 4h10v16l-5-3.8L7 20z',
  'sort-up': 'M12 19V6M6.5 11.5 12 6l5.5 5.5', 'sort-down': 'M12 5v13M6.5 12.5 12 18l5.5-5.5',
  sort: 'M8 5v14M4.5 15.5 8 19l3.5-3.5M16 19V5M12.5 8.5 16 5l3.5 3.5',
  download: 'M12 4v11M7 11l5 5 5-5M5 19.5h14',
  refresh: 'M20 11a8 8 0 0 0-14.3-4.2L4 8.5M4 4v4.5h4.5M4 13a8 8 0 0 0 14.3 4.2L20 15.5M20 20v-4.5h-4.5',
  external: 'M14 4h6v6M20 4l-9 9M18 14v5.5H4.5V6H10',
  sparkles: 'M12 3.5l1.8 4.7 4.7 1.8-4.7 1.8L12 16.5l-1.8-4.7L5.5 10l4.7-1.8zM18.5 15l.8 2.2 2.2.8-2.2.8-.8 2.2-.8-2.2-2.2-.8 2.2-.8z',
  inbox: 'M3.5 13.5 6 5.5h12l2.5 8M3.5 13.5V19h17v-5.5h-5.2a3.3 3.3 0 0 1-6.6 0z',
  clock: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7v5.2l3.3 2',
  shield: 'M12 3 20 6v6c0 4.5-3.3 7.7-8 9-4.7-1.3-8-4.5-8-9V6zM8.8 12.2l2.2 2.2 4.2-4.4',
  database: 'M12 10c4.4 0 8-1.3 8-3s-3.6-3-8-3-8 1.3-8 3 3.6 3 8 3zM4 7v10c0 1.7 3.6 3 8 3s8-1.3 8-3V7M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3',
  file: 'M7 3.5h7.5L19 8v12.5H7zM14 3.5V8.5h5M9.5 13h6M9.5 16.5h6',
  building: 'M5 20.5V4.5h9v16M14 9.5h5v11M8.5 8h2M8.5 11.5h2M8.5 15h2M3.5 20.5h17',
  truck: 'M2.5 6.5h11v9h-11zM13.5 9.5h4l3 3.2v2.8h-7M7 18.7a1.7 1.7 0 1 0 0-3.4 1.7 1.7 0 0 0 0 3.4zM17 18.7a1.7 1.7 0 1 0 0-3.4 1.7 1.7 0 0 0 0 3.4z',
  tag: 'M3.5 12.2V4.5h7.7l9 9a1.6 1.6 0 0 1 0 2.2l-5.5 5.5a1.6 1.6 0 0 1-2.2 0zM7.6 8.5h.01',
  calc: 'M6 3.5h12v17H6zM8.8 7h6.4v3H8.8zM9 14h.01M12 14h.01M15 14h.01M9 17.2h.01M12 17.2h.01M15 17.2h.01',
  scale: 'M12 4v16M6 20h12M4 8h16M4 8l-2 6a3 3 0 0 0 6 0zM20 8l-2 6a3 3 0 0 0 6 0z',
  globe: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM3.5 12h17M12 3c2.6 2.4 3.8 5.4 3.8 9s-1.2 6.6-3.8 9c-2.6-2.4-3.8-5.4-3.8-9S9.4 5.4 12 3z',
  key: 'M8.5 14.5a4 4 0 1 1 3.2-6.4L20 8.5v3h-2.5v2.5H15l-3.2.6a4 4 0 0 1-3.3.4zM8 10.2h.01',
  list: 'M9 6.5h11M9 12h11M9 17.5h11M4.5 6.5h.01M4.5 12h.01M4.5 17.5h.01',
  target: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 16.5a4.5 4.5 0 1 0 0-9 4.5 4.5 0 0 0 0 9zM12 12.2h.01',
  funnel: 'M3.5 5h17l-6 7v6.5l-5 2V12z',
  receipt: 'M6 3.5h12v17l-3-1.8-3 1.8-3-1.8-3 1.8zM9 8.5h6M9 12h6',
  coins: 'M9.5 13a5.5 3 0 1 0 0-6 5.5 3 0 0 0 0 6zM4 10v3.5c0 1.7 2.5 3 5.5 3M15 10.5c2.6.2 5 1.3 5 3 0 1.7-2.5 3-5.5 3s-5.5-1.3-5.5-3',
  pencil: 'M4 20l1-4.2L16.5 4.3a1.7 1.7 0 0 1 2.4 0l.8.8a1.7 1.7 0 0 1 0 2.4L8.2 19zM14.5 6.3l3.2 3.2',
  trash: 'M4.5 7h15M9.5 7V4.5h5V7M6.5 7l.8 12.5h9.4L17.5 7M10 11v5.5M14 11v5.5',
  copy: 'M9 9h10.5v11H9zM15 9V4.5H4.5V15H9',
  more: 'M5 12h.01M12 12h.01M19 12h.01',
  lock: 'M6 11h12v9.5H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3M12 15v2',
  link: 'M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3A4 4 0 0 0 11 18.7l1-1',
  'arrow-up': 'M12 19V5M6 11l6-6 6 6', 'arrow-down': 'M12 5v14M6 13l6 6 6-6', 'arrow-right': 'M5 12h14M13 6l6 6-6 6',
  'panel-left': 'M4 5h16v14H4zM9.5 5v14', mobile: 'M7.5 3.5h9v17h-9zM11 17.5h2',
};

export const ICON_NAMES = Object.keys(P);

export default function Icon({ name, size = 18, label, className = '', ...rest }) {
  const d = P[name] ?? P.info;
  return (
    <svg className={`icon ${className}`} width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"
      strokeLinecap="round" strokeLinejoin="round" role={label ? 'img' : undefined} aria-label={label} aria-hidden={label ? undefined : true} focusable="false" {...rest}>
      <path d={d} />
    </svg>
  );
}
