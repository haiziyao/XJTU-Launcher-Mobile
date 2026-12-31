// Offline only. Use the same Chrome and playwright-core setup as test-reader.cjs.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const path = require('node:path');
const { gunzipSync } = require('node:zlib');
const root = path.join(__dirname, '../app/src/main/assets/selection');
const origin = 'https://selection.launcher.invalid/';
const term = '2026-2027-2';
const oldTerm = '2026-2027-1';
const at = '2026-12-28T12:00:00+08:00';
const terms = [{ term, name: '第二学期' }, { term: oldTerm, name: '第一学期' }];
const store = new Map();
const failures = [];

function deferred() {
  let finish;
  return { promise: new Promise((resolve) => { finish = resolve; }), finish };
}

const network = {
  id: 'DEMO01-1', code: 'DEMO01', name: '计算机网络', no: '01', teacher: '示例教师',
  credit: 3, hours: 48, dept: '计算机学院', cap: 80, campus: '兴庆校区',
  times: [[1, 3, 4, '1-16周', '示例楼'], [3, 11, 11, '1-8周', '示例楼乙']],
};
const courses = [network, { ...network, id: 'DEMO02-1', code: 'DEMO02', name: '数据结构' }];
const groups = [{
  title: '专业核心课程', category: '专业核心课程', required: 10, earned: 7, taking: 0, met: false,
  courses: courses.map((item, i) => ({
    code: item.code, name: item.name, credit: item.credit, state: i === 0 ? 'pending' : 'earned',
  })),
}];

async function open(browser, {
  offline = false, account = 'one', historyName = '', failNextPage = false, planRoster,
} = {}) {
  const page = await browser.newPage({ viewport: { width: 375, height: 667 }, hasTouch: true });
  page.setDefaultTimeout(6000);
  page.on('pageerror', (e) => failures.push(e.message));
  page.on('console', (msg) => { if (msg.type() === 'error') failures.push(msg.text()); });
  await page.route('**/*', (route) => {
    const url = route.request().url();
    const name = url.slice(origin.length);
    if (!url.startsWith(origin) || !/^[a-zA-Z0-9_]+\.(html|js|png|css)$/.test(name)) {
      failures.push('Unexpected request');
      return route.abort();
    }
    return route.fulfill({ path: path.join(root, name) });
  });

  const counts = deferred(), lastTimetable = deferred(), lastElective = deferred();
  const asked = [], directoryPages = [];
  const roster = historyName ? courses.map((row) => ({ ...row, name: historyName })) : courses;
  let authenticated = false;
  async function dispatch(r) {
    const slot = account + '/' + r.key;
    if (r.action === 'save') { store.set(slot, r.value); return {}; }
    if (r.action === 'read') return { value: store.get(slot) || '' };
    if (offline) return null;
    if (r.action !== 'terms' && !authenticated) failures.push('Read before authentication');
    switch (r.action) {
      case 'terms':
        await new Promise((resolve) => setTimeout(resolve, 30));
        authenticated = true;
        return { terms, at };
      case 'window': return { term, active: true };
      case 'progress': return { groups, at };
      case 'recommended': return { ids: [network.id] };
      case 'timetable':
      case 'elective':
        if (r.term === oldTerm) return { term: oldTerm, items: [courses[1]], page: 1, total: 1, at };
        if (planRoster) return { term, items: planRoster, total: planRoster.length, page: 1, at };
        if (r.page === 2) await (r.action === 'timetable' ? lastTimetable : lastElective).promise;
        return { term, items: [roster[r.page - 1]], total: 2, page: r.page, at };
      case 'directory': {
        directoryPages.push(r.page);
        if (failNextPage && r.page === 2) {
          failNextPage = false;
          return null;
        }
        const course = courses[2 - r.page];
        return { page: r.page, total: 2, items: [[course.code, course.name, course.dept, course.credit]] };
      }
      case 'history':
        return { items: [[term, network.id]], total: 1 };
      case 'count':
        asked.push(r.id);
        await counts.promise;
        return { id: r.id, values: [87, 0, 80, at] };
      case 'detail':
        return { record: [r.code, '课程', '', 3, 48, '<img onerror="window.leak=1">'], body: [] };
      default: failures.push('Unexpected action ' + r.action); return null;
    }
  }
  await page.exposeFunction('sendToNative', async (wire) => {
    const data = await dispatch(JSON.parse(wire));
    return data ? { status: 'ok', data } : { status: 'error', code: 'Network' };
  });
  await page.addInitScript(() => {
    window.CourseHost = { postMessage(wire) {
      window.sendToNative(wire).then((reply) => {
        const { serial, action } = JSON.parse(wire);
        window.selectionHost.accept(serial, JSON.stringify(reply));
        if (action === 'terms' && reply.status === 'ok') window.selectionHost.teachingTerm(serial, '2026-2027-1');
      });
    } };
  });
  await page.goto(origin + 'index.html');
  await page.evaluate(() => window.selectionHost.start({}));
  const tap = async (name, value) => {
    const selector = '[data-do="' + name + '"]' + (value ? '[data-val="' + value + '"]' : '');
    await page.locator(selector).first().click();
  };
  return { page, tap, asked, counts, lastTimetable, lastElective, directoryPages };
}

