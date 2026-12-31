'use strict';
// The viewer only talks to its host. No URLs, credentials, cookies or raw profile
// responses are accepted by this protocol. Every native instance owns one page.
const pending = new Map();
let serial = 0,
  started = false,
  leaving = false;
function sendMessage(body) {
  const wire = JSON.stringify(body);
  const host = window.webkit?.messageHandlers?.selection || window.CourseHost;
  if (!host) throw Error('Unavailable');
  host.postMessage(wire);
}
function ask(action, values = {}, ms = 45000) {
  return new Promise((resolve, reject) => {
    const tag = ++serial;
    const timer = setTimeout(() => {
      pending.delete(tag);
      reject(Error('Network'));
    }, ms);
    pending.set(tag, { resolve, reject, timer });
    try {
      sendMessage({ ...values, action, serial: tag });
    } catch (e) {
      pending.delete(tag);
      clearTimeout(timer);
      reject(e);
    }
  });
}
function accept(tag, reply) {
  const call = pending.get(tag);
  if (!call || leaving) return;
  pending.delete(tag);
  clearTimeout(call.timer);
  try {
    const result = typeof reply === 'string' ? JSON.parse(reply) : reply;
    if (result?.status === 'ok' && result.data != null) call.resolve(result.data);
    else call.reject(Error(result?.code || 'Parse'));
  } catch {
    call.reject(Error('Parse'));
  }
}
function postExit(destination) {
  if (leaving) return;
  sendMessage({ serial: ++serial, action: 'exit', destination });
  leaving = true;
}
function goBack() {
  if ($('sheet').open) {
    if (stack.length) previous();
    else closeSheet();
    return true;
  }
  if (document.activeElement === $('query')) {
    $('query').blur();
    return true;
  }
  if (state.searching) {
    closeSearch();
    return true;
  }
  if (state.historyCourse) {
    state.historyCourse = null;
    render();
    return true;
  }
  return false;
}
function explain(e) {
  switch (e?.message) {
    case 'Unsupported':
      return '目前仅支持本科教务。';
    case 'IdentityConflict':
    case 'IdentityMissing':
      return '教务身份不匹配，请重新登录。';
    case 'MfaRequired':
    case 'CaptchaRequired':
    case 'IdentityRequired':
      return '学校要求验证，请重新读取并完成验证。';
    case 'SessionExpired':
    case 'Superseded':
    case 'CredentialsRequired':
      return '登录状态已变，请重新进入选课。';
    case 'Network':
    case 'EntryUnavailable':
    case 'Http':
      return '学校服务暂时连不上，请检查网络后重试。';
    default:
      return '教务数据不完整，请稍后重试。';
  }
}
function placeholders() {
  return '<div aria-label="正在加载课程" class="placeholder surface"></div>'.repeat(3);
}
// Every save replaces all terms. Only a successful read makes that safe. A
// failed write can be retried on the next edit, a failed read cannot.
let wishesRestored = false;
let pendingSave = Promise.resolve();
const temporaryWishes = '预排和收藏暂时只能在本次打开时保留。';
function persist() {
  if (!wishesRestored) {
    localOK = false;
    // Show the warning after the edit's synchronous confirmation.
    pendingSave = Promise.resolve().then(() => tip(temporaryWishes));
    return;
  }
  const value = JSON.stringify({ stars: [...state.stars], plans: state.plans });
  pendingSave = pendingSave
    .then(() => ask('save', { key: 'wishes', value }))
    .then(() => {
      localOK = true;
    })
    .catch(() => {
      localOK = false;
      tip('本次修改暂时无法保存到设备');
    });
}
async function restore() {
  wishesRestored = false;
  try {
    const saved = await ask('read', { key: 'wishes' }, 8000);
    // Both hosts return an explicit empty string for a missing file.
    if (typeof saved.value !== 'string') throw Error('Storage');
    if (saved.value !== '') {
      const old = JSON.parse(saved.value);
      const valid = (ids, max) => Array.isArray(ids) &&
        ids.every((id) => typeof id === 'string' && id.length > 0 && id.length <= max);
      if (!valid(old?.stars, 64) || !old.plans || typeof old.plans !== 'object' || Array.isArray(old.plans))
        throw Error('Storage');
      const plans = {};
      for (const [term, ids] of Object.entries(old.plans)) {
        if (!valid(ids, 128)) throw Error('Storage');
        if (term === 'catalog' && !ids.length) continue; // Created by begin() when browsing the catalog.
        if (!/^\d{4}-\d{4}-\d{1,2}$/.test(term)) throw Error('Storage');
        plans[term] = uniq(ids);
      }
      state.stars = new Set(old.stars);
      state.plans = plans;
    }
    wishesRestored = true;
    localOK = true;
  } catch {
    localOK = false;
  }
}
let cacheStamp = 0,
  cacheUnavailable = false;
