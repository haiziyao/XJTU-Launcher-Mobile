const $ = (id) => document.getElementById(id);
const icon = (k, n = 18) =>
  '<svg aria-hidden="true" width="' + n + '" height="' + n + '" viewBox="0 0 24 24">' + glyphs[k] + '</svg>';
const btn = (act, val, text, cl = '', aria = '', attr = '') =>
  '<button type="button" data-do="' +
  act +
  '" data-val="' +
  esc(val) +
  '" class="' +
  cl +
  '" ' +
  (aria ? 'aria-label="' + esc(aria) + '" ' : '') +
  attr +
  '>' +
  text +
  '</button>';
const badge = (s, cl = '') => (s ? '<span class="tag ' + cl + '">' + esc(s) + '</span>' : '');
const title = (s, right = '') => '<div class="subtitle">' + esc(s) + right + '</div>';
const note = (s, flag = false) => '<div class="hintbox' + (flag ? ' caution' : '') + '">' + esc(s) + '</div>';
// WebKit can suspend frame callbacks for an obscured view. Do not block the local snapshot on a frame forever.
const tick = () =>
  new Promise((resolve) => {
    const fallback = setTimeout(resolve, 600);
    requestAnimationFrame(() =>
      requestAnimationFrame(() => {
        clearTimeout(fallback);
        resolve();
      }),
    );
  });
const later = (ms) => new Promise((r) => setTimeout(r, ms));
const money = (n) => (n == null ? '学分待定' : n + ' 学分');
const clock = (s) => (s ? String(s).slice(5, 16).replace('T', ' ') : '');
// All school traffic and storage are owned by the native app.
const state = {
  term: null,
  filter: initialFilter(),
  tab: 'all',
  sort: 'fit',
  q: '',
  searching: false,
  limit: 28,
  stars: new Set(),
  plans: {},
  step: 0,
  group: null,
  historyCourse: null,
  seq: 0,
  input: false,
};
let meta,
  plan,
  dictionary,
  groupMap,
  sections,
  all = [],
  result = [],
  pendingDirectory = 0,
  pendingFilter,
  dialogKind,
  detailCode,
  stack = [],
  snapshots = null,
  observed = new Set(),
  generation = 0,
  popTimer,
  localOK = true;
const fresh = new Map(),
  inflight = new Map(),
  queue = [];
let pumping = false,
  nextFetch = 0;
// The focused list controls study-plan tools. It is not evidence of a teaching term.
const onTerm = () => !!state.term && state.term === meta.focusTerm;
const onRound = () => meta.active && state.term === meta.roundTerm;
function termRole(term) {
  if (!term) return '';
  const roles = [];
  if (term === meta.teachingTerm) roles.push('当前教学学期');
  if (term === meta.roundTerm) roles.push(meta.active ? '本轮选课' : '选课须知待确认');
  return roles.join(' · ');
}
const catalog = () => state.term === 'catalog';
const groups = () => plan.cats;
const source = () => meta.terms.find((t) => t.term === state.term);
const chosen = () => state.plans[state.term] || [];
const picks = () =>
  chosen()
    .map((id) => sections.get(id))
    .filter(Boolean);
const primaryPicks = () => {
  const first = new Map();
  for (const s of picks()) if (!first.has(s.code)) first.set(s.code, s);
  return [...first.values()];
};
const compare = (s, week = 0) => primaryPicks().filter((t) => t.code !== s.code && clash(s, t, week));
function tip(msg) {
  const t = $('toast');
  clearTimeout(popTimer);
  t.hidden = false;
  t.textContent = msg;
  if ($('sheet').open) $('sheet').append(t);
  else $('app').append(t);
  popTimer = setTimeout(() => {
    t.hidden = true;
  }, 2100);
}
function head() {
  $('down').innerHTML = icon('chevron-down', 14);
  const label = (source()?.name || state.term || '正在加载')
    .replace('学年 ', ' · ')
    .replace(/^(\d{4})-\d{2}(\d{2})/, '$1–$2');
  const role = termRole(state.term);
  $('term').textContent = catalog() ? '课程库 · 含历史课程' : role ? role + ' · ' + label : label;
  $('exit').innerHTML = icon('arrow-left', 20);
  $('planBtn').innerHTML =
    icon('calendar-days', 21) + (chosen().length ? '<em>' + chosen().length + '</em>' : '');
  $('planBtn').hidden = catalog();
  $('syncBtn').innerHTML = icon('refresh-cw', 20);
  $('searchIcon').innerHTML = icon('search', 19);
  $('findCourse').innerHTML = icon('search', 17) + (catalog() ? '搜索课程' : '搜课程或教师');
  const searchHint = catalog() ? '搜课程、英文名或开课单位' : '搜课程、教师或拼音';
  $('query').placeholder = searchHint;
  $('query').setAttribute('aria-label', searchHint + '，也支持课程号');
  $('clear').innerHTML = icon('circle-x', 18);
}
function gapItem(c) {
  const percent = Math.max(0, Math.min(100, ((c.earned || 0) * 100) / (c.required || 1)));
  return btn(
    'group',
    c.key,
    '<div class="spread"><b>' +
      esc(c.short) +
      '</b><span class="lack">' +
      (c.met ? '已满足' : c.missing ? '差 ' + c.missing + ' 学分' : '待核对') +
      '</span></div><div class="meter"><i style="width:' +
      percent +
      '%"></i></div>',
    'gapItem',
    c.short + '，已获 ' + (c.earned ?? '待核对') + ' 学分，要求 ' + (c.required ?? '待核对') + ' 学分',
  );
}
function auditPanel() {
  const chosen = ['专业核心', '专业选修'].map((k) => groups().find((c) => c.short === k)).filter(Boolean);
  const list = [
    ...new Set(
      chosen.concat(
        groups().filter((c) => c.missing > 0 && !c.met),
        groups(),
      ),
    ),
  ].slice(0, 2);
  $('progress').hidden = !onTerm();
  if (!list.length) {
    $('progress').innerHTML =
      '<div class="audit frost surface">' +
      btn(
        'sync',
        '',
        icon('graduation-cap', 18) +
          '学业进度<span class="sm muted">' +
          (auditError ? '暂未匹配 · 查看原因' : '正在读取…') +
          '</span>',
        'auditTop',
      ) +
      '</div>';
    return;
  }
  $('progress').innerHTML =
    '<div class="audit frost surface">' +
    btn(
      'progress',
      '',
      '<span class="row">' +
        icon('graduation-cap', 19) +
        '<b>学业进度</b></span><span class="row">全部要求' +
        icon('chevron-right', 14) +
        '</span>',
      'auditTop',
    ) +
    '<div class="duo">' +
    list.map(gapItem).join('') +
    '</div></div>';
}
function compactControls() {
  $('app').classList.toggle('compact', !!(state.searching || state.group || state.historyCourse));
  $('findCourse').hidden = state.searching;
  $('filterBtn').classList.toggle('beside-input', state.searching);
  $('findCourse').setAttribute('aria-expanded', String(state.searching));
  $('search').hidden = !state.searching;
}
function renderControls() {
  compactControls();
  let tabs = [
    ['all', '全部'],
    ...(onTerm() ? [['need', '还缺的'], ...(onRound() ? [['rec', '推荐']] : []), ['general', '通识']] : []),
    ...(catalog()
      ? [
          ['enabled', '现行'],
          ['outline', '有大纲'],
        ]
      : []),
    ['star', '收藏'],
  ];
  $('tabs').innerHTML = tabs
    .map(([k, n]) =>
      btn(
        'tab',
        k,
        (k === 'star' ? icon('bookmark', 15) : '') +
          n +
          (k === 'star' && state.stars.size ? '<small>' + state.stars.size + '</small>' : ''),
        k === state.tab ? 'on' : '',
        n,
        'aria-pressed="' + (state.tab === k) + '"',
      ),
    )
    .join('');
  const tags = [];
  if (state.historyCourse) tags.push(['historyCourse', '只看「' + state.historyCourse.name + '」']);
  if (state.group) tags.push(['group', state.group.short]);
  for (const [k, v] of Object.entries(state.filter))
    if (Array.isArray(v) ? v.length : v)
      tags.push([
        k,
        {
          credit: v + ' 学分',
          period: ['', '上午', '下午', '晚上'][v],
          periods: k === 'periods' ? '第 ' + v.join('、') + ' 节' : '',
          day: '周' + weekDay[v],
          free: '无冲突',
          unread: '未修读',
        }[k] || label(v),
      ]);
  $('applied').hidden = !tags.length;
  $('applied').innerHTML = tags
    .map(([k, s]) => btn('unfilter', k, '<span class="trunc">' + esc(s) + '</span>' + icon('x', 13), '', '移除' + s))
    .join('');
  const n = tags.length;
  $('filterBtn').innerHTML = icon('sliders-horizontal', 17) + (n ? '筛选 ' + n : '筛选');
  $('filterBtn').setAttribute('aria-label', '筛选课程');
  $('filterBtn').classList.toggle('on', n > 0);
  $('sort').innerHTML =
    icon('arrow-up-down', 14) +
    {
      fit: '学业优先',
      base: '默认顺序',
      credit: '学分从高到低',
      name: '课程名称',
      classes: '教学班最多',
    }[state.sort];
}
function selectRows() {
  const words = (catalog() ? '' : state.q).trim().split(/\s+/).map(clean).filter(Boolean),
    f = state.filter,
    ready = primaryPicks(),
    rows = [];
  for (const g of all) {
    if (
      (state.historyCourse && g.code !== state.historyCourse.code) ||
      (state.tab === 'need' && !g.matches.length) ||
      (state.tab === 'rec' && !g.recommended) ||
      (state.tab === 'star' && !state.stars.has(g.code)) ||
      (state.tab === 'general' && !g.general) ||
      (state.tab === 'enabled' && g.flag !== '1') ||
      (state.tab === 'outline' && !g.content)
    )
      continue;
    if (state.group && !g.links.some((x) => x.group === state.group && (state.tab !== 'need' || x.needed)))
      continue;
    if ((f.unread && g.status) || !creditTest(g.credit, f.credit) || (f.dept && g.dept !== f.dept)) continue;
    if (catalog()) {
      if (!searchPart(g, null, words, dictionary)) continue;
    } else {
      const others = f.free ? ready.filter((s) => s.code !== g.code) : [];
      g.visible = g.sections.filter((s) => testSection(s, f, others) && searchPart(g, s, words, dictionary));
      if (state.tab === 'rec') g.visible = g.visible.filter((s) => plan.rec.has(s.id));
      if (state.tab === 'general')
        g.visible = g.visible.filter((s) => s.general || s.category === '通识类课程');
      if (!g.visible.length) continue;
    }
    const query = words.join('');
    g.rank =
      (query && (clean(g.name) === query || clean(g.code) === query) ? -100 : 0) +
      (state.sort === 'fit' ? orderScore(g, onTerm(), state.term) : 0);
    rows.push(g);
  }
  if (state.sort !== 'base' || words.length)
    rows.sort(
      (a, b) =>
        a.rank - b.rank ||
        (state.sort === 'credit'
          ? b.credit - a.credit
          : state.sort === 'classes'
            ? b.visible.length - a.visible.length
            : state.sort === 'name'
              ? a.name.localeCompare(b.name, 'zh-Hans-CN')
              : 0),
    );
  return rows;
}
const starBtn = (g) =>
  btn(
    'star',
    g.code,
    icon('bookmark', 20),
    'star' + (state.stars.has(g.code) ? ' on' : ''),
    (state.stars.has(g.code) ? '取消收藏' : '收藏') + g.name,
    'aria-pressed="' + state.stars.has(g.code) + '"',
  );