async function progressDuringRead(browser) {
  const { page, tap, lastTimetable, lastElective, counts } = await open(browser, { account: 'progress' });
  await page.waitForSelector('article.course');
  await tap('progress');
  await page.locator('#sheetBody summary').first().click();
  const progress = page.locator('#sheetBody details[open]');
  assert.match(await progress.innerText(), /数据结构/);
  assert.match(await progress.innerText(), /待读取/);
  assert.doesNotMatch(await progress.innerText(), /未开/);
  assert.equal(await progress.locator('[data-do="fromProgress"]').count(), 1);
  // The second page should be usable while the other school endpoint is still pending.
  lastElective.finish();
  await progress.locator('[data-do="fromProgress"][data-val="DEMO02"]').waitFor();
  assert(await page.evaluate(() => loading));
  lastTimetable.finish();
  counts.finish();
  await page.waitForFunction(() => !loading);
  assert.equal(await progress.locator('[data-do="fromProgress"]').count(), 2);
  await tap('fromProgress', courses[1].code);
  assert.equal(await page.locator('#dialogTitle').innerText(), courses[1].name);
  await tap('prev');
  assert.equal(await progress.locator('[data-do="fromProgress"]').count(), 2);
  await page.close();
}

async function catalogAndHistory(browser) {
  const historyName = '计算机网络与分布式系统原理及工程实践（全英文授课与综合实验）';
  const { page, tap, lastTimetable, lastElective, counts, directoryPages } =
    await open(browser, { account: 'catalog', historyName, failNextPage: true });
  await page.setViewportSize({ width: 320, height: 568 });
  lastTimetable.finish();
  lastElective.finish();
  counts.finish();
  await page.waitForSelector('article.course');
  await tap('star', network.code);
  await tap('terms');
  await tap('term', 'catalog');
  await page.waitForFunction(() => directoryPage === 1);
  await tap('filter');
  assert.match(await page.locator('#sheetTop').innerText(), /仅筛选已读的 1 门课程/);
  await tap('close');
  await tap('tab', 'star');
  const empty = page.locator('#items .empty');
  assert.match(await empty.innerText(), /已读/);
  assert.doesNotMatch(await empty.innerText(), /没有符合条件的课程|校区/);
  assert.equal(await page.locator('[data-do="directoryNext"]').count(), 1);
  assert.deepEqual(directoryPages, [1]);
  await tap('directoryNext');
  await page.waitForFunction(() => $('stage').innerText.includes('重试'));
  assert.match(await empty.innerText(), /已读/);
  assert.equal(await page.locator('[data-do="directoryNext"]').count(), 1);
  await tap('directoryNext');
  await page.waitForFunction(() => directoryPage === 2);
  assert.deepEqual(directoryPages, [1, 2, 2]);
  assert.equal(await page.locator('article.course').count(), 1);
  await tap('tab', 'outline');
  assert.match(await empty.innerText(), /没有符合条件的课程/);
  assert.doesNotMatch(await empty.innerText(), /校区|时间限制/);
  await tap('tab', 'all');
  await tap('details', network.code);
  await tap('loadHistory');
  await tap('history', term);
  await page.locator('#sheetBody .classbox').first().waitFor();
  await tap('close');
  // The historical label must be readable, but identity still follows the exact code.
  assert.equal(await page.locator('#query').inputValue(), '');
  assert((await page.locator('#applied').innerText()).includes(historyName));
  assert(await page.locator('#applied').evaluate((row) => row.scrollWidth <= row.clientWidth + 1));
  assert(await page.locator('#applied svg').evaluate((icon) =>
    icon.getBoundingClientRect().right <= document.documentElement.clientWidth));
  assert.deepEqual(await page.evaluate(() => result.map(g => g.code)), [network.code]);
  await page.locator('#applied [data-do="unfilter"]').click();
  assert.equal(await page.locator('article.course').count(), 2);
  await page.close();
}