async function cachedRoster() {
  if (typeof DecompressionStream === 'undefined') return null;
  try {
    const { value } = await ask('read', { key: 'roster' }, 8000);
    if (!value) return null;
    const bytes = Uint8Array.from(atob(value), (c) => c.charCodeAt(0));
    const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'));
    const doc = await new Response(stream).json();
    if (
      doc.rev !== 1 ||
      !Array.isArray(doc.terms) ||
      !Array.isArray(doc.items) ||
      !doc.items.length ||
      !doc.terms.some((t) => t.term === doc.term) ||
      doc.items.length > 30000 ||
      Date.now() - doc.stamp > 45 * 86400000
    )
      return null;
    return doc;
  } catch {
    cacheUnavailable = true;
    return null;
  }
}
async function saveRoster(rows, seq) {
  if (typeof CompressionStream === 'undefined') {
    cacheUnavailable = true;
    return;
  }
  const stamp = Date.now();
  cacheStamp = stamp;
  try {
    // Personal requirements and recommendations remain in session memory.
    const compact = JSON.stringify({
      rev: 1,
      stamp,
      term: state.term,
      terms: meta.terms,
      items: rows,
      at: meta.at,
    });
    const compressed = new Blob([compact]).stream().pipeThrough(new CompressionStream('gzip'));
    const bytes = new Uint8Array(await new Response(compressed).arrayBuffer());
    let text = '';
    for (let i = 0; i < bytes.length; i += 16384)
      text += String.fromCharCode(...bytes.subarray(i, i + 16384));
    if (stamp !== cacheStamp || seq !== state.seq) return;
    const value = btoa(text);
    if (value.length > 1500000) throw Error('Storage');
    await ask('save', { key: 'roster', value });
    cacheUnavailable = false;
  } catch {
    cacheUnavailable = true;
  }
}
const eligible = new Set();
let loading = true,
  auditError = '',
  loadError = '',
  notice = '',
  stored = false;
let directoryMore = false,
  directoryBusy = false,
  directoryPage = 0,
  directoryTotal = 0;
let wave = 0,
  directorySearch = '',
  lastRefresh = 0;