const dayText = (t) => '周' + weekDay[t[0]] + ' ' + (t[1] === t[2] ? t[1] : t[1] + '–' + t[2]) + ' 节';
const person = (s) => (s.teacher || '教师待定').replace(/[,，]/g, '、');
const tagsFor = (g) => {
  if (catalog())
    return badge(
      g.flag === '1' ? '现行' : g.flag === '0' ? '历史' : '状态待定',
      g.flag === '1' ? '' : 'gray',
    );
  if (!onTerm()) return '';
  if (g.status) return badge(g.status === 'taking' ? '在修' : '已修', 'gray');
  if (g.matches.length)
    return badge(g.matches[0].group.short, g.matches[0].group.short === '专业选修' ? 'green' : '');
  if (g.recommended) return badge('推荐');
  if (g.general) return badge('通识', 'green');
  const s = g.visible[0];
  return badge(s.tag?.split(',')[0] || '', 'gray');
};
const countSpan = (s, mode = 'list') =>
  '<span class="count wait" data-count="' +
  esc(s.id) +
  '" data-mode="' +
  mode +
  '" aria-label="人数加载中"></span>';
function courseHTML(g) {
  const s =
    !catalog() &&
    (picks().find((x) => x.code === g.code && g.visible.includes(x)) ||
      g.visible.find((x) => plan.rec.has(x.id)) ||
      g.visible[0]);
  const m = s && s.times.find((t) => matchesTime(t, state.filter)),
    n = g.visible?.length;
  let top = '<div class="headline"><h3>' + esc(g.name) + '</h3>' + tagsFor(g) + '</div>';
  let mid =
    '<div class="meta"><span>' +
    money(g.credit) +
    '</span>·<span class="trunc">' +
    esc(g.dept || '开课单位待定') +
    '</span></div>';
  let bottom = catalog()
    ? '<div class="preview"><span class="trunc">' +
      esc(g.en || g.lang || '') +
      '</span><span class="more">' +
      (g.content ? '查看大纲' : '课程资料') +
      icon('chevron-right', 14) +
      '</span></div>'
    : '<div class="courseInfo"><div class="row rowteacher">' +
      icon('user-round', 15) +
      '<span class="trunc">' +
      esc(person(s)) +
      (s.no ? ' · ' + esc(s.no) + ' 班' : '') +
      '</span>' +
      countSpan(s) +
      '</div>' +
      '<div class="row preview">' +
      icon('clock-3', 15) +
      '<span class="trunc ' +
      (s.dif ? 'warn' : '') +
      '">' +
      (s.dif ? '排课有差异 · ' : m ? dayText(m) + ' · ' : '时间待定 · ') +
      esc(m?.[4] || s.campus || '地点待定') +
      (s.times.length > 1 ? ' 等' : '') +
      '</span><span class="more">' +
      (chosen().includes(s.id) ? '已预排' : n + ' 个班') +
      icon('chevron-right', 15) +
      '</span></div></div>';
  return (
    '<article class="course">' +
    btn(
      'details',
      g.code,
      top + mid + bottom,
      'main',
      g.name + '，' + (catalog() ? '课程资料' : n + ' 个教学班'),
    ) +
    starBtn(g) +
    '</article>'
  );
}
function empty(a, b, text = '清空条件', action = 'reset') {
  return (
    '<div class="empty surface">' +
    icon('book-open', 32) +
    '<h3>' +
    esc(a) +
    '</h3><p>' +
    esc(b) +
    '</p>' +
    btn(action, '', text, 'primary') +
    '</div>'
  );
}
function showMore() {
  const begin = state.limit;
  state.limit = Math.min(result.length, state.limit + 28);
  $('items').insertAdjacentHTML('beforeend', result.slice(begin, state.limit).map(courseHTML).join(''));
  $('after').innerHTML =
    state.limit < result.length
      ? btn('more', '', '继续加载 ' + icon('chevron-down', 15))
      : result.length
        ? '已显示全部 ' + number(result.length) + ' 门课'
        : '';
  if (catalog() && result.length && state.limit >= result.length && directoryMore)
    $('after').innerHTML = btn(
      'directoryNext',
      '',
      directoryBusy ? '正在读取…' : '继续读取课程库 ' + icon('chevron-down', 15),
      'textbtn',
    );
  watch($('items'));
  if (state.limit < result.length) pager.observe($('after'));
  else pager.disconnect();
}
function emptyResults() {
  if (loading) return placeholders();
  if (!all.length && loadError) return empty('课程暂时无法读取', loadError, '重新读取', 'repeat');
  if (!catalog() && !all.length)
    return empty('该学期暂无排课', '学校没有返回已发布的教学班。', '切换学期', 'terms');
  if (state.tab === 'star' && !state.stars.size)
    return empty('还没有收藏', '点课程右侧的书签，方便下次接着看。', '浏览全部课程');
  if (catalog()) {
    if (directoryMore)
      return empty('已读课程中暂无匹配', '后续页面可能还有符合条件的课程。', '继续读取课程库', 'directoryNext');
    return empty('没有符合条件的课程', '试试更换关键词，或放宽学分和开课单位限制。');
  }
  if (state.historyCourse && !groupMap.has(state.historyCourse.code))
    return empty('该学期清单未列出这门课', '可以切换学期，或移除课程条件。', '查看该学期全部课程');
  return empty(
    '没有符合条件的课程',
    state.group
      ? '这个分组可能没有尚未修读且该学期开出的课程。'
      : '试试删除一个关键词，或放宽校区和时间限制。',
  );
}
function render(keep = false) {
  if (!keep) $('app').classList.remove('scrolled');
  const y = keep ? $('roll').scrollTop : 0;
  for (const el of document.querySelectorAll('[data-watch]')) el.removeAttribute('data-watch');
  renderControls();
  auditPanel();
  result = selectRows();
  $('found').innerHTML =
    '<b>' +
    number(result.length) +
    ' 门课</b>' +
    (catalog() ? '' : ' · ' + number(sum(result, (g) => g.visible.length)) + ' 个教学班');
  state.limit = keep ? Math.min(result.length, Math.max(0, state.limit - 28)) : 0;
  pager.disconnect();
  observer.disconnect();
  observed.clear();
  $('items').innerHTML = state.limit ? result.slice(0, state.limit).map(courseHTML).join('') : '';
  if (!result.length) $('items').innerHTML = emptyResults();
  showMore();
  $('roll').scrollTop = y;
  // The second school list may arrive while a shared time slot is open.
  if (dialogKind === 'planSlot') {
    const scroll = panel.scrollTop, prior = stack;
    if (showPlanSlot(selectedPlanSlot, false)) {
      stack = prior;
      restoreBack();
      panel.scrollTop = scroll;
    } else previous();
  }
  if ($('sheet').open) watch($('sheetBody'));
}
function reset(show = true) {
  clearTimeout(keyTimer);
  keyTimer = null;
  state.filter = initialFilter();
  state.group = null;
  state.historyCourse = null;
  state.q = '';
  state.searching = false;
  state.tab = 'all';
  state.input = false;
  $('query').value = '';
  compactControls();
  if (show) {
    if (catalog()) loadDirectory();
    else render();
  }
}
const pager = new IntersectionObserver(
  (rows) => {
    if (rows.some((r) => r.isIntersecting) && state.limit < result.length) showMore();
  },
  { root: $('roll'), rootMargin: '0px 0px 340px 0px' },
);
const observer = new IntersectionObserver(
  (rows) => {
    for (const row of rows)
      if (row.isIntersecting) {
        observed.add(row.target);
        paintCount(row.target);
      } else observed.delete(row.target);
  },
  { rootMargin: '20px' },
);
function watch(el) {
  for (const x of el.querySelectorAll('[data-count]:not([data-watch])')) {
    x.dataset.watch = '1';
    observer.observe(x);
  }
}
function paintObserved() {
  for (const x of observed)
    if (x.isConnected) paintCount(x);
    else observed.delete(x);
}
function paintCount(el) {
  const id = el.dataset.count,
    s = sections.get(id);
  if (!s) return;
  const full = el.dataset.mode === 'sheet',
    sync = onRound() && eligible.has(id),
    latest = sync ? fresh.get(id) : null;
  let v = latest?.value || snapshots?.[id];
  const isStale = latest?.failed || !latest || latest.expire < Date.now();
  if (sync && !document.hidden && (!latest || latest.expire < Date.now()) && (!dialogKind || full)) {
    if (!inflight.has(id) && !queue.some((j) => j.id === id)) queue.push({ id, gen: generation });
    pump();
  }
  if (snapshots === null && !v && loading && !sync) return;
  const [first, chosen, cap, at, origin] = v || [null, null, s.cap, null],
    capacity = cap ?? s.cap;
  const isSchool = origin === 'jwxt',
    chosenTitle = isSchool ? '教务已选 ' : '已选中 ';
  const valid = (n) => n !== null && n !== undefined && n !== '' && Number.isFinite(Number(n));
  const qty = (n) => (valid(n) ? '<b>' + esc(n) + '</b>' : '—');
  el.classList.remove('wait');
  el.removeAttribute('aria-label');
  const flag = latest?.failed ? '刷新失败 · ' : sync && isStale ? '更新中 · ' : '';
  if (full) {
    el.innerHTML =
      (sync ? '一志愿 ' + qty(first) + ' · ' : '') +
      chosenTitle +
      qty(chosen) +
      ' · 容量 ' +
      qty(capacity);
    const label = el.parentNode.querySelector('.minor');
    if (label)
      label.textContent =
        flag + (at ? (latest?.value && !latest.failed ? '刚更新 ' : '快照 ') + clock(at) : '人数暂无记录');
  } else {
    el.innerHTML =
      (sync && valid(first)
        ? '一志愿 ' + qty(first)
        : valid(chosen)
          ? chosenTitle + qty(chosen)
          : '人数待更新') + (valid(capacity) ? ' · 容量 ' + qty(capacity) : '');
    if (latest?.failed) el.innerHTML = icon('circle-alert', 13) + el.innerHTML;
    el.title = flag + (at ? '人数记录 ' + clock(at) : '暂缺人数记录');
  }
}
async function pump() {
  if (pumping) return;
  pumping = true;
  try {
    while (queue.length) {
      await later(Math.max(0, nextFetch - Date.now()));
      const { id, gen, force } = queue.shift() || {};
      if (
        !id ||
        gen !== generation ||
        !onRound() ||
        document.hidden ||
        (!force &&
          ![...observed].some(
            (x) => x.isConnected && x.dataset.count === id && (!dialogKind || x.dataset.mode === 'sheet'),
          ))
      )
        continue;
      inflight.set(id, true);
      nextFetch = Date.now() + 1250;
      try {
        const j = await ask('count', { id, term: state.term, force: !!force }, 18000);
        if (j.id !== id || !Array.isArray(j.values)) throw Error('unavailable');
        if (gen === generation) fresh.set(id, { value: j.values, expire: Date.now() + 60000 });
      } catch {
        if (gen === generation)
          fresh.set(id, { value: fresh.get(id)?.value, failed: true, expire: Date.now() + 30000 });
      } finally {
        inflight.delete(id);
        if (gen === generation || onTerm()) paintObserved();
      }
    }
  } finally {
    pumping = false;
  }
}
let modalId = 0;
const modal = $('sheet'),
  panel = $('sheetBody');
