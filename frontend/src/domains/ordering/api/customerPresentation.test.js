import { after, before, test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'vite';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';

// Use the existing Vite JSX transform and React renderer, without browser/E2E dependencies.
let server, MenuItemCard, MenuItemOptions, CheckoutSummary;
before(async () => {
  server = await createServer({ server: { middlewareMode: true, hmr: false, watch: null }, appType: 'custom', logLevel: 'error' });
  MenuItemCard = (await server.ssrLoadModule('/src/domains/menu/components/MenuItemCard.jsx')).default;
  MenuItemOptions = (await server.ssrLoadModule('/src/domains/menu/components/MenuItemOptions.jsx')).default;
  CheckoutSummary = (await server.ssrLoadModule('/src/domains/ordering/components/CheckoutSummary.jsx')).default;
});
after(async () => { await server?.close(); });
const collection = { id: 'c', slug: 'discovered', name: 'New menu', availability: { available: true } };
const dish = { id: 'dish', name: 'Curry', available: true, variations: [{ id: 'v', name: 'Standard', priceMinor: 0, variationBasePriceMinor: 2490, available: true, defaultVariation: true }],
  optionGroups: [] };

test('unavailable collection disables adding even if variation is available', () => {
  const html = renderToStaticMarkup(createElement(MenuItemCard, { item: dish, collection: { ...collection, availability: { available: false } }, enabled: true, cart: [], onAdd() {} }));
  assert.match(html, /disabled="">Add to order/);
});
test('effective zero price renders without falling back to original variation price', () => {
  const html = renderToStaticMarkup(createElement(MenuItemCard, { item: dish, collection, enabled: true, cart: [], onAdd() {} }));
  assert.match(html, /<strong>\$0\.00<\/strong>/); assert.doesNotMatch(html, /24\.90/);
  assert.doesNotMatch(html, /disabled="">Add to order/);
});
test('required SINGLE renders a prompt and disables adding before selection', () => {
  const item = { ...dish, optionGroups: [{ id: 'g', name: 'Protein', active: true, selectionType: 'SINGLE', minSelections: 1, maxSelections: 1,
    options: [{ id: 'o', name: 'Prawns', priceDeltaMinor: 600, available: true }] }] };
  const html = renderToStaticMarkup(createElement(MenuItemCard, { item, collection, enabled: true, cart: [], onAdd() {} }));
  assert.match(html, /Choose an option/); assert.match(html, /Choose at least 1 from Protein/);
  assert.match(html, /disabled="">Add to order/);
});
test('unavailable options are disabled in the rendered selector', () => {
  const groups = [{ id: 'g', name: 'Protein', active: true, selectionType: 'SINGLE', minSelections: 0, maxSelections: 1,
    options: [{ id: 'o', name: 'Prawns', available: false, priceDeltaMinor: 600 }] }];
  const html = renderToStaticMarkup(createElement(MenuItemOptions, { groups, selections: [], onChange() {} }));
  assert.match(html, /value="o" disabled=""/); assert.match(html, /unavailable/);
});
test('confirmation displays stored collection and option snapshots without menu reconstruction', () => {
  const line = { dishName: 'Historical Curry', variationName: 'Standard', collectionName: 'Old Lunch', collectionSlug: 'deleted-lunch', quantity: 2, unitPriceMinor: 3200,
    selectedOptions: [{ optionId: 'deleted-option', optionGroupName: 'Protein', optionName: 'Old Prawns', quantity: 2, priceDeltaMinor: 600 }] };
  const html = renderToStaticMarkup(createElement(CheckoutSummary, { line, historical: true }));
  assert.match(html, /Old Lunch/); assert.match(html, /Protein: Old Prawns × 2 per dish/);
  assert.match(html, /\+\$6\.00 each/); assert.match(html, /\$32\.00 per dish/); assert.match(html, /\$64\.00/);
});
test('legacy order snapshots without collection or options remain readable', () => {
  const html = renderToStaticMarkup(createElement(CheckoutSummary, { historical: true,
    line: { dishName: 'Legacy Rice', variationName: 'Standard', quantity: 1, unitPriceMinor: 1000, collectionName: null, selectedOptions: [] } }));
  assert.match(html, /Legacy Rice/); assert.match(html, /\$10\.00/); assert.doesNotMatch(html, /undefined/);
});

test('backend cutoff and restaurant closure are explained without hiding collection discovery', async () => {
  const { collectionAvailability, selectCollection } = await import('../../menu/model/menuCollections.js');
  const lunch = { id: 'lunch', name: 'Lunch Special', availability: { available: false, reason: 'AFTER_CUTOFF' } };
  assert.match(collectionAvailability(lunch), /ended for today/);
  assert.equal(selectCollection([lunch], 'lunch'), lunch);
  assert.match(collectionAvailability({ ...lunch, availability: { available: false, reason: 'RESTAURANT_CLOSED' } }), /restaurant is currently closed/);
});


test('closed ordering keeps required choices, extras and variations browsable', () => {
  const groups = [
    { id: 'protein', name: 'Protein', active: true, selectionType: 'SINGLE', minSelections: 1, maxSelections: 1,
      options: [{ id: 'beef', name: 'Beef', priceDeltaMinor: 200, available: true }] },
    { id: 'extras', name: 'Extras', active: true, selectionType: 'MULTIPLE', minSelections: 0, maxSelections: 3,
      options: [{ id: 'rice', name: 'Rice', priceDeltaMinor: 300, available: true }] },
  ];
  for (const collectionAvailable of [true, false]) {
    const item = { ...dish, available: collectionAvailable, optionGroups: groups,
      variations: [{ ...dish.variations[0], available: collectionAvailable }, { id: 'large', name: 'Large', priceMinor: 3000, available: collectionAvailable }] };
    const html = renderToStaticMarkup(createElement(MenuItemCard, { item, collection: { ...collection, availability: { available: collectionAvailable } }, enabled: false, cart: [], onAdd() {} }));
    assert.match(html, /Choose Protein/);
    assert.match(html, /Extras: Rice/);
    assert.match(html, /value="large"/);
    assert.doesNotMatch(html, /<(?:fieldset|select|option|input)[^>]*disabled/);
    assert.match(html, /disabled="">Add to order/);
    if (!collectionAvailable) assert.doesNotMatch(html, /Currently unavailable|unavailable to order/);
  }
});

test('fixed-price dishes show only their price without a one-choice selector or equation', () => {
  const item = { ...dish, variations: [{ ...dish.variations[0], priceMinor: 2690 }] };
  const html = renderToStaticMarkup(createElement(MenuItemCard, { item, collection, enabled: true, cart: [], onAdd() {} }));
  assert.match(html, /<strong>\$26\.90<\/strong>/);
  assert.doesNotMatch(html, /<select|Base |options \$| = |per dish/);
  assert.doesNotMatch(html, /disabled="">Add to order/);
});

test('multiple options use independent checkboxes and keep selected choices removable at the limit', () => {
  const groups = [{ id: 'g', name: 'Veggies options', active: true, selectionType: 'MULTIPLE', minSelections: 0, maxSelections: 2,
    options: ['Veggies', 'Tofu', 'Mushrooms'].map((name, index) => ({ id: `o${index}`, name, available: true, priceDeltaMinor: 300 })) }];
  let selections = [];
  const inputs = () => {
    const tree = MenuItemOptions({ groups, selections, onChange(next) { selections = next; } });
    const fieldset = tree.props.children[0];
    return fieldset.props.children[2].props.children[1].map((label) => label.props.children[1]);
  };
  inputs()[0].props.onChange({ target: { checked: true } });
  inputs()[1].props.onChange({ target: { checked: true } });
  assert.deepEqual(selections, [{ optionId: 'o0', quantity: 1 }, { optionId: 'o1', quantity: 1 }]);
  assert.equal(inputs()[0].props.disabled, false);
  assert.equal(inputs()[2].props.disabled, true);
  const html = renderToStaticMarkup(createElement(MenuItemOptions, { groups, selections, onChange() {} }));
  assert.equal((html.match(/type="checkbox"/g) ?? []).length, 3);
  assert.equal((html.match(/checked=""/g) ?? []).length, 2);
  assert.doesNotMatch(html, /type="number"/);
  inputs()[0].props.onChange({ target: { checked: false } });
  assert.deepEqual(selections, [{ optionId: 'o1', quantity: 1 }]);
  assert.equal(inputs()[2].props.disabled, false);
});

test('customer totals disclose the stored holiday rate and amounts and keep historical orders readable', async () => {
  const { default: FinancialSummary } = await server.ssrLoadModule('/src/domains/ordering/components/FinancialSummary.jsx');
  const holiday = renderToStaticMarkup(createElement(FinancialSummary, {
    totalMinor: 9833,
    financialSnapshot: { baseTotalMinor: 8550, holidayName: 'Christmas Day', holidaySurchargePercentage: 15, holidaySurchargeMinor: 1283 },
  }));
  for (const text of ['Christmas Day surcharge (15.00%)', '$85.50', '$12.83', '$98.33']) assert.ok(holiday.includes(text));
  const historical = renderToStaticMarkup(createElement(FinancialSummary, { totalMinor: 8550 }));
  assert.ok(historical.includes('$85.50'));
  assert.doesNotMatch(historical, /surcharge|NaN/);
});
