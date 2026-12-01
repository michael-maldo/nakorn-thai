import test from 'node:test';
import assert from 'node:assert/strict';
import { loadTestimonials } from './testimonialFeed.js';

const cards = Array.from({ length: 10 }, (_, index) => ({
  id: String(index), wording: 'Synthetic wording\nSecond line', displayName: 'Fixture Guest', source: 'DIRECT_CUSTOMER',
}));
const feed = (enabled, testimonials) => async () => ({ ok: true, json: async () => ({ enabled, testimonials }) });

test('accepts configured collection size and preserves server order and exact wording', async () => {
  for (const count of [3, 6, 9]) {
    const display = cards.slice(0, count).reverse();
    assert.deepEqual(await loadTestimonials(null, feed(true, display)), display);
  }
});

test('hides disabled, empty, invalid, oversized and non-direct collections', async () => {
  for (const response of [feed(false, cards.slice(0, 3)), feed(true, []), feed(true, cards),
    feed(true, [{ ...cards[0], source: 'GOOGLE' }]), feed(true, [cards[0], cards[0]]),
    feed(true, [{ ...cards[0], wording: '' }]), async () => ({ ok: false })]) {
    assert.deepEqual(await loadTestimonials(null, response), []);
  }
});

test('reload uses no-store and returns the withdrawn collection immediately', async () => {
  const signal = new AbortController().signal;
  let calls = 0;
  const request = async (path, options) => {
    assert.equal(path, '/api/public/testimonials');
    assert.deepEqual(options, { cache: 'no-store', signal });
    return feed(true, calls++ === 0 ? [cards[0]] : [])();
  };
  assert.equal((await loadTestimonials(signal, request)).length, 1);
  assert.deepEqual(await loadTestimonials(signal, request), []);
});