function openSheet(kind, heading, sub, body, bottom = '', extra = '', push = false) {
  if (push && modal.open) stack.push([dialogKind, detailCode, panel.scrollTop, expandedProgress()]);
  else if (!push) stack = [];
  modalId++;
  dialogKind = kind;
  $('sheetTop').innerHTML =
    (stack.length ? btn('prev', '', icon('arrow-left', 19), 'round', '返回上一页') : '') +
    '<div class="fill"><h2 id="dialogTitle">' +
    esc(heading) +
    '</h2>' +
    (sub ? '<p class="muted">' + esc(sub) + '</p>' : '') +
    '</div>' +
    extra +
    btn('close', '', icon('x', 20), 'round', '关闭');
  for (const el of panel.querySelectorAll('[data-watch]')) {
    observed.delete(el);
    observer.unobserve(el);
  }
  panel.innerHTML = body;
  $('sheetBottom').innerHTML = bottom || (meta.personalWeek && (kind === 'terms' || kind === 'plan')
    ? btn('personalWeek', '', '查看个人课表', 'body-link personal-week')
    : '');
  if (!modal.open) modal.showModal();
  panel.scrollTop = 0;
  watch(panel);
}
function toggleUpdate(kind, fn) {
  const y = panel.scrollTop,
    existing = stack;
  fn();
  stack = existing;
  panel.scrollTop = y;
}
function closeSheet() {
  for (const el of panel.querySelectorAll('[data-watch]')) {
    observed.delete(el);
    observer.unobserve(el);
  }
  if (modal.open) modal.close();
  stack = [];
  dialogKind = null;
  modalId++;
  if ($('toast').parentNode === modal) $('app').append($('toast'));
  paintObserved();
}
function previous() {
  const [kind, code, y, expanded] = stack.pop() || [],
    rest = stack;
  if (kind === 'details') details(code, false);
  else if (kind === 'progress') showProgress(expanded);
  else if (kind === 'plan') showPlan();
  else if (kind === 'planSlot') {
    // Reordering or removing a first choice can eliminate this overlap.
    if (!showPlanSlot(selectedPlanSlot, false)) return previous();
  } else return closeSheet();
  stack = rest;
  if (stack.length) restoreBack();
  panel.scrollTop = y;
}
const listItem = (act, v, name, sub = '', trailing = icon('chevron-right', 16), pre = '') =>
  btn(
    act,
    v,
    pre +
      '<span class="fill"><b>' +
      esc(name) +
      '</b>' +
      (sub ? '<small>' + esc(sub) + '</small>' : '') +
      '</span>' +
      trailing,
    'listrow',
  );
