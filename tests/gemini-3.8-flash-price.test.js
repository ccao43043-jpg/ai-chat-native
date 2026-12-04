const test = require('node:test');
const assert = require('node:assert');
const R = require('../app/src/main/assets/www/rpcache.js');

test('C8：BUILTIN_PRICES 含 Gemini 3.8 Flash，priceFor 非 null 且三价正确', () => {
  const p = R.priceFor('google/gemini-3.8-flash');
  assert.ok(p, 'priceFor(google/gemini-3.8-flash) should be non-null');
  assert.equal(p.miss, 0.75);
  assert.equal(p.out, 3.75);
  assert.equal(p.hit, 0.075);
  assert.ok(p.builtin);
  // 裸名（原生 Gemini 通道）也要命中
  assert.ok(R.priceFor('gemini-3.8-flash'));
  // 未知模型仍然返回 null，说明不是靠兜底价蒙混过关
  assert.equal(R.priceFor('totally-unknown-xyz'), null);
});
