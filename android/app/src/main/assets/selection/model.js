'use strict';
const weekDay = '日一二三四五六日',
  number = (n) => Number(n || 0).toLocaleString('en-US'),
  clean = (s) =>
    String(s ?? '')
      .normalize('NFKC')
      .toLowerCase()
      .replace(/[\s·.。•()（）,，:、_\-/]/g, '');
const uniq = (a) => [...new Set(a.filter(Boolean))],
  sum = (a, fn) => a.reduce((s, x) => s + fn(x), 0);
const escapeHtml = (s) =>
  String(s ?? '').replace(
    /[&<>"']/g,
    (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c],
  );
const esc = escapeHtml;
const label = (s) =>
  ({
    专业选修课程: '专业选修',
    专业核心课程: '专业核心',
    专业大类基础课程: '专业基础',
    基础通识类选修课: '通识选修',
    基础通识类核心课: '通识核心',
    数学和基础科学类课程: '数学与基础科学',
    通识类课程: '通识',
    公共课程: '公共课',
  })[s] ||
  s ||
  '';
const aliases = {
  高等数学: '高数',
  线性代数: '线代',
  计算机组成原理: '计组 机组',
  计算机网络: '计网',
  数据库系统: '数据库 db',
  数据结构: '数据结构 ds',
  操作系统: 'os',
  概率论与数理统计: '概率统计 概统',
  大学物理: '大物',
  大学英语: '大英',
  人工智能: 'ai',
  机器学习: 'ml',
  自然语言处理: 'nlp',
  数字逻辑: '数逻',
  离散数学: '离散',
  程序设计: '编程',
};
function roman(s, dict) {
  const chars = Array.from(clean(s));
  let a = '',
    b = '';
  for (let i = 0; i < chars.length; i++) {
    const c = chars[i];
    // Resolve the reading without expanding one character into several initials.
    let p = dict[c] || c;
    if (c === '重' && chars[i + 1] === '庆') p = 'chong';
    if (c === '行' && chars[i - 1] === '银') p = 'hang';
    if (c === '乐' && chars[i - 1] === '音') p = 'yue';
    if (c === '长' && chars[i + 1] === '安') p = 'chang';
    a += p;
    b += p[0];
  }
  return a + ' ' + b;
}
// Many sections have identical week expressions. Keep read-only results bounded
// across term changes and share them between filtering and the plan calendar.
const weekSets = new Map();
function weekNums(text) {
  if (weekSets.has(text)) return weekSets.get(text);
  const weeks = parseWeeks(text);
  if (weekSets.size >= 256) weekSets.clear();
  weekSets.set(text, weeks);
  return weeks;
}
function parseWeeks(text) {
  const out = new Set();
  for (const u of (text || '').split(',')) {
    const m = u.match(/^(\d+)(?:-(\d+))?周(?:\(([单双])\))?$/);
    if (!m) return null;
    let l = +m[1],
      h = +(m[2] || m[1]);
    if (l < 1 || h > 64 || h < l) return null;
    if (m[3] && l % 2 !== (m[3] === '单' ? 1 : 0)) l++;
    if (l > h) return null;
    for (let i = l; i <= h; i += m[3] ? 2 : 1) out.add(i);
  }
  return out.size ? out : null;
}
function weeksMeet(a, b, week = 0) {
  const left = weekNums(a),
    right = weekNums(b);
  if (!left || !right) return false;
  if (week) return left.has(week) && right.has(week);
  for (const w of left) if (right.has(w)) return true;
  return false;
}
function clash(a, b, week = 0) {
  if (!a || !b || a.id === b.id) return false;
  for (const [ad, ap, aq, aw] of a.times)
    for (const [bd, bp, bq, bw] of b.times)
      if (ad === bd && ap <= bq && bp <= aq && weeksMeet(aw, bw, week)) return true;
  return false;
}
const vague = (s) => !!s.dif || !s.times.length || s.times.some((t) => !weekNums(t[3]));
function makePlan(plan) {
  // Keep sibling branches independent. Use the official parent totals, never add parent and child credits.
  const cats = new Map(),
    byCode = new Map(),
    known = new Map(),
    rec = new Set(plan.recommended);
  function traverse(n, parent, category, parents) {
    const name = n.category || category;
    const top = !!name && name !== category;
    const entry = top
      ? {
          key: cats.size,
          name,
          short: label(name),
          required: n.required,
          earned: n.earned,
          taking: n.taking,
          met: n.met,
          items: [],
          parts: [],
          missing: 0,
        }
      : parent;
    if (top) cats.set(entry.key, entry);
    if (!top && entry && n.title !== name && n.required > 0)
      entry.parts.push({ label: n.title, required: n.required, earned: n.earned });
    const path = [...parents, n];
    for (const c of n.courses || []) {
      const link = {
        ...c,
        group: entry,
        path: path.map((x) => x.title),
        needed:
          c.state === 'pending' && !!entry && path.every((x) => !x.met) &&
          Number.isFinite(entry.earned) && Number.isFinite(entry.required) && entry.required > entry.earned,
      };
      if (entry) entry.items.push(link);
      if (!byCode.has(c.code)) byCode.set(c.code, []);
      byCode.get(c.code).push(link);
      if (['earned', 'taking'].includes(c.state)) known.set(c.code, c.state);
    }
    for (const child of n.children || []) traverse(child, entry, name, path);
  }
  plan.groups.forEach((x) => traverse(x, null, '', []));
  for (const [code, links] of byCode) if (known.has(code)) links.forEach((y) => (y.needed = false));
  for (const c of cats.values()) {
    c.missing = Number.isFinite(c.required) && Number.isFinite(c.earned)
      ? Math.max(0, +(c.required - c.earned).toFixed(2)) : null;
    c.items = [...new Map(c.items.map((x) => [x.code, x])).values()];
  }
  return { cats: [...cats.values()], byCode, known, rec };
}
function enrich(g, plan) {
  g.links = plan.byCode.get(g.code) || [];
  g.matches = g.links.filter((x) => x.needed);
  g.status = plan.known.get(g.code);
  g.recommended = g.sections.some((s) => plan.rec.has(s.id));
  g.general = g.sections.some((s) => s.general || s.category === '通识类课程');
  g.category = uniq(g.links.map((x) => x.group?.short).concat(g.sections.map((s) => label(s.category))));
  g.tokens = clean(
    [
      g.code,
      g.name,
      g.dept,
      g.en,
      g.tags,
      g.credit + '学分',
      g.category.join(' '),
      ...Object.keys(aliases)
        .filter((k) => g.name.includes(k))
        .map((k) => aliases[k]),
    ].join('|'),
  );
  return g;
}
function searchPart(g, s, words, dict) {
  if (!words.length) return true;
  for (const w of words) {
    if (g.tokens.includes(w)) continue;
    const romanized = /^[a-z]{2,}$/.test(w);
    if (romanized && (g.py ??= roman(g.name, dict)).includes(w)) continue;
    if (!s) return false;
    const other = (s.tokens ??= clean(
      [
        s.teacher,
        s.campus,
        s.tag,
        s.general,
        s.area,
        s.nature,
        s.category,
        s.lang,
        s.exam,
        s.no + '班',
        ...s.times.map(
          (t) => '周' + weekDay[t[0]] + '|星期' + weekDay[t[0]] + '|' + t[1] + '-' + t[2] + '节|' + t[4],
        ),
      ].join('|'),
    ));
    if (other.includes(w) || (romanized && (s.py ??= roman(s.teacher, dict)).includes(w))) continue;
    return false;
  }
  return true;
}
function initialFilter() {
  return {
    campus: '',
    nature: '',
    type: '',
    credit: '',
    day: 0,
    period: 0,
    periods: [],
    free: false,
    tag: '',
    dept: '',
    unread: false,
  };
}
// The weekday, day part and exact period must intersect in one meeting of one section.
function matchesTime([day, start, end], f) {
  if (f.day && day !== f.day) return false;
  if (f.period === 1) end = Math.min(end, 4);
  if (f.period === 2) {
    start = Math.max(start, 5);
    end = Math.min(end, 8);
  }
  if (f.period === 3) start = Math.max(start, 9);
  return start <= end && (!f.periods?.length || f.periods.some((n) => start <= n && n <= end));
}
function testSection(s, f, others) {
  if (
    (f.campus && s.campus !== f.campus) ||
    (f.nature && s.nature !== f.nature) ||
    (f.type && s.category !== f.type) ||
    (f.tag && !(s.tag || '').split(/[,，]/).includes(f.tag))
  )
    return false;
  if ((f.day || f.period || f.periods?.length) && !s.times.some((t) => matchesTime(t, f))) return false;
  if (f.free && (vague(s) || others.some((x) => vague(x) || clash(s, x)))) return false;
  return true;
}
function creditTest(c, v) {
  return !v || (c != null && (v === '4+' ? c >= 4 : v === '≤1' ? c <= 1 : c === +v));
}
function orderScore(g, current, term) {
  if (!current) return 9;
  if (g.status) return 10;
  if (g.matches.length) {
    const base = g.matches.some((v) => v.group.short === '专业核心')
      ? 0
      : g.matches.some((v) => v.group.short === '专业选修')
        ? 1
        : 2;
    return base - (g.recommended ? 0.25 : 0) - (g.matches.some((v) => v.suggest === term) ? 0.35 : 0);
  }
  if (g.recommended) return 3;
  if (g.links.length) return 4;
  return 7;
}