function terms() {
  const featured = meta.terms.filter((x) => termRole(x.term));
  const others = meta.terms.filter((x) => !termRole(x.term));
  const teaching = featured.some((x) => x.term === meta.teachingTerm);
  openSheet(
    'terms',
    '学期与课程库',
    teaching ? '仅加载你打开的学期' : '当前教学学期未核实，可按学期名称查课',
    (meta.windowNotice ? note(meta.windowNotice) : '') +
      '<div class="surface">' +
      featured
        .map((t) =>
          listItem(
            'term',
            t.term,
            termRole(t.term),
            t.name,
            state.term === t.term ? icon('check') : icon('chevron-right'),
            icon('calendar-check-2', 20),
          ),
        )
        .join('') +
      listItem(
        'term',
        'catalog',
        '完整课程库',
        '按课程号或名称查询，含历史课程',
        catalog() ? icon('check') : icon('chevron-right'),
        icon('library-big', 20),
      ) +
      '</div>' +
      (others.length ? title('全校课表', '<small class="muted">' + others.length + ' 个学期</small>') : '') +
      '<div class="termList">' +
      others
        .map((t) =>
          btn(
            'term',
            t.term,
            esc(t.name.replace('学年', '')) +
              (t.m != null ? '<small>' + number(t.n) + ' 门 · ' + number(t.m) + ' 个班</small>' : ''),
            t.term === state.term ? 'on' : '',
          ),
        )
        .join('') +
      '</div>',
  );
}
function sortSheet() {
  const options = {
    ...(onTerm() ? { fit: '学业优先' } : {}),
    base: '默认顺序',
    name: '课程名称',
    credit: '学分从高到低',
    ...(!catalog() ? { classes: '教学班最多' } : {}),
  };
  openSheet(
    'sort',
    '课程排序',
    '',
    '<div class="surface">' +
      Object.entries(options)
        .map(([k, name]) =>
          listItem(
            'chooseSort',
            k,
            name,
            k === 'fit' ? '优先展示能对应培养方案缺口的课程' : '',
            state.sort === k ? icon('check') : '',
          ),
        )
        .join('') +
      '</div>',
  );
}
const buttonGroup = (items, selected, op) =>
  '<div class="choicebox' + (op === 'set-periods' ? ' period-options' : '') + '">' +
  items
    .map(([v, name]) => {
      const on = Array.isArray(selected) ? (v ? selected.includes(v) : !selected.length) : v === selected;
      return btn(
        op,
        v,
        esc(name),
        'option' + (on ? ' on' : ''),
        op === 'set-periods' && v ? '第 ' + v + ' 节' : '',
        'aria-pressed="' + on + '"',
      );
    })
    .join('') +
  '</div>';