async function planSlots(browser) {
  const a = { ...network, times: [
    [1, 3, 4, '1-16周', '甲楼'], [3, 11, 11, '1-8周(单)', '甲楼'], [4, 7, 8, '', '甲楼'],
  ] };
  const other = { ...a, id: 'DEMO01-2', no: '02', teacher: '备选教师', times: [[2, 5, 6, '1-16周', '乙楼']] };
  const b = { ...courses[1], no: '03', teacher: '另一教师', times: [
    [1, 4, 5, '3-4周', '丙楼'], [1, 4, 5, '5-8周', '丁楼'],
    [3, 11, 11, '1-8周(双)', '丙楼'], [4, 7, 8, '1-8周', '丙楼'],
  ] };
  store.set('plan/wishes', JSON.stringify({ stars: [], plans: { [term]: [a.id, b.id, other.id] } }));
  const { page, tap, counts } = await open(browser, { account: 'plan', planRoster: [other, a, b] });
  counts.finish();
  await page.setViewportSize({ width: 320, height: 568 });
  await page.waitForFunction(() => !loading && sections.size === 3);
  await tap('plan');
  const body = page.locator('#sheetBody');
  const slot = body.locator('.planGrid [data-do="planSlot"]');
  const choices = body.locator('[data-do="planSection"]');
  const week = body.locator('#week');
  assert.equal(await slot.count(), 3);
  assert.match(await page.locator('#sheetTop').innerText(), /仅本机预排，不向学校提交/);
  assert.match(await page.locator('#sheetTop').innerText(), /2 门 · 6 学分/);
  await slot.filter({ hasText: '分周' }).click();
  assert.equal(await choices.count(), 2);
  assert.match(await body.innerText(), /1-8周\(单\)/);
  assert.match(await body.innerText(), /1-8周\(双\)/);
  assert.doesNotMatch(await body.innerText(), /冲突/);
  await tap('prev');
  await slot.filter({ hasText: '待核' }).click();
  assert.match(await body.innerText(), /周次待定/);
  await tap('prev');
  await slot.filter({ hasText: '冲突' }).click();
  assert.equal(await choices.count(), 2, 'two meetings of the same section share one choice');
  assert.match(await body.innerText(), /第 3–8 周/);
  assert.match(await body.innerText(), /丙楼/);
  assert.match(await body.innerText(), /丁楼/);
  assert.doesNotMatch(await body.innerText(), /备选教师/);
  await tap('planSection', a.id);
  assert.equal(await page.locator('#dialogTitle').innerText(), a.name);
  // The chosen class appears AFTER its alternative in the school list.
  const selected = body.locator('#class-' + a.id);
  await selected.locator('.wish-rank').waitFor();
  assert(await selected.evaluate((el) => {
    const viewport = document.getElementById('sheetBody').getBoundingClientRect();
    const top = el.getBoundingClientRect().top;
    return top >= viewport.top - 1 && top < viewport.bottom;
  }));
  await tap('prev');
  assert.equal(await choices.count(), 2);
  await tap('prev');
  await week.selectOption('4');
  assert.equal(await slot.count(), 1);
  await body.evaluate((el) => { el.scrollTop = 155; });
  const scroll = await body.evaluate((el) => el.scrollTop);
  await slot.click();
  assert.match(await page.locator('#dialogTitle').innerText(), /周一 4 节/);
  assert.match(await body.innerText(), /第 4 周/);
  assert.match(await body.innerText(), /03 班/);
  assert.match(await body.innerText(), /另一教师/);
  assert.doesNotMatch(await body.innerText(), /丁楼/);
  await tap('planSection', b.id);
  assert.equal(await page.locator('#dialogTitle').innerText(), b.name);
  assert.equal(await body.locator('[data-do="pick"]').count(), 0);
  assert.equal(await body.locator('[data-do="remove"]').innerText(), '移出预排');
  await body.getByText('志愿 1', { exact: true }).click();
  assert.deepEqual(await page.evaluate(() => chosen()), [a.id, b.id, other.id]);
  await tap('prev');
  assert.equal(await choices.count(), 2);
  assert(await page.evaluate(() => window.selectionHost.back()));
  assert.equal(await week.inputValue(), '4');
  assert.equal(await body.evaluate((el) => el.scrollTop), scroll);
  await body.locator('.planGrid [data-do="planClass"]').first().click();
  assert.equal(await page.locator('#dialogTitle').innerText(), a.name);
  await tap('prev');
  assert.equal(await week.inputValue(), '4');
  const up = body.locator('[data-do="up"]');
  const remove = body.locator('[data-do="remove"][data-val="' + other.id + '"]');
  const x = await up.boundingBox(), y = await remove.boundingBox();
  assert(Math.min(x.width, x.height, y.width, y.height) >= 48);
  assert(y.x - (x.x + x.width) >= 12);
  assert(await body.evaluate((el) => el.scrollWidth <= el.clientWidth + 1));
  await up.click();
  assert.equal(await slot.count(), 0);
  assert.equal(await week.inputValue(), '4');
  assert.deepEqual(await page.evaluate(() => chosen()), [other.id, b.id, a.id]);
  await tap('remove', other.id);
  assert.equal(await slot.count(), 1);
  await slot.click();
  // A delayed roster update must refresh the sheet without losing the way back.
  await page.evaluate((rows) => fillRoster(rows, true, meta.at), [a, { ...b, teacher: '更新后的教师' }]);
  assert.match(await body.innerText(), /更新后的教师/);
  await tap('prev');
  assert.equal(await week.inputValue(), '4');
  await slot.click();
  await tap('planSection', b.id);
  await tap('remove', b.id);
  await tap('prev');
  assert.equal(await week.inputValue(), '4', 'skip an obsolete multi-course sheet after removal');
  assert.equal(await slot.count(), 0);
  await page.evaluate(() => pendingSave);
  assert.deepEqual(JSON.parse(store.get('plan/wishes')).plans[term], [a.id]);
  await page.close();
}