const historyMemo = new Map();
function stage(text = '', warn = false) {
  const bar = $('stage');
  bar.hidden = !text;
  bar.textContent = text;
  bar.classList.toggle('warn', warn);
}
function enabled(flag) {
  $('controls').inert = !flag;
  $('planBtn').disabled = !flag;
  $('sort').disabled = !flag;
  $('app').setAttribute('aria-busy', String(!flag));
}
function showFailure(e) {
  loading = false;
  loadError = explain(e);
  refreshProgress();
  if (all.length) {
    stage('保留上次清单 · ' + loadError, true);
    return;
  }
  stage();
  $('found').textContent = '暂时无法读取';
  $('items').innerHTML = empty('课程暂时无法读取', loadError, '重新读取', 'repeat');
  $('after').textContent = '';
  $('app').setAttribute('aria-busy', 'false');
}
function begin(term, keep = false, historyCourse = null) {
  const seq = ++state.seq;
  if (term !== state.term) planWeek = 0;
  state.term = term;
  state.plans[term] ??= [];
  ++generation;
  ++pendingDirectory;
  loading = true;
  loadError = '';
  directoryMore = false;
  directoryBusy = false;
  queue.length = 0;
  eligible.clear();
  if (!keep) {
    reset(false);
    state.historyCourse = historyCourse;
    state.sort = onTerm() ? 'fit' : 'base';
    groupMap = new Map();
    sections = new Map();
    all = [];
    result = [];
    snapshots = null;
    stored = false;
    observed.clear();
    observer.disconnect();
    pager.disconnect();
    $('roll').scrollTop = 0;
    $('items').innerHTML = placeholders();
    $('after').textContent = '';
    $('found').textContent = '正在加载…';
    renderControls();
    auditPanel();
  }
  head();
  refreshProgress();
  enabled(keep || catalog());
  stage(keep ? '正在更新，当前清单仍可使用' : '');
  return seq;
}
function fillRoster(rows, keep, stamp) {
  const courses = new Map(),
    classes = new Map(),
    school = Object.create(null);
  for (const item of rows) {
    const { code, name, dept, credit, hours, chosen, ...s } = item;
    s.code = code;
    if (!courses.has(code)) courses.set(code, { code, name, dept, credit, hours, sections: [] });
    const g = courses.get(code);
    if (hours !== g.hours) g.hours = null;
    s.hours = hours;
    g.sections.push(s);
    classes.set(s.id, s);
    if (chosen != null) school[s.id] = [null, chosen, s.cap, stamp, 'jwxt'];
  }
  sections = classes;
  all = [...courses.values()].map((g) => {
    if (g.hours != null) for (const s of g.sections) delete s.hours;
    return enrich(g, plan);
  });
  groupMap = courses;
  if (state.historyCourse && courses.has(state.historyCourse.code))
    state.historyCourse.name = courses.get(state.historyCourse.code).name;
  const info = source();
  if (info) {
    info.n = all.length;
    info.m = classes.size;
  }
  snapshots = school;
  meta.at = stamp;
  render(keep);
  refreshProgress();
  head();
  enabled(true);
  if (all.length && !performance.getEntriesByName('first-courses').length) performance.mark('first-courses');
}
function updatePlan() {
  plan = makePlan(meta.plan);
  if (state.group) state.group = groups().find((c) => c.name === state.group.name) || null;
  if (all.length && !catalog()) {
    for (const g of all) enrich(g, plan);
    render(true);
  }
  if (onTerm()) {
    auditPanel();
    refreshProgress();
    if (dialogKind === 'details' && groupMap.has(detailCode)) updateSheet();
  }
}
function updateSheet() {
  if (dialogKind === 'plan') toggleUpdate('plan', showPlan);
  if (dialogKind !== 'details') return;
  if (!groupMap.has(detailCode)) {
    closeSheet();
    tip('本次清单未返回这门课，请重新核对。');
    return;
  }
  const oldStack = stack;
  const open = $('courseBody')?.querySelector('details')?.open;
  toggleUpdate('details', () => details(detailCode, false, showAllSections));
  stack = oldStack;
  if (stack.length) restoreBack();
  if (open) reopenDescription = modalId;
}
let reopenDescription = 0;
function mergeRows(schedule, offered, complete) {
  const rows = [];
  const ids = complete ? offered.keys() : new Set([...schedule.keys(), ...offered.keys()]);
  for (const id of ids) {
    const a = schedule.get(id),
      b = offered.get(id);
    if (!a || !b) {
      rows.push(a || b);
      continue;
    }
    if (a.code !== b.code || a.name !== b.name) {
      rows.push({ ...b, dif: '课程号或课名已变更，请核对学校信息' });
      continue;
    }
    const row = { ...b, ...a };
    if ((a.raw || '') !== (b.raw || '')) row.dif = b.raw || '时间地点待定';
    rows.push(row);
  }
  return rows;
}
async function streamTerm(kind, term, seq, force, out, notify) {
  let total = null;
  for (let page = 1; page <= 100; page++) {
    const data = await ask(kind, { term, page, force });
    if (seq !== state.seq) return;
    if (
      data.term !== term ||
      data.page !== page ||
      !Array.isArray(data.items) ||
      !Number.isSafeInteger(data.total) ||
      (total != null && total !== data.total)
    )
      throw Error('Parse');
    total = data.total;
    for (const row of data.items) {
      if (!row.id || !row.code || out.has(row.id)) throw Error('Parse');
      out.set(row.id, row);
      if (kind === 'elective') eligible.add(row.id);
    }
    if (out.size > total) throw Error('Parse');
    notify(data, out.size === total);
    if (out.size === total) return;
    if (!data.items.length) throw Error('Parse');
  }
  throw Error('Parse');
}
async function changeTerm(term, force = false, jump = '', reuse = false) {
  if (!term) return reloadAll();
  if (term !== 'catalog' && !meta.terms.some((x) => x.term === term)) return;
  const keep = !!(reuse && state.term === term && all.length);
  // Scope history by the exact course before the first page arrives. Its
  // display name may have changed, and different courses can share a name.
  const from = jump && groupMap.get(jump);
  const seq = begin(term, keep, from ? { code: jump, name: from.name } : null);
  if (catalog()) {
    await loadDirectory();
    return;
  }
  const a = new Map(),
    b = new Map();
  const active = onRound();
  let dataAt = '',
    max = 0,
    painted = keep,
    complete = false,
    lastSize = 0,
    repaint;
  const notify = (d, done) => {
    dataAt = d.at;
    max = Math.max(max, d.total);
    const n = Math.max(a.size, b.size);
    if (!keep && n && !painted) {
      fillRoster(mergeRows(a, b, false), false, dataAt);
      lastSize = n;
      painted = true;
    } else if (n && ((!keep && n > lastSize) || done)) {
      // One complete list is usable even if the other endpoint stalls. Coalesce
      // nearly simultaneous pages and preserve any text, filters and scroll.
      clearTimeout(repaint);
      repaint = setTimeout(() => {
        if (seq !== state.seq || !loading) return;
        const rows = mergeRows(a, b, complete);
        if (!rows.length || (keep && !complete && rows.length < sections.size)) return;
        fillRoster(rows, true, dataAt);
        lastSize = n;
        if (dialogKind === 'plan') updateSheet();
      }, 120);
    }
    if (active) paintObserved();
    if (n < max) stage((keep ? '更新中 · ' : '正在加载 · ') + number(n) + ' / ' + number(max) + ' 个教学班');
    else stage(keep ? '正在核对清单' : '正在核对排课');
  };
  const published = streamTerm('timetable', term, seq, force, a, notify);
  const round = active
    ? streamTerm('elective', term, seq, force, b, (d, done) => {
        complete = done;
        notify(d, done);
      })
    : Promise.resolve();
  const [pa, pb] = await Promise.allSettled([published, round]);
  clearTimeout(repaint);
  if (seq !== state.seq) return;
  loading = false;
  const hasA = pa.status === 'fulfilled';
  const hasB = active && pb.status === 'fulfilled' && complete;
  if (!hasA && !hasB) {
    if (!keep) {
      groupMap = new Map();
      sections = new Map();
      all = [];
      result = [];
      enabled(false);
    }
    showFailure(pa.reason);
    return;
  }
  const rows = mergeRows(hasA ? a : new Map(), pb.status === 'fulfilled' ? b : new Map(), hasB);
  stored = false;
  if (!hasA) notice = '教务排课暂不可用，现显示选课系统的清单';
  else if (active && !hasB) notice = '选课清单暂不可用，现显示教务课表';
  else if (hasB && (a.size !== b.size || [...b.keys()].some((id) => !a.has(id))))
    notice = '两端教学班有变动，按选课端显示';
  else notice = meta.windowNotice;
  if (!rows.length && keep) {
    stored = true;
    stage('该学期未返回教学班，已保留上次清单', true);
    refreshProgress();
    return;
  }
  fillRoster(rows, painted, dataAt);
  stage(notice, !!notice);
  updateSheet();
  if (onTerm() && rows.length && (hasB || (!active && hasA) || !keep)) saveRoster(rows, seq);
  if (jump && state.historyCourse?.code === jump && result.length && !modal.open && !state.input && !state.q)
    details(jump);
}