function filters(draft = false) {
  if (!draft) pendingFilter = { ...state.filter };
  const f = pendingFilter;
  const part = (name, key, opts) =>
    title(name) +
    buttonGroup(
      [['', '不限'], ...opts.map((t) => (Array.isArray(t) ? t : [t, label(t)]))],
      f[key] || '',
      'set-' + key,
    );
  const vals = (field) => uniq(all.flatMap((g) => g.sections.map((s) => s[field])));
  const depts = uniq(all.map((g) => g.dept)).sort((a, b) => a.localeCompare(b, 'zh-CN'));
  let html = '';
  if (!catalog()) {
    const enabled = [[true, '避开预排冲突']];
    html +=
      title('上课时间') +
      buttonGroup(
        [['', '不限'], ...Array.from({ length: 7 }, (_, i) => [i + 1, '周' + weekDay[i + 1]])],
        f.day || '',
        'set-day',
      ) +
      '<div style="height:9px"></div>' +
      buttonGroup(
        [
          ['', '全天'],
          [1, '上午'],
          [2, '下午'],
          [3, '晚上'],
        ],
        f.period || '',
        'set-period',
      ) +
      title('节次', '<small class="muted">多选，匹配任一节</small>') +
      buttonGroup(
        [['', '不限'], ...Array.from({ length: 11 }, (_, i) => [i + 1, String(i + 1)])],
        f.periods,
        'set-periods',
      ) +
      '<div style="margin-top:10px">' +
      buttonGroup(enabled, f.free, 'set-free') +
      '</div><p class="sm muted" style="margin-top:7px">按周次和节次核对第一志愿，排除待定和两端排课不一致的班。' +
      (primaryPicks().length ? '' : '尚未预排课程。') +
      '</p>';
    html += part('校区', 'campus', vals('campus'));
  }
  html += part('学分', 'credit', [['≤1', '≤ 1'], '1.5', '2', '2.5', '3', '3.5', ['4+', '≥ 4']]);
  if (onTerm()) {
    html +=
      (vals('nature').length ? part('性质', 'nature', vals('nature')) : '') +
      (vals('category').length ? part('选课端分类', 'type', vals('category')) : '') +
      (vals('tag').length ? part('教学标签', 'tag', uniq(vals('tag').flatMap((t) => t.split(/[,，]/)))) : '');
    html += title('修读状态') + buttonGroup([[true, '隐藏已修与在修']], f.unread, 'set-unread');
  }
  html +=
    title('开课单位') +
    '<select aria-label="开课单位" id="department"><option value="">全部开课单位</option>' +
    depts
      .map(
        (d) =>
          '<option ' + (d === f.dept ? 'selected' : '') + ' value="' + esc(d) + '">' + esc(d) + '</option>',
      )
      .join('') +
    '</select>';
  openSheet(
    'filter',
    '筛选课程',
    catalog() && directoryMore ? '仅筛选已读的 ' + number(all.length) + ' 门课程' : '',
    html,
    '<div class="actions">' +
      btn('wipe', '', '重置', 'secondary') +
      btn('apply', '', '查看结果', 'primary') +
      '</div>',
  );
  filterEstimate();
}
function filterEstimate() {
  const old = state.filter;
  const before = result.map((g) => g.visible);
  state.filter = pendingFilter;
  let n = selectRows().length;
  state.filter = old;
  $('sheetBottom').querySelector('[data-do=apply]').textContent = '查看 ' + number(n) + ' 门课';
  if (!catalog()) result.forEach((g, i) => (g.visible = before[i]));
}
function groupFilter(v) {
  closeSheet();
  reset(false);
  const c = groups().find((n) => n.key === +v);
  if (!c) return;
  state.group = c;
  state.tab = c.items.some((x) => x.needed) ? 'need' : 'all';
  render();
}
function expandedProgress() {
  if (dialogKind !== 'progress') return undefined;
  return new Set(Array.from(panel.querySelectorAll('details[open]'), (d) => d.dataset.group));
}
function refreshProgress() {
  if (dialogKind === 'progress') toggleUpdate('progress', showProgress);
}
function showProgress(expanded = expandedProgress()) {
  const unlisted = loading ? '待读取' : stored || loadError ? '待核实' : '本期未列';
  let names = groups().filter((c) => c.required || c.items.length);
  const order = ['专业核心', '专业选修', '专业基础', '通识核心', '通识选修'];
  const score = (c) => (order.indexOf(c.short) === -1 ? 10 : order.indexOf(c.short));
  names.sort((a, b) => score(a) - score(b));
  const items = names
    .map((c) => {
      const ids = uniq(c.items.filter((x) => x.needed && groupMap.has(x.code)).map((x) => x.code));
      const width = Math.min(100, (100 * (c.earned || 0)) / (c.required || 1));
      return (
        '<div class="box">' +
        '<div class="spread"><b>' +
        esc(c.name) +
        '</b>' +
        badge(c.met ? '已满足' : c.missing ? '差 ' + c.missing + ' 学分' : '待核对', c.met ? 'green' : '') +
        '</div>' +
        '<div class="meter"><i style="width:' +
        width +
        '%"></i></div><div class="spread sm muted" style="margin-top:8px"><span>已获 ' +
        (c.earned ?? '—') +
        ' / ' +
        (c.required ?? '—') +
        ' 学分</span>' +
        btn(
          'group',
          c.key,
          (ids.length ? '已查到 ' + ids.length + ' 门' : '查看对应课程') + icon('chevron-right', 14),
          'textbtn',
        ) +
        '</div>' +
        (c.items.length || c.parts.length
          ? '<details data-group="' + esc(c.name) + '"' + (expanded?.has(c.name) ? ' open' : '') +
            '><summary>分组与课程明细</summary>' +
            (c.parts.length
              ? '<p class="muted">' +
                c.parts
                  .map((p) => esc(p.label) + ' · ' + (p.earned ?? '—') + ' / ' + (p.required ?? '—') + ' 学分')
                  .join('<br>') +
                '</p>'
              : '') +
            c.items
              .map(
                (x) =>
                  '<div class="spread sm" style="margin-top:10px"><span class="fill">' +
                  esc(x.name) +
                  '<br><small class="muted">' +
                  esc(x.code) +
                  '</small></span><span class="muted">' +
                  { pending: '未完成', taking: '在修', earned: '已修', unknown: '待核对' }[x.state] +
                  '</span>' +
                  (groupMap.has(x.code)
                    ? btn('fromProgress', x.code, '看课', 'textbtn')
                    : '<span class="sm muted">' + unlisted + '</span>') +
                  '</div>',
              )
              .join('') +
            '</details>'
          : '') +
        '</div>'
      );
    })
    .join('');
  openSheet(
    'progress',
    '学业进度',
    (loading ? '正在核对本期课程' : stored || loadError ? '清单待核实' : '已核对本期清单') +
      ' · ' + clock(meta.plan.at) + ' 读取',
    note('缺口按要求学分减已获学分计算。在修课不提前计入，方向组和可替代课程请核对培养方案。') +
      '<div class="stack">' +
      items +
      '</div>',
  );
}
function whenHTML(s) {
  return s.times.length
    ? s.times
        .map(
          (t) =>
            '<div class="slot">' +
            icon('clock-3', 15) +
            '<div class="fill"><b>' +
            dayText(t) +
            '</b><small>' +
            esc(t[3] || '周次待定') +
            ' · ' +
            esc(t[4] || '地点待定') +
            '</small></div></div>',
        )
        .join('')
    : '<p class="sm muted" style="margin-top:10px">' +
        (s.unparsed ? '需核对 · ' + esc(s.raw) : '时间地点待定') +
        '</p>';
}
function classHTML(s) {
  const possible = picks().filter((x) => x.code === s.code),
    pos = possible.indexOf(s),
    conflicts = compare(s);
  const tags = uniq([
    onTerm() && plan.rec.has(s.id) && '推荐班',
    s.campus,
    s.nature,
    s.hours != null ? s.hours + ' 学时' : '',
    s.general,
    s.area,
    s.exam,
    s.tag,
    s.lang && s.lang !== '汉语' && s.lang,
  ]);
  return (
    '<div class="box classbox" id="class-' +
    esc(s.id) +
    '">' +
    '<div class="classID"><span class="no">' +
    esc(s.no || '—') +
    ' 班</span><b>' +
    esc(person(s)) +
    '</b>' +
    (pos >= 0 ? btn('remove', s.id, '移出预排', 'remove-wish', '取消预排 ' + s.no + ' 班，移出志愿 ' + (pos + 1)) : '') +
    '</div><div class="labels">' +
    tags.map((t) => badge(t, 'gray')).join('') +
    '</div>' +
    '<div class="times">' +
    whenHTML(s) +
    '</div>' +
    (s.dif ? note('教务与选课端排课不同。上方为教务课表，选课端为 ' + s.dif, true) : '') +
    (conflicts.length
      ? note(
          '与预排的「' + uniq(conflicts.map((x) => groupMap.get(x.code).name)).join('」「') + '」冲突',
          true,
        )
      : '') +
    (s.pre ? '<p class="desc">先修课程 · ' + esc(s.pre) + '</p>' : '') +
    (s.note ? '<p class="desc">' + esc(s.note) + '</p>' : '') +
    (s.restrictions?.length
      ? '<details><summary>选课限制 · ' +
        s.restrictions.length +
        ' 条</summary><p>' +
        s.restrictions
          .map(
            (r) =>
              esc(r.name) +
              ' · ' +
              esc(r.limitDesc || '未说明') +
              ' · ' +
              (r.limitType === '1' ? '允许' : '不允许'),
          )
          .join('<br>') +
        '</p></details>'
      : '') +
    '<div class="actions"><div class="cbox">' +
    countSpan(s, 'sheet') +
    '<div class="minor">正在读取人数</div>' +
    (onRound() && eligible.has(s.id)
      ? btn('refreshOne', s.id, icon('refresh-cw', 13) + '刷新人数', 'inline-refresh')
      : '') +
    '</div>' +
    (pos >= 0
      ? '<span class="wish-rank">' + icon('check', 15) + '志愿 ' + (pos + 1) + '</span>'
      : btn('pick', s.id, icon('plus', 16) + (possible.length ? '加志愿' : '预排'), 'primary', '加入预排 ' + s.no + ' 班')) +
    '</div></div>'
  );
}
let showAllSections = false;
function details(code, push = false, allClasses = false) {
  const g = groupMap.get(code);
  if (!g) return;
  const list = allClasses || !g.visible?.length ? g.sections : g.visible;
  showAllSections = allClasses;
  const fits = g.links.map((l) => l.group).filter(Boolean);
  let info = uniq([money(g.credit), g.hours != null ? g.hours + ' 学时' : null, g.dept]);
  let copy = '<div class="box"><div class="at">' + info.map((s) => badge(s, 'gray')).join('') + '</div>';
  if (onTerm()) {
    const needs = g.matches[0]?.group;
    if (needs)
      copy +=
        '<p class="desc blue" style="margin-top:9px">' +
        esc(needs.name) +
        '还差 ' +
        needs.missing +
        ' 学分 · 培养方案列出了本课</p>';
    else if (fits.length)
      copy +=
        '<p class="desc" style="margin-top:9px">' +
        esc(uniq(fits.map((x) => x.name)).join('、')) +
        ' · ' +
        (g.status === 'taking' ? '已选课' : g.status === 'earned' ? '已修读' : '需核对学分要求') +
        '</p>';
    else if (!groups().length)
      copy += '<p class="desc" style="margin-top:9px">' + esc(auditError || '正在读取学业进度…') + '</p>';
    else copy += '<p class="desc" style="margin-top:9px">培养方案明细中未匹配到本课，请核对认定规则。</p>';
    const match = g.matches[0];
    if (match) {
      const parts = uniq(match.path.filter((x) => x && x !== '培养方案分组' && !x.includes('培养方案')));
      if (parts.length > 1) copy += '<p class="desc sm">' + esc(parts.join(' › ')) + '</p>';
      if (match.suggest === state.term)
        copy += '<div class="labels">' + badge('该学期计划', 'green') + '</div>';
    }
  }
  copy += '<div id="courseBody"><p class="desc sm">读取课程资料中…</p></div></div>';
  if (!catalog()) {
    copy += title(
      '教学班 · ' + list.length,
      g.sections.length > list.length
        ? btn('allClasses', g.code, '全部 ' + g.sections.length + ' 个班', 'textbtn')
        : '<small class="muted">' +
            (onRound() && list.some((s) => eligible.has(s.id)) ? '第一轮预选' : '教务课表') +
            '</small>',
    );
    copy += '<div class="stack">' + list.map(classHTML).join('') + '</div>';
    copy +=
      '<p class="sm muted" style="margin:12px 4px 0">预排仅保存在本机，同一门最多 5 个志愿。选课结果以学校系统为准。</p>';
  }
  openSheet('details', g.name, g.code, copy, '', starBtn(g), push);
  detailCode = g.code;
  loadDetails(g, modalId);
}
async function loadDetails(g, turn) {
  try {
    const info = await ask('detail', { code: g.code });
    if (turn !== modalId) return;
    const d = info.record;
    if (!d) {
      $('courseBody').innerHTML = '<p class="desc">教务课程库未提供详细资料。</p>' + historyButton(g.code);
      return;
    }
    let block = '<p class="desc" style="margin-top:8px">' + esc(d[5] || '') + '</p>';
    const facts = uniq([d[6], d[7], d[8], d[12]]).join(' · ');
    if (facts) block += '<p class="desc">' + esc(facts) + '</p>';
    if (d[9]) block += '<p class="desc">先修 · ' + esc(d[9]) + '</p>';
    if (d[11] || d[13]) {
      const texts = info.body;
      if (texts)
        block +=
          '<details ' +
          (catalog() ? 'open' : '') +
          '><summary>' +
          (d[11] ? '课程简介与大纲' : '课程资料') +
          '</summary>' +
          texts
            .map((t, i) =>
              t
                ? '<p><b>' +
                  [
                    '课程简介',
                    '教学大纲',
                    '英文简介',
                    '教学目标',
                    '中文教材',
                    '外文教材',
                    '中文参考书',
                    '外文参考书',
                  ][i] +
                  '</b><br>' +
                  esc(t) +
                  '</p>'
                : '',
            )
            .join('') +
          '</details>';
    } else if (catalog()) block += '<p class="desc">课程库未提供文字大纲。</p>';
    if (turn !== modalId) return;
    block += historyButton(g.code);
    if (turn === modalId) {
      const container = $('courseBody');
      const y = panel.scrollTop,
        h = container.offsetHeight;
      container.innerHTML = block;
      if (turn === reopenDescription && container.querySelector('details'))
        container.querySelector('details').open = true;
      if (y > 95) panel.scrollTop = y + container.offsetHeight - h;
    }
  } catch {
    if (turn === modalId)
      $('courseBody').innerHTML = '<p class="desc">课程资料暂时无法打开。</p>' + historyButton(g.code);
  }
}
let planWeek = 0, selectedPlanSlot;
function planMeetings(list) {
  return list.flatMap((s) =>
    s.times.filter((t) => !planWeek || weekNums(t[3])?.has(planWeek)).map((t) => ({ s, t })),
  );
}
function showPlanSlot(key, push = true) {
  const [day, start, end] = key.split(':').map(Number);
  const classes = new Map(), weeks = new Map();
  let unknown = false;
  for (const { s, t } of planMeetings(primaryPicks())) {
    if (t[0] !== day || t[1] > start || t[2] < end) continue;
    if (!classes.has(s)) classes.set(s, []);
    classes.get(s).push([t[3] || '周次待定', t[4]].filter(Boolean).join(' · '));
    const dates = weekNums(t[3]);
    if (!dates || s.dif) unknown = true;
    for (const week of dates || []) {
      if (planWeek && week !== planWeek) continue;
      if (!weeks.has(week)) weeks.set(week, new Set());
      weeks.get(week).add(s.id);
    }
  }
  if (classes.size < 2) return false;
  const clashes = [...weeks.keys()].filter((w) => weeks.get(w).size > 1).sort((a, b) => a - b);
  let summary = '';
  if (clashes.length) {
    const first = clashes[0], last = clashes[clashes.length - 1];
    const range = first < last && last - first + 1 === clashes.length ? first + '–' + last : clashes.join('、');
    summary = note('第 ' + range + ' 周上课时间冲突。', true);
  } else if (!unknown) summary = note('这些课分周上课，时间没有重叠。');
  if (unknown) summary += note('部分周次待定或两端排课有差异，请核对教学班。', true);
  const rows = [...classes].map(([s, times]) => listItem(
    'planSection', s.id, groupMap.get(s.code).name + ' · ' + (s.no ? s.no + ' 班' : '班号待定'),
    person(s) + ' · ' + uniq(times).join('，') + (s.dif ? ' · 排课有差异' : ''),
  ));
  selectedPlanSlot = key;
  openSheet('planSlot', dayText([day, start, end]), classes.size + ' 门第一志愿',
    summary + '<div class="surface">' + rows.join('') + '</div>', '', '', push);
  return true;
}
function getWeekGrid(list) {
  const active = planMeetings(list);
  const end = Math.max(10, ...active.map((x) => x.t[2]));
  let body = '';
  for (let i = 1; i <= 7; i++)
    body += '<span class="day" style="grid-area:1 / ' + (i + 1) + '">周' + weekDay[i] + '</span>';
  for (let i = 1; i <= end; i++) {
    body += '<i class="period" style="grid-area:' + (i + 1) + ' / 1">' + i + '</i>';
    for (let d = 1; d <= 7; d++) {
      const here = active.filter(({ t }) => t[0] === d && t[1] <= i && t[2] >= i);
      const address = i + 1 + ' / ' + (d + 1);
      if (!here.length) {
        body += '<div class="cell" style="grid-area:' + address + '"></div>';
        continue;
      }
      if (here.every(({ t }) => t[1] < i) && !active.some(({ t }) => t[0] === d && t[2] === i - 1)) continue;
      const next = Math.min(
        ...here.map(({ t }) => t[2] + 1),
        ...active.filter(({ t }) => t[0] === d && t[1] > i).map(({ t }) => t[1]),
      );
      const overlap = here.some(({ s, t }) =>
        here.some(({ s: o, t: other }) => s.code !== o.code && weeksMeet(t[3], other[3], planWeek)),
      );
      const needsCheck = here.some(({ s, t }) => s.dif || !weekNums(t[3]));
      const names = uniq(here.map(({ s }) => s.code)).map((code) => groupMap.get(code).name);
      const cl = overlap ? 'conflict' : list.indexOf(here[0].s) % 2 === 1 ? 'alt' : '';
      const summary =
        names.length > 1
          ? (overlap ? '冲突 · ' : needsCheck ? '待核 · ' : '分周 · ') + names.length + ' 门'
          : names[0];
      body += btn(
        names.length > 1 ? 'planSlot' : 'planClass',
        names.length > 1 ? [d, i, next - 1].join(':') : here[0].s.code,
        esc(summary.length > 9 ? summary.slice(0, 8) + '…' : summary),
        'cell slotBtn ' + cl,
        (names.length > 1 ? summary + '，' : '') + names.join('、'),
        'style="grid-area:' + address + ' / span ' + (next - i) + ' / span 1"',
      );
    }
  }
  return '<div class="scrollX"><div class="planGrid">' + body + '</div></div>';
}
function showPlan() {
  const picked = picks(),
    primary = primaryPicks();
  const codes = uniq(picked.map((s) => s.code));
  const uncertain = primary.filter(vague);
  const max = Math.max(
    16,
    ...primary.flatMap((x) => x.times.flatMap((t) => Array.from(weekNums(t[3]) || []))),
  );
  if (planWeek > max) planWeek = 0;
  const conflict = primary.filter((s) => compare(s, planWeek).length);
  const weekLabel = planWeek ? '第 ' + planWeek + ' 周，' : '';
  const dropdown =
    '<select aria-label="预排周次" id="week"><option value="0">全部周次</option>' +
    Array.from(
      { length: max },
      (_, i) =>
        '<option value="' +
        (i + 1) +
        '" ' +
        (planWeek === i + 1 ? 'selected' : '') +
        '>第 ' +
        (i + 1) +
        ' 周</option>',
    ).join('') +
    '</select>';
  let body = '';
  const unlisted = chosen().length - picked.length;
  if (unlisted) body += note(
    loading ? '仍有 ' + unlisted + ' 个志愿在等待清单加载。'
      : '本次清单未找到 ' + unlisted + ' 个志愿。已保留本机记录，未计入课表和学分。', true);
  if (!picked.length)
    body += empty(unlisted ? '暂无可展示的志愿' : '预排课表还是空的', '打开课程，选一个教学班加入预排。', '继续找课', 'close');
  else {
    const notices = [];
    if (conflict.length)
      notices.push(weekLabel + conflict.length + ' 门时间冲突，点格子换班或在下方调序。');
    else if (planWeek && primary.some((s) => compare(s).length))
      notices.push(weekLabel + '已排时段未重叠，切回全部周次可看其他冲突。');
    if (uncertain.length)
      notices.push(uncertain.length + ' 门时间待定或排课有差异，冲突待核。');
    if (notices.length) body += note(notices.join(''), conflict.length || uncertain.length);
    body +=
      title('第一志愿', dropdown) +
      getWeekGrid(primary) +
      title('志愿顺序') +
      '<p class="sm muted plan-note">课表只排第一志愿，备选班不重复计学分。</p>' +
      '<div class="stack">' +
      codes
        .map((code) => {
          const g = groupMap.get(code),
            same = picked.filter((s) => s.code === code);
          return (
            '<div class="box"><div class="spread"><b>' +
            esc(g.name) +
            '</b>' +
            btn('planClass', code, '选班' + icon('chevron-right', 14), 'textbtn') +
            '</div>' +
            same
              .map(
                (s, i) =>
                  '<div class="spread" style="margin-top:10px"><div class="fill"><p class="sm"><b>' +
                  (i + 1) +
                  ' · ' +
                  esc(s.no) +
                  ' 班</b> ' +
                  esc(person(s)) +
                  '</p><p class="sm muted">' +
                  (s.times.map((t) => dayText(t) + ' ' + esc(t[3] || '周次待定')).join('、') || '时间待定') +
                  '</p>' +
                  (s.dif ? '<p class="sm warn">两端排课有差异</p>' : '') +
                  (compare(s, planWeek).length
                    ? '<p class="sm warn">与 ' +
                      esc(
                        compare(s, planWeek)
                          .map((x) => groupMap.get(x.code).name)
                          .join('、'),
                      ) +
                      ' 冲突</p>'
                    : '') +
                  '</div>' +
                  (i > 0 ? btn('up', s.id, icon('move-up', 18), 'ctrl', '上移志愿 ' + (i + 1) + '，' + s.no + ' 班') : '') +
                  btn('remove', s.id, '移出', 'remove-wish', '移出预排 ' + g.name + ' ' + s.no + ' 班') +
                  '</div>',
              )
              .join('') +
            '</div>'
          );
        })
        .join('') +
      '</div>';
  }
  openSheet(
    'plan',
    '预排课表',
    codes.length +
      ' 门 · ' +
      Number(sum(codes, (x) => +(groupMap.get(x).credit || 0)).toFixed(2)) +
      ' 学分 · ' +
      (localOK ? '仅本机预排' : '仅本次打开') + '，不向学校提交',
    body,
  );
}
function choose(id, remove) {
  if (!sections.has(id)) {
    tip('教学班清单已更新，请重新选择');
    return;
  }
  const list = chosen(),
    s = sections.get(id),
    pos = list.indexOf(id),
    n = picks().filter((o) => o.code === s.code).length;
  if (remove !== (pos >= 0)) return;
  if (pos === -1 && n >= 5) {
    tip('每门最多 5 个志愿，可在预排中调整');
    return;
  }
  if (pos !== -1) list.splice(pos, 1);
  else list.push(id);
  persist();
  head();
  render(true);
  if (dialogKind === 'plan') toggleUpdate('plan', showPlan);
  else {
    const prior = stack,
      scroll = panel.scrollTop,
      full = showAllSections;
    details(s.code, false, full);
    stack = prior;
    if (stack.length) restoreBack();
    panel.scrollTop = scroll;
    tip(
      pos !== -1
        ? '已移出本机预排'
        : compare(s).length
          ? '已预排，有时间冲突'
          : '已加入本机预排 · 志愿 ' + (n + 1),
    );
  }
}
function restoreBack() {
  if (!$('sheetTop').querySelector('[data-do=prev]'))
    $('sheetTop').insertAdjacentHTML(
      'afterbegin',
      btn('prev', '', icon('arrow-left', 19), 'round', '返回上一页'),
    );
}
// Reclaim a small screen for the list after the user scrolls past the first course.
$('roll').addEventListener(
  'scroll',
  () => {
    const roll = $('roll');
    if (roll.scrollTop < 8) $('app').classList.remove('scrolled');
    else if (roll.scrollTop > 120 && roll.scrollHeight - roll.clientHeight > 260)
      $('app').classList.add('scrolled');
  },
  { passive: true },
);
let keyTimer;
function closeSearch() {
  const refresh = !!(state.q || keyTimer || (catalog() && directorySearch));
  clearTimeout(keyTimer);
  keyTimer = null;
  $('query').blur();
  $('query').value = state.q = '';
  state.searching = false;
  compactControls();
  if (refresh) {
    if (catalog()) loadDirectory();
    else render();
  }
  $('findCourse').focus({ preventScroll: true });
}
$('query').addEventListener('input', (e) => {
  state.q = e.target.value;
  clearTimeout(keyTimer);
  if (catalog()) pendingDirectory++;
  keyTimer = setTimeout(() => {
    keyTimer = null;
    if (catalog()) loadDirectory();
    else render();
  }, catalog() ? 380 : 45);
});
$('query').addEventListener('keydown', (e) => {
  if (e.key === 'Escape' && !e.isComposing) {
    e.preventDefault();
    closeSearch();
    return;
  }
  if (e.key === 'Enter' && !e.isComposing) {
    e.target.blur();
    if (catalog()) loadDirectory();
  }
});
$('query').addEventListener('focus', () => {
  state.input = true;
  $('app').classList.add('compact');
});
$('query').addEventListener('blur', () => {
  state.input = false;
  setTimeout(compactControls, 180);
});
document.addEventListener('change', (e) => {
  if (e.target.id === 'department') {
    pendingFilter.dept = e.target.value;
    filterEstimate();
  }
  if (e.target.id === 'week') {
    planWeek = +e.target.value;
    toggleUpdate('plan', showPlan);
  }
});
modal.addEventListener('cancel', (e) => {
  e.preventDefault();
  if (stack.length) previous();
  else closeSheet();
});
modal.addEventListener('click', (e) => {
  if (e.target === modal) {
    const b = modal.getBoundingClientRect();
    if (e.clientY < b.top || e.clientX < b.left || e.clientX > b.right || e.clientY > b.bottom) closeSheet();
  }
});
let drag = null;
$('handle').onpointerdown = (e) => {
  drag = e.clientY;
  e.currentTarget.setPointerCapture(e.pointerId);
};
$('handle').onpointermove = (e) => {
  if (drag !== null) modal.style.transform = 'translateY(' + Math.max(0, e.clientY - drag) + 'px)';
};
$('handle').onpointerup = $('handle').onpointercancel = (e) => {
  modal.style.transform = '';
  if (drag !== null && e.clientY - drag > 70) closeSheet();
  drag = null;
};
document.addEventListener('visibilitychange', () => {
  if (!document.hidden) paintObserved();
});
document.addEventListener('click', async (e) => {
  const b = e.target.closest('button[data-do]');
  if (!b || b.disabled) return;
  const op = b.dataset.do,
    v = b.dataset.val || '';
  if (op.startsWith('set-')) {
    const k = op.slice(4);
    if (k === 'periods') {
      const chosen = new Set(pendingFilter.periods);
      if (!v) chosen.clear();
      else if (!chosen.delete(+v)) chosen.add(+v);
      pendingFilter.periods = [...chosen].sort((a, b) => a - b);
    } else {
      const value = ['day', 'period'].includes(k) ? Number(v) : ['free', 'unread'].includes(k) ? true : v;
      pendingFilter[k] = pendingFilter[k] === value ? initialFilter()[k] : value;
    }
    const pos = panel.scrollTop;
    filters(true);
    panel.scrollTop = pos;
    return;
  }
  switch (op) {
    case 'personalWeek':
      if (meta.personalWeek) postExit('personal-week');
      break;
    case 'exit':
      postExit();
      break;
    case 'directoryNext':
      if (!directoryBusy) loadDirectory(true);
      break;
    case 'loadHistory':
      loadHistory(v);
      break;
    case 'syncAll':
      closeSheet();
      reloadAll();
      break;
    case 'terms':
      if (!meta.terms.length) {
        tip('正在等待学期清单');
        break;
      }
      terms();
      break;
    case 'term':
      closeSheet();
      planWeek = 0;
      await changeTerm(v);
      break;
    case 'repeat':
      if (!meta.terms.length) reloadAll();
      else if (catalog()) loadDirectory();
      else await changeTerm(state.term, true);
      break;
    case 'reload':
      location.reload();
      break;
    case 'close':
      closeSheet();
      break;
    case 'prev':
      previous();
      break;
    case 'findCourse':
      state.searching = true;
      compactControls();
      $('query').focus();
      break;
    case 'clear':
      closeSearch();
      break;
    case 'reset':
      reset();
      break;
    case 'tab':
      if (v === 'need' && !groups().length) {
        tip(auditError || '正在读取学业进度');
        break;
      }
      if (v === 'rec' && (meta.recError || meta.recPending)) {
        tip(meta.recError ? '推荐课程暂时不可用，请稍后重新读取清单' : '正在读取推荐课程');
        break;
      }
      state.group = null;
      state.tab = v;
      render();
      $('tabs').querySelector('.on')?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
      break;
    case 'filter':
      filters();
      break;
    case 'wipe':
      pendingFilter = initialFilter();
      filters(true);
      break;
    case 'apply':
      state.filter = pendingFilter;
      closeSheet();
      render();
      break;
    case 'unfilter':
      if (v === 'historyCourse') state.historyCourse = null;
      else if (v === 'group') {
        state.group = null;
        state.tab = 'all';
      } else state.filter[v] = initialFilter()[v];
      render();
      break;
    case 'sort':
      sortSheet();
      break;
    case 'chooseSort':
      state.sort = v;
      closeSheet();
      render();
      break;
    case 'group':
      groupFilter(v);
      break;
    case 'progress':
      showProgress();
      break;
    case 'details':
      details(v);
      break;
    case 'allClasses': {
      const saved = stack;
      details(v, false, true);
      stack = saved;
      if (stack.length) restoreBack();
      break;
    }
    case 'planSlot':
      if (!showPlanSlot(v)) toggleUpdate('plan', showPlan);
      break;
    case 'planSection': {
      const s = sections.get(v);
      if (!s || !primaryPicks().includes(s)) {
        previous();
        tip('教学班清单已更新，请重新选择');
        break;
      }
      details(s.code, true, true);
      $('class-' + s.id)?.scrollIntoView({ block: 'start' });
      break;
    }
    case 'planClass':
    case 'fromProgress':
      details(v, true, true);
      break;
    case 'star': {
      const g = groupMap.get(v);
      if (!g) break;
      if (state.stars.has(v)) state.stars.delete(v);
      else state.stars.add(v);
      persist();
      renderControls();
      for (const el of document.querySelectorAll('[data-do=star]'))
        if (el.dataset.val === v) el.outerHTML = starBtn(g);
      if (state.tab === 'star') render(true);
      tip(state.stars.has(v) ? '已收藏 ' + g.name : '已取消收藏');
      break;
    }
    case 'more':
      showMore();
      break;
    case 'history': {
      const code = detailCode;
      closeSheet();
      await changeTerm(v, false, code);
      break;
    }
    case 'plan':
      showPlan();
      break;
    case 'pick':
    case 'remove':
      choose(v, op === 'remove');
      break;
    case 'up': {
      const ar = chosen(),
        i = ar.indexOf(v);
      if (i < 1 || !sections.has(v)) break;
      for (let j = i - 1; j >= 0; j--)
        if (sections.get(ar[j])?.code === sections.get(v).code) {
          [ar[j], ar[i]] = [ar[i], ar[j]];
          break;
        }
      persist();
      render(true);
      toggleUpdate('plan', showPlan);
      break;
    }
    case 'sync':
      syncSheet();
      break;
    case 'refresh':
      closeSheet();
      await refresh();
      break;
    case 'refreshOne':
      if (onRound() && eligible.has(v)) {
        if (inflight.has(v) || queue.some((x) => x.id === v)) {
          tip('该班人数正在更新');
          break;
        }
        fresh.set(v, { value: fresh.get(v)?.value, expire: 0 });
        queue.unshift({ id: v, gen: generation, force: true });
        pump();
        tip('正在刷新该班人数');
      }
      break;
  }
});