(async () => {
  const browser = await chromium.launch({ channel: 'chrome' });
  try {
    const { page, tap, asked, counts, lastTimetable, lastElective } = await open(browser);
    await page.waitForSelector('article.course');
    assert(await page.evaluate(() => loading && !$('controls').inert && sections.size === 1));
    assert(await page.locator('#query').isHidden());
    assert.doesNotMatch(await page.locator('article.course').first().innerText(), /DEMO01/);
    for (const [width, height] of [[300, 600], [812, 375], [375, 667]]) {
      await page.setViewportSize({ width, height });
      assert(await page.evaluate(() => {
        const bounds = (id) => $(id).getBoundingClientRect();
        return bounds('tabs').bottom <= bounds('filterBtn').top &&
          parseFloat(getComputedStyle($('filterBtn')).fontSize) >= 14 &&
          bounds('filterBtn').height >= 44 && bounds('findCourse').height >= 44 &&
          bounds('findCourse').right <= innerWidth && $('controls').scrollWidth <= $('controls').clientWidth;
      }), 'Browse and filter controls must fit ' + width);
    }
    await tap('findCourse');
    assert(await page.evaluate(() => document.activeElement === $('query')));
    await page.locator('#query').fill('数据结构');
    lastElective.finish();
    // The whole elective list must be searchable with both the timetable and live counts still outstanding.
    await page.waitForFunction(() => result.length === 1 && result[0].code === 'DEMO02');
    await page.locator('#query').fill('jsjwl');
    await page.waitForFunction(() => result.length === 1 && result[0].code === 'DEMO01');
    assert.deepEqual(await page.evaluate(() => ['音乐鉴赏', '银行管理', '长安文化', '重庆大学']
      .map(name => roman(name, dictionary))), [
      'yinyuejianshang yyjs', 'yinhangguanli yhgl', 'changanwenhua cawh', 'chongqingdaxue cqdx',
    ]);
    await tap('details', network.code);
    await page.waitForFunction(() => $('courseBody').innerText.includes('<img'));
    assert(await page.evaluate(() => !window.leak && !$('courseBody').querySelector('img')));
    assert(await page.evaluate(() => $('sheetBody').clientHeight > 200));
    await tap('pick', network.id);
    lastTimetable.finish();
    await page.waitForFunction(() => !loading && sections.size === 2);
    assert(await page.evaluate(() => picks().length === 1 && state.q === 'jsjwl'));
    assert(asked.length === 1);
    counts.finish();
    await page.waitForFunction(() => fresh.size > 0);
    await tap('close');
    await tap('clear');
    assert(await page.locator('#query').isHidden());
    await tap('tab', 'need');
    await tap('findCourse');
    await page.locator('#query').fill('无匹配的课程');
    await page.waitForFunction(() => result.length === 0);
    await page.locator('#query').press('Escape');
    assert(await page.locator('#query').isHidden());
    assert.equal(await page.evaluate(() => state.tab), 'need');
    await tap('findCourse');
    await page.locator('#query').blur();
    assert(await page.evaluate(() => window.selectionHost.back()));
    assert(await page.locator('#query').isHidden());
    assert.deepEqual(await page.evaluate(() => result.map(g => g.code)), ['DEMO01']);
    // A time in a different meeting, or a teacher in a sibling section, cannot satisfy the filter.
    assert.deepEqual(await page.evaluate((fixture) => {
      const matches = (criteria, section = fixture) =>
        testSection(section, { ...initialFilter(), ...criteria }, []);
      const crossDay = { ...fixture, times: [[3, 3, 6, '1-8周', '乙']] };
      const candidates = [fixture, { ...crossDay, id: 'DEMO01-2', teacher: '另一教师' }];
      const course = enrich({ code: fixture.code, name: fixture.name, sections: candidates }, makePlan({ groups: [] }));
      return [
        matches({ day: 1, periods: [11] }),
        matches({ day: 3, period: 3, periods: [9, 11] }),
        matches({ day: 3, periods: [11] }, { ...fixture, times: [] }),
        matches({ period: 1, periods: [5] }, crossDay),
        matches({ period: 2, periods: [4, 6] }, crossDay),
        matches({ period: 1 }, crossDay),
        matches({ day: 3, period: 3, periods: [11] }, { ...fixture, times: [[3, 9, 11, '1-8周', '乙']] }),
        candidates.some(s => matches({ campus: fixture.campus, day: 3, periods: [4] }, s) &&
          searchPart(course, s, ['示例教师'], dictionary)),
      ];
    }, network), [false, true, false, false, true, true, true, false]);
    assert.equal(await page.locator('#applied [data-do="unfilter"]').count(), 0);
    await tap('filter');
    await tap('set-day', '3');
    await tap('set-periods', '11');
    await tap('apply');
    assert.deepEqual(await page.evaluate(() => state.filter.periods), [11]);
    assert.match(await page.locator('article.course').first().textContent(), /周三\s*11\s*节/);
    await tap('filter');
    await tap('set-periods', '3');
    await tap('close');
    assert.deepEqual(await page.evaluate(() => state.filter.periods), [11]);
    await tap('unfilter', 'periods');
    assert.deepEqual(await page.evaluate(() => state.filter.periods), []);
    await tap('unfilter', 'day');
    await tap('star', network.code);
    await page.evaluate(() => pendingSave);
    const roster = JSON.parse(gunzipSync(Buffer.from(store.get('one/roster'), 'base64')));
    assert.deepEqual(Object.keys(roster).sort(), ['at', 'items', 'rev', 'stamp', 'term', 'terms']);
    assert.equal(roster.items.length, 2);
    await page.close();

    const cached = await open(browser, { offline: true });
    await cached.page.waitForFunction(() => stored && loadError && sections.size === 2);
    assert(await cached.page.evaluate(() => picks().length === 1 && state.stars.size === 1));
    await cached.page.close();

    const switched = await open(browser, { account: 'two' });
    await switched.page.waitForSelector('article.course');
    assert(await switched.page.evaluate(() => !stored && picks().length === 0 && !state.stars.size));
    await switched.tap('terms');
    assert.match(await switched.page.locator('[data-do="term"][data-val="' + term + '"]').first().innerText(), /本轮选课/);
    assert.match(await switched.page.locator('[data-do="term"][data-val="' + oldTerm + '"]').first().innerText(), /当前教学学期/);
    await switched.tap('term', oldTerm);
    switched.lastTimetable.finish();
    switched.lastElective.finish();
    switched.counts.finish();
    await switched.page.waitForFunction(() => !loading && state.term === '2026-2027-1');
    await switched.page.waitForTimeout(300);
    assert(await switched.page.evaluate(() => sections.size === 1 && !fresh.size && all[0].code === 'DEMO02'));
    await switched.page.close();
    await progressDuringRead(browser);
    await catalogAndHistory(browser);
    await planSlots(browser);
    assert.deepEqual(failures, []);
    console.log('PASS search during loading, plan, gaps, exact periods, term roles, escaping, local snapshots, stale replies, progress paging, catalog scope, history, shared slots and preference changes');
  } finally {
    await browser.close();
  }
})().catch((error) => { console.error(error); process.exitCode = 1; });