async function loadDirectory(more = false) {
  const token = ++pendingDirectory;
  clearTimeout(keyTimer);
  keyTimer = null;
  const q = state.q.trim();
  if (!catalog() || q.length > 96) {
    stage('请缩短搜索词后再试', true);
    return;
  }
  // A tap during the search debounce must not fetch the old query's next page.
  if (more && q !== directorySearch) more = false;
  loadError = '';
  if (!more) {
    directoryPage = 0;
    directoryTotal = 0;
    all = [];
    groupMap = new Map();
    directorySearch = q;
    directoryMore = false;
  }
  directoryBusy = true;
  loading = true;
  stage('正在查询教务课程库…');
  render(more);
  enabled(true);
  try {
    const page = directoryPage + 1;
    const reply = await ask('directory', { page, q: directorySearch });
    if (token !== pendingDirectory || !catalog()) return;
    if (
      page !== reply.page ||
      !Array.isArray(reply.items) ||
      !Number.isSafeInteger(reply.total) ||
      (more && reply.total !== directoryTotal)
    )
      throw Error('Parse');
    const addition = reply.items.map((r) =>
      enrich(
        {
          code: r[0],
          name: r[1],
          dept: r[2],
          credit: r[3],
          hours: r[4],
          en: r[5],
          lang: r[6],
          exam: r[7],
          tags: r[8],
          flag: r[10],
          content: r[11],
          sections: [],
        },
        plan,
      ),
    );
    if (addition.some((g) => groupMap.has(g.code))) throw Error('Parse');
    for (const g of addition) groupMap.set(g.code, g);
    all.push(...addition);
    directoryPage = page;
    directoryTotal = reply.total;
    directoryMore = all.length < directoryTotal;
    directoryBusy = loading = false;
    stage(
      directoryMore
        ? '已读 ' + number(all.length) + ' / ' + number(directoryTotal) + ' 门 · 筛选当前已读课程'
        : '',
    );
    render(more);
  } catch (e) {
    if (token !== pendingDirectory) return;
    directoryBusy = loading = false;
    if (!all.length) showFailure(e);
    else {
      stage('本页未读完，可继续重试', true);
      render(true);
    }
  }
}
function historyButton(code) {
  return (
    '<div id="historyPanel">' +
    btn('loadHistory', code, icon('history', 15) + '历年开课' + icon('chevron-down', 15), 'textbtn') +
    '</div>'
  );
}
async function loadHistory(code) {
  const turn = modalId;
  const div = $('historyPanel');
  if (!div || code !== detailCode) return;
  div.textContent = '查询开课学期…';
  const end = meta.terms[0].term;
  let rows = historyMemo.get(code);
  try {
    if (!rows) {
      rows = new Map();
      let count = 0;
      const seen = new Set();
      for (let page = 1; page <= 100; page++) {
        const r = await ask('history', { term: end, code, page });
        if (turn !== modalId) return;
        for (const [t, id] of r.items) {
          if (seen.has(t + '/' + id)) throw Error('Parse');
          seen.add(t + '/' + id);
          rows.set(t, (rows.get(t) || 0) + 1);
          count++;
        }
        if (count === r.total) break;
        if (!r.items.length || count > r.total || page === 100) throw Error('Parse');
      }
      if (historyMemo.size >= 64) historyMemo.delete(historyMemo.keys().next().value);
      historyMemo.set(code, rows);
    }
    if (turn !== modalId) return;
    div.innerHTML = rows.size
      ? '<details open><summary>历年开课 · ' +
        rows.size +
        ' 个学期</summary>' +
        meta.terms
          .filter((v) => rows.has(v.term))
          .map((v) => listItem('history', v.term, v.name, rows.get(v.term) + ' 个教学班'))
          .join('') +
        '</details>'
      : '<p class="desc">截至所查学期，教务端未返回开课记录。</p>';
  } catch {
    if (turn === modalId) div.innerHTML = btn('loadHistory', code, '历年记录读取失败，点此重试', 'textbtn');
  }
}
function syncSheet() {
  const updates = onRound();
  const msg = meta.at ? '清单时间 ' + clock(meta.at) : '尚未加载清单';
  let body =
    note((stored ? '上次保存的清单。' : '') + '人数只更新当前可见的教学班。人数不可用时，仍可查课和预排。') +
    '<div class="box notes"><b>数据来源</b><p>预选按志愿抽签，一志愿人数可以超过容量。教务已选来自全校课表，不代表本轮志愿数。缺失的数字显示为「—」。</p>' +
    '<p>「还缺的」按本人培养方案匹配，不提前计入在修课。方向、替代认定、选课限制和最终结果以学校为准。</p>' +
    '<p>预排和收藏保存在本机。预排只检查加入的第一志愿，不包含其他已选课程和考试。学校志愿不会改变。</p></div>';
  if (meta.windowNotice) body += note(meta.windowNotice, true);
  if (auditError) body += note(auditError, true);
  if (meta.recError) body += note('推荐课程暂时不可用，仍可按学业进度筛选。', true);
  if (cacheUnavailable) body += note('当前设备无法缓存清单，下次进入将重新读取。', true);
  if (!localOK) body += note(temporaryWishes, true);
  openSheet(
    'sync',
    '数据与刷新',
    msg,
    body,
    '<div class="actions">' +
      btn('syncAll', '', '重新读取清单', updates ? 'secondary' : 'primary') +
      (updates ? btn('refresh', '', '刷新可见人数', 'primary') : '') +
      '</div>',
  );
}
function refresh() {
  if (!onRound()) return;
  for (const x of observed) {
    const id = x.dataset.count;
    if (!eligible.has(id)) continue;
    fresh.set(id, { value: fresh.get(id)?.value, expire: 0 });
    if (!queue.some((q) => q.id === id) && !inflight.has(id))
      queue.push({ id, gen: generation, force: true });
  }
  paintObserved();
  pump();
  tip('正在更新可见班次的人数');
}
function refreshTermLabels() {
  head();
  if (dialogKind === 'terms') toggleUpdate('terms', terms);
}
// Only the academic service can confirm the teaching term. A delayed calendar
// reply may update labels but must not change the user's selected list.
function teachingTerm(tag, code) {
  if (leaving || tag !== meta.termRequest || !/^\d{4}-\d{4}-\d{1,2}$/.test(code)) return;
  meta.teachingTerm = code;
  refreshTermLabels();
}
async function boot(force = false) {
  const round = ++wave;
  const seq = state.seq;
  const oldTerm = state.term;
  let hasPlan = false;
  const roster = ask('terms', { force }, 190000);
  meta.termRequest = serial;
  meta.teachingTerm = null;
  // Opening the academic app establishes CAS and may require an interactive
  // verification. Only start the noninteractive reads after that step.
  const windowRequest = roster.then(() => ask('window', { force })).catch(() => null);
  const progress = roster.then(() => ask('progress', { force }))
    .then((data) => {
      if (round !== wave) return;
      meta.plan.groups = data.groups;
      meta.plan.at = data.at;
      hasPlan = true;
      auditError = data.groups?.length ? '' : '未查到当前培养方案。';
      updatePlan();
    })
    .catch(() => {
      if (round === wave) {
        auditError = '学业进度暂时无法读取，可点击右上角重新读取清单。';
        if (onTerm()) auditPanel();
      }
    });
  try {
    const response = await roster;
    if (round !== wave) return;
    if (!response.terms?.length) throw Error('Parse');
    meta.terms = response.terms;
    const w = await Promise.race([windowRequest, later(2300).then(() => null)]);
    if (round !== wave) return;
    const activate = (v) => {
      const found = v?.term && meta.terms.some((t) => t.term === v.term);
      const oldNotice = meta.windowNotice;
      meta.active = !!(v?.active && found && !v.needsConfirmation);
      meta.roundTerm = found && (meta.active || v.needsConfirmation) ? v.term : null;
      // If neither service identifies a term, preview the last list or the first
      // directory entry without presenting either as the current teaching term.
      meta.focusTerm = meta.roundTerm ||
        [meta.teachingTerm, oldTerm].find((code) => meta.terms.some((t) => t.term === code)) ||
        meta.terms[0].term;
      meta.windowNotice = meta.active
        ? ''
        : v?.needsConfirmation
          ? '请在学校选课系统确认本轮须知。现在可查课和本机预排。'
          : v?.active
            ? '本轮选课学期尚未列入全校课表，可先查看已发布的排课。'
            : v
              ? '暂无开放的第一轮预选，可查课和本机预排。'
              : '选课轮次未核实，可查课和本机预排。';
      if (oldNotice && $('stage').textContent === oldNotice) stage(meta.windowNotice, !!meta.windowNotice);
      refreshTermLabels();
      meta.recError = false;
      meta.recPending = meta.active;
      meta.plan.recommended = [];
      if (!meta.active && state.tab === 'rec') state.tab = 'all';
      if (meta.active)
        ask('recommended', { term: meta.roundTerm, force })
          .then((r) => {
            if (round !== wave) return;
            meta.recPending = false;
            meta.plan.recommended = r.ids || [];
            updatePlan();
          })
          .catch(() => {
            if (round !== wave) return;
            meta.recPending = false;
            meta.recError = true;
            if (state.tab === 'rec') state.tab = 'all';
            updatePlan();
          });
    };
    activate(w);
    let target = force && oldTerm && !stored ? oldTerm : meta.focusTerm;
    if (target !== 'catalog' && !meta.terms.some((t) => t.term === target)) target = meta.focusTerm;
    if (state.seq !== seq) return;
    const initial = changeTerm(target, force, '', state.term === target);
    const currentSeq = state.seq;
    if (!w)
      windowRequest.then((late) => {
        if (!late || round !== wave) return;
        const follow = state.seq === currentSeq && !force && onTerm() && !state.q && !modal.open &&
          state.tab === 'all' && $('applied').hidden && !chosen().length;
        activate(late);
        if (meta.active && (follow || onTerm())) changeTerm(meta.roundTerm, false, '', onTerm());
        else {
          head();
          renderControls();
          auditPanel();
        }
      });
    await initial;
    await progress;
    if (state.seq === currentSeq && !hasPlan && auditError) auditPanel();
  } catch (e) {
    if (round !== wave || seq !== state.seq) return;
    if (all.length) stored = true;
    showFailure(e);
  }
}
function reloadAll() {
  if (Date.now() - lastRefresh < 6000) {
    tip('刚刚发起过刷新，请稍候');
    return;
  }
  lastRefresh = Date.now();
  historyMemo.clear();
  fresh.clear();
  stage('正在重新读取课程清单…');
  boot(true);
}
async function start(config = {}) {
  if (started) return false;
  started = true;
  dictionary = Object.create(null);
  for (let i = 0; i < readings.length; i++)
    if (readings[i]) dictionary[String.fromCharCode(i + 0x3400)] = readings[i];
  meta = {
    personalWeek: config.personalWeek === true,
    focusTerm: null,
    teachingTerm: null,
    roundTerm: null,
    active: false,
    terms: [],
    plan: { groups: [], recommended: [], at: '' },
    at: '',
    windowNotice: '',
  };
  sections = new Map();
  groupMap = new Map();
  plan = makePlan(meta.plan);
  head();
  enabled(false);
  $('bar').inert = false;
  $('items').innerHTML = placeholders();
  if (config.postgraduate) {
    showFailure(Error('Unsupported'));
    return true;
  }
  const [, saved] = await Promise.all([restore(), cachedRoster()]);
  if (saved) {
    meta.focusTerm = saved.term;
    meta.terms = saved.terms;
    begin(saved.term);
    stored = true;
    fillRoster(saved.items, false, saved.at);
    stage('本机快照 · 正在核对教学学期和选课轮次');
  }
  boot();
  return true;
}
window.selectionHost = Object.freeze({ start, accept, teachingTerm, back: goBack });
