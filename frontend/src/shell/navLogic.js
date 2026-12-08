// Pure helpers for the side navigation and breadcrumbs. Nav entries are [path, label, permission?, exact?, group?].

/** The entry the location belongs to: an exact entry matches only its own path; others match their path and anything below it. Longest path wins. */
export function matchNav(nav, pathname) {
  let best;
  for (const e of nav) {
    const [to, , , exact] = e;
    const hit = exact ? pathname === to : pathname === to || pathname.startsWith(`${to}/`);
    if (hit && (!best || to.length > best[0].length)) best = e;
  }
  return best;
}

/** Home > Module > Section. The section is the matched entry (plain text, never a link, so it cannot duplicate the side-navigation link). */
export function buildCrumbs(module, nav, pathname) {
  const crumbs = [{ label: 'Home', to: '/' }];
  if (module?.title) crumbs.push({ label: module.title, to: pathname === module.root ? undefined : module.root });
  const m = matchNav(nav, pathname);
  if (m) crumbs.push({ label: m[1] });
  return crumbs;
}
