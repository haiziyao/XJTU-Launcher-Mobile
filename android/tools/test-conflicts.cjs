// Run offline with Node. Compare the production model with direct week-by-week enumeration.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const model = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/selection/model.js'), 'utf8');
const { weekNums, clash, testSection } = vm.runInNewContext(model + '\n({ weekNums, clash, testSection })');

const specs = [];
for (let first = 1; first <= 16; first++) {
  for (const last of [first, first + 1, 16, 32, 64]) {
    for (const parity of ['', '单', '双']) {
      const text = first + (first === last ? '' : '-' + last) + '周' + (parity ? '(' + parity + ')' : '');
      const days = Array.from({ length: 64 }, (_, i) => i + 1).filter(i =>
        first <= i && i <= last && (!parity || i % 2 === (parity === '单' ? 1 : 0)));
      assert.deepEqual(Array.from(weekNums(text) || []), days);
      if (days.length) specs.push({ text, days });
    }
  }
}
specs.push({ text: '1-7周(单),7-8周,12周', days: [1, 3, 5, 7, 8, 12] });
let pairs = 0;
for (const a of specs) for (const b of specs) {
  const left = { id: 'A', times: [[7, 1, 2, a.text]] };
  const right = { id: 'B', times: [[7, 2, 3, b.text]] };
  const common = a.days.filter(w => b.days.includes(w));
  assert.equal(clash(left, right), common.length > 0);
  const week = (pairs++ % 64) + 1;
  assert.equal(clash(left, right, week), common.includes(week));
}
for (const text of ['', '0周', '65周', '2-1周', '2周(单),4周', '1-2周,未知', '3周(双)']) {
  assert.equal(testSection({ times: [[1, 1, 2, text]] }, { free: true }, []), false, text);
}
console.log('PASS', pairs, 'pairs across 64 weeks, including partial overlaps and invalid weeks');
