// Offline bridge tests. Both Android and iOS load the same selection scripts.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const script = (name) =>
  fs.readFileSync(path.join(__dirname, '../app/src/main/assets/selection', name), 'utf8');
const source = script('model.js') + '\n' + script('channel.js');
const term = '2026-2027-2';
const original = JSON.stringify({ stars: ['A'], plans: { [term]: ['A1'], catalog: [] } });
const ok = (value) => ({ status: 'ok', data: { value } });
const failure = { status: 'error', code: 'Storage' };

function page() {
  const messages = [], tips = [], timers = new Map();
  let timer = 0;
  const context = vm.createContext({
    window: { CourseHost: { postMessage: (wire) => messages.push(JSON.parse(wire)) } },
    state: { stars: new Set(), plans: {} },
    localOK: true,
    tip: (message) => tips.push(message),
    setTimeout(fn) { timers.set(++timer, fn); return timer; },
    clearTimeout(id) { timers.delete(id); },
  });
  const api = vm.runInContext(source + '\n({ restore, persist, saved: () => pendingSave })', context);
  const read = api.restore();
  const request = messages.shift();
  assert.equal(request.action, 'read');
  assert.equal(request.key, 'wishes');
  return {
    context, messages, tips, read, ...api,
    reply: (result, serial = request.serial) => context.window.selectionHost.accept(serial, result),
    timeout: () => timers.get(timer)(),
  };
}

async function blocked(reply, timeout = false) {
  const p = page();
  if (timeout) p.timeout();
  else p.reply(reply);
  await p.read;
  if (timeout) p.reply(ok(original)); // A late reply cannot authorize a write.
  assert.equal(p.context.localOK, false);
  assert.equal(p.context.state.stars.size, 0);
  assert.equal(Object.keys(p.context.state.plans).length, 0);
  p.context.state.stars.add('B');
  p.persist();
  p.context.state.plans[term] = ['B1'];
  p.persist();
  await Promise.resolve();
  assert.deepEqual(p.messages, [], 'a failed restore must never overwrite stored wishes');
  await p.saved();
  assert.equal(p.context.localOK, false);
  assert.ok(p.tips.length);
}

async function valid(value, ios) {
  const p = page();
  p.reply(ios ? ok(value) : JSON.stringify(ok(value)));
  await p.read;
  assert.equal(p.context.localOK, true);
  assert.equal(p.context.state.stars.has('A'), !!value);
  p.context.state.stars.add('B');
  p.persist();
  await Promise.resolve();
  const first = p.messages.shift();
  assert.equal(first.action, 'save');
  assert.equal(first.key, 'wishes');
  const saved = JSON.parse(first.value);
  assert.deepEqual(saved.stars, value ? ['A', 'B'] : ['B']);
  if (!value) {
    p.reply(ios ? ok('') : JSON.stringify(ok('')), first.serial);
    await p.saved();
    assert.equal(p.context.localOK, true);
    assert.deepEqual(p.tips, []);
    return;
  }
  assert.deepEqual(saved.plans[term], ['A1']);
  p.reply(failure, first.serial);
  await p.saved();
  assert.equal(p.context.localOK, false);
  // A failed write after a successful read may be retried by the next edit.
  p.context.state.stars.add('C');
  p.persist();
  await Promise.resolve();
  const next = p.messages.shift();
  assert.deepEqual(JSON.parse(next.value).stars, [...saved.stars, 'C']);
  assert.deepEqual(JSON.parse(next.value).plans[term], ['A1']);
  p.reply(ok(''), next.serial);
  await p.saved();
  assert.equal(p.context.localOK, true);
}

// A pending bridge promise alone would let Node exit successfully.
process.exitCode = 1;
(async () => {
  await blocked(failure);
  await blocked(null, true);
  for (const value of [undefined, null, false, '{', '{}', 'null', '{"stars":[],"plans":[]}',
    '{"stars":["A"],"plans":{"2026-2027-2":["A1"],"2026-2027-1":[null]}}']) {
    await blocked(ok(value));
  }
  for (const ios of [false, true]) {
    await valid('', ios);
    await valid(original, ios);
  }
  console.log('PASS selection wishes: failed reads, late replies, malformed data, first save and retry');
  process.exitCode = 0;
})().catch(console.error);
