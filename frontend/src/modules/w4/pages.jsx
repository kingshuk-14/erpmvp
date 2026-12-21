import { a1Page } from '../a1/A1Reports.jsx';
import { W4_NAV, W4_ACTION_NAV } from './specs.js';
import { w4ActionPage } from './actions.jsx';

// The wave W4 routes of a module as [relative path, page component]; built once at import so the components are stable between renders.
export const w4Routes = (mod) => [
  ...W4_NAV[mod].map(([p, , , key]) => [p.slice(mod.length + 2), a1Page(key)]),
  ...(W4_ACTION_NAV[mod] ?? []).map(([p, , , key]) => [p.slice(mod.length + 2), w4ActionPage(key)]),
];
