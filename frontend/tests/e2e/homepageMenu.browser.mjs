/** Uses mocked APIs, Vite on 5174 and Chromium remote debugging on 9223.
 * No application database is touched. */
import assert from 'node:assert/strict';
const base = process.env.HOMEPAGE_TEST_URL || 'http://127.0.0.1:5174/';
const debug = process.env.CHROME_DEBUG_URL || 'http://127.0.0.1:9223';
const page = await (await fetch(`${debug}/json/new?about:blank`, { method: 'PUT' })).json();
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise(resolve => ws.addEventListener('open', resolve, { once: true }));
let sequence = 0;
const pending = new Map(), errors = [];
ws.addEventListener('message', event => {
  const message = JSON.parse(event.data);
  if (message.id) {
    const waiter = pending.get(message.id); pending.delete(message.id);
    message.error ? waiter.reject(message.error) : waiter.resolve(message.result);
  } else if (message.method === 'Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.text);
});
const send = (method, params = {}) => new Promise((resolve, reject) => {
  const id = ++sequence; pending.set(id, { resolve, reject }); ws.send(JSON.stringify({ id, method, params }));
});
const evaluate = async expression => {
  const result = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true });
  if (result.exceptionDetails) throw new Error(JSON.stringify(result.exceptionDetails));
  return result.result.value;
};
const waitFor = async expression => {
  for (let i = 0; i < 150; i++) {
    if (await evaluate(`Boolean(${expression})`)) return;
    await new Promise(resolve => setTimeout(resolve, 40));
  }
  throw new Error(`Timed out: ${expression}\n${await evaluate('document.body.innerText')}`);
};
const click = async text => {
  const button = `Array.from(document.querySelectorAll('button')).find(b => b.textContent.trim() === ${JSON.stringify(text)} && !b.disabled)`;
  await waitFor(button); await evaluate(`${button}.click()`);
  await evaluate('new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))');
};
const toggle = async name => {
  await evaluate(`Array.from(document.querySelectorAll('.homepage-collection-choices label')).find(l => l.textContent.includes(${JSON.stringify(name)})).querySelector('input').click()`);
  await evaluate('new Promise(resolve => requestAnimationFrame(resolve))');
};
function fixture() {
  window.confirm = () => true;
  window.savedHomepage = { version: 0, collectionIds: ['first'], collections: [
    { id: 'first', name: 'First collection', status: 'PUBLISHED' },
    { id: 'second', name: 'Second collection', status: 'PUBLISHED' },
    { id: 'draft', name: 'Draft collection', status: 'DRAFT' },
  ] };
  window.failHomepageSave = false; window.homepageWrites = [];window.acceptNavigation=true;window.navigationPrompts=[];window.confirm=message=>{navigationPrompts.push(message);return acceptNavigation;};window.alert=()=>{};
  window.orderingEnabled = true;
  window.dishSoldOut = false;
  window.failQuickOrder = false;
  window.priceIncrease = 0;
  const protein = { id: 'protein', name: 'Protein', active: true, selectionType: 'SINGLE', minSelections: 1, maxSelections: 1,
    options: [{ id: 'prawns', name: 'Prawns', available: true, priceDeltaMinor: 500 }] };
  const extras = { id: 'extras', name: 'Extras', active: true, selectionType: 'MULTIPLE', minSelections: 0, maxSelections: 2,
    options: [{ id: 'rice', name: 'Rice', available: true, priceDeltaMinor: 200 }] };
  window.photoCollection = c => ({ ...c, slug: c.id, availability: { available: true },
    categories: [{ id: 'photo-category', name: 'Photo examples' }],
    items: Array.from({ length: 6 }, (_, i) => ({ id: `${c.id}-${i}`, name: `${c.name} dish ${i}`,
      description: 'Test dish', available: i !== 2 && (i !== 0 || !window.dishSoldOut), category: { id: 'photo-category' },
      displayOrder: i, variations: [{ id: `${c.id}-standard-${i}`, name: 'Standard', defaultVariation: true, available: true,
        priceMinor: 2000 + window.priceIncrease }], optionGroups: i === 0 ? [protein, extras] : [],
      image: { url: 'data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="100" height="250"><rect width="100" height="250" fill="#d99724"/><path d="M0 0L100 250M100 0L0 250" stroke="#6d2853" stroke-width="8"/></svg>'),
        alt: 'Synthetic portrait regression photo', ...(i === 0 ? { focusX: 45, focusY: 55, zoom: 1.6, rotation: 45 } : {}) } })) });
  const realFetch = window.fetch;
  window.fetch = async (url, options = {}) => {
    if (!String(url).startsWith('/api')) return realFetch(url, options);
    if (String(url).endsWith('/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'test' });
    if (url === '/api/identity/refresh') return Response.json({ accessToken: 'test', expiresAt: new Date(Date.now() + 3600000).toISOString(), user: { id: 'admin', username: 'Admin', role: 'ADMIN' } });
    if (url === '/api/staff/menu/homepage') {
      if (options.method === 'PUT') {
        if (window.failHomepageSave) return Response.json({ message: 'Home page settings changed. Reload before saving.' }, { status: 409 });
        const body = JSON.parse(options.body);
        if (options.headers['X-CSRF-TOKEN'] !== 'test' || body.version !== savedHomepage.version) return new Response(null, { status: 409 });
        window.homepageWrites.push(body);
        savedHomepage = { ...savedHomepage, ...body, version: body.version + 1 };
      }
      return Response.json(savedHomepage);
    }
    if (url === '/api/menu/homepage' || url === '/api/menu/collections') return Response.json(savedHomepage.collectionIds
      .map(id => savedHomepage.collections.find(c => c.id === id)).filter(c => c.status === 'PUBLISHED').map(window.photoCollection));
    if (String(url).startsWith('/api/menu/collections/')) {
      if (window.failQuickOrder) return Response.json({ message: 'Menu temporarily offline' }, { status: 503 });
      return Response.json(window.photoCollection(savedHomepage.collections.find(c => String(url).includes('/'+c.id+'/'))));
    }
    if (url === '/api/orders/options') return Response.json({ enabled: window.orderingEnabled });
    if (url === '/api/orders/quote') {
      const items = JSON.parse(options.body).items;
      const baseTotalMinor = items.reduce((total, line) => total + line.quantity * line.expectedUnitPriceMinor, 0);
      return Response.json({currency:'AUD', totalMinor:baseTotalMinor, quotationToken:null,
        expiresAt:new Date(Date.now()+300000).toISOString(),
        financialSnapshot:{baseTotalMinor, holidaySurchargeMinor:0, holidaySurchargePercentage:0}});
    }
    if (url === '/api/payments/options') return Response.json({ payAtRestaurant: true });
    throw new Error(`Unexpected API: ${url}`);
  };
}
// Assert browser-painted geometry, not just the transform string. The inverse
// transform must map every viewport corner to retained source-image pixels.
const photoGeometry = async selector => {
  await waitFor(`document.querySelector(${JSON.stringify(selector)})?.querySelector('img')?.naturalHeight === 250 && parseFloat(document.querySelector(${JSON.stringify(selector)}).querySelector('img').style.height) > 100`);
  return evaluate(`(() => {
    const frame=document.querySelector(${JSON.stringify(selector)}), layer=frame.querySelector('.menu-photo-layer'), img=layer.querySelector('img');
    const computed=getComputedStyle(layer), photo=getComputedStyle(img);
    const [ox,oy]=computed.transformOrigin.split(' ').map(parseFloat);
    const inverse=new DOMMatrix(computed.transform).inverse();
    const left=parseFloat(photo.left),top=parseFloat(photo.top),width=parseFloat(photo.width),height=parseFloat(photo.height);
    const covered=[[0,0],[frame.clientWidth,0],[0,frame.clientHeight],[frame.clientWidth,frame.clientHeight]].every(([x,y])=>{
      const p=inverse.transformPoint(new DOMPoint(x-ox,y-oy));
      return p.x+ox>=left-1 && p.x+ox<=left+width+1 && p.y+oy>=top-1 && p.y+oy<=top+height+1;
    });
    return {covered, frameOverflow:getComputedStyle(frame).overflow,layerOverflow:computed.overflow,objectFit:photo.objectFit,imageTransform:photo.transform,
      presentation:{transform:layer.style.transform,origin:layer.style.transformOrigin,width:img.style.width,height:img.style.height,left:img.style.left,top:img.style.top}};
  })()`);
};
try {
  await send('Page.enable'); await send('Runtime.enable');
  await send('Page.addScriptToEvaluateOnNewDocument', { source: `(${fixture.toString()})()` });
  await send('Page.navigate', { url: `${base}#/staff/homepage` });
  await waitFor("document.querySelectorAll('.homepage-collection-choices input').length === 3");
  // Homepage keeps its synchronous guard: declined links/Back/Forward and sign-out retain edits.
  await evaluate("location.hash='home'");await waitFor("document.querySelector('.hero')");
  await evaluate("location.hash='/staff/homepage'");await waitFor("document.querySelectorAll('.homepage-collection-choices input').length===3");
  await toggle('Second collection');await evaluate('window.acceptNavigation=false');
  await evaluate("document.querySelector('a[href=\"#home\"]').click()");assert.equal(await evaluate('location.hash'),'#/staff/homepage');
  await evaluate('history.back()');await waitFor("navigationPrompts.length>=2&&location.hash==='#/staff/homepage'");
  assert.equal(await evaluate("[...document.querySelectorAll('.homepage-collection-choices label')].find(label=>label.textContent.includes('Second collection')).querySelector('input').checked"),true);
  await click('Sign out');assert.equal(await evaluate('location.hash'),'#/staff/homepage');
  await click('Cancel changes');await evaluate('history.back()');await waitFor("document.querySelector('.hero')");
  await evaluate('history.forward()');await waitFor("document.querySelectorAll('.homepage-collection-choices input').length===3");
  await evaluate("location.hash='home'");await waitFor("document.querySelector('.hero')");
  await evaluate('history.back()');await waitFor("document.querySelectorAll('.homepage-collection-choices input').length===3");
  await toggle('Second collection');const promptsBeforeForward=await evaluate('navigationPrompts.length');
  await evaluate('history.forward()');await waitFor(`navigationPrompts.length>${promptsBeforeForward}&&location.hash==='#/staff/homepage'`);
  await click('Cancel changes');await evaluate('window.acceptNavigation=true');
  await toggle('Second collection'); await toggle('Draft collection');
  await evaluate("document.querySelector('[aria-label=\"Move Second collection up\"]').click()");
  await click('Save home page collections');
  await waitFor("document.body.innerText.includes('Home page collections saved.')");
  assert.deepEqual(await evaluate('savedHomepage.collectionIds'), ['second', 'first', 'draft']);
  await click('Refresh settings');
  assert.deepEqual(await evaluate("Array.from(document.querySelectorAll('.homepage-collection-order li > span')).map(el => el.textContent)"), ['Second collection', 'First collection', 'Draft collection']);
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 1, mobile: true });
  assert.equal(await evaluate('document.documentElement.scrollWidth <= window.innerWidth + 1'), true);
  await evaluate("window.location.hash = 'home'");
  await waitFor("document.querySelectorAll('.homepage-menu-collection').length === 2");
  assert.deepEqual(await evaluate("Array.from(document.querySelectorAll('.homepage-menu-collection-title')).map(el => el.textContent)"), ['Second collection', 'First collection']);
  assert.deepEqual(await evaluate("Array.from(document.querySelectorAll('.homepage-menu-collection')).map(el => el.querySelectorAll('.dish-card').length)"), [4, 4]);
  const homepagePhoto=await photoGeometry('.dish-image');
  assert.equal(homepagePhoto.covered,true);assert.equal(homepagePhoto.frameOverflow,'hidden');assert.equal(homepagePhoto.layerOverflow,'visible');assert.equal(homepagePhoto.objectFit,'fill');assert.equal(homepagePhoto.imageTransform,'none');
  const quickButton = (index = 0) => `document.querySelectorAll('.dish-order-button')[${index}]`;
  const quickAdd = 'document.querySelector(".quick-order-action .button")';
  const savedLines = 'JSON.parse(sessionStorage.getItem("nakorn-pickup-cart")).lines';
  const setSelect = async (selector, value) => evaluate(`(() => {
    const field = document.querySelector(${JSON.stringify(selector)});
    field.value = ${JSON.stringify(value)};
    field.dispatchEvent(new Event('change', { bubbles: true }));
  })()`);
  const openDish = async (index = 0) => {
    await evaluate(`${quickButton(index)}.click()`);
    await waitFor("document.querySelector('.quick-order-dialog[open]')");
    await waitFor("!document.querySelector('.quick-order-dialog [role=status]').textContent.includes('Checking')");
  };
  const escape = async () => {
    await send('Input.dispatchKeyEvent', { type: 'keyDown', key: 'Escape', code: 'Escape', windowsVirtualKeyCode: 27 });
    await waitFor("!document.querySelector('.quick-order-dialog')");
  };
  for (const width of [390, 768, 1280]) {
    await send('Emulation.setDeviceMetricsOverride', { width, height: 680, deviceScaleFactor: 1, mobile: width === 390 });
    await openDish();
    assert.equal(await evaluate("document.querySelector('.quick-order-dialog h2').textContent"), 'Second collection dish 0');
    assert.equal(await evaluate("document.activeElement.className"), 'quick-order-close');
    assert.equal(await evaluate("getComputedStyle(document.documentElement).overflow"), 'hidden');
    assert.equal(await evaluate("document.querySelector('.quick-order-dialog').scrollWidth <= document.querySelector('.quick-order-dialog').clientWidth"), true);
    assert.equal(await evaluate("document.querySelector('.quick-order-scroll').scrollWidth <= document.querySelector('.quick-order-scroll').clientWidth"), true);
    assert.equal(await evaluate(`${quickAdd}.getBoundingClientRect().bottom <= document.querySelector('.quick-order-scroll').getBoundingClientRect().bottom`), true);
    assert.equal(await evaluate(`${quickAdd}.disabled`), true);
    await evaluate("document.querySelector('.site-header .brand').focus()");
    assert.equal(await evaluate("document.activeElement.closest('.quick-order-dialog') !== null"), true);
    const previewPhoto = await photoGeometry('.quick-order-photo');
    assert.deepEqual(previewPhoto.presentation, homepagePhoto.presentation);
    assert.equal(previewPhoto.covered, true);
    await escape();
    await waitFor(`document.activeElement === ${quickButton()}`);
  }
  await openDish(1);
  assert.equal(await evaluate(`${quickAdd}.disabled`), false);
  await click('Add to order');
  await waitFor(`${savedLines}.length === 1 && !document.querySelector('.quick-order-dialog')`);
  assert.equal(await evaluate(`${savedLines}[0].quantity`), 1);
  assert.equal(await evaluate('location.hash'), '#home');

  await openDish(2);
  assert.equal(await evaluate(`${quickAdd}.disabled`), true);
  await escape();
  await openDish();
  await setSelect('.quick-order-dialog .menu-option-group select', 'prawns');
  await evaluate(`document.querySelector('.quick-order-dialog input[aria-label="Extras: Rice"]').click()`);
  await setSelect('.quick-order-total select', '2');
  await waitFor("document.querySelector('.quick-order-total strong').textContent === 'Subtotal $54.00'");
  assert.equal(await evaluate(`${quickAdd}.disabled`), false);

  await evaluate(`window.failQuickOrder = true; ${quickAdd}.click()`);
  await waitFor("document.querySelector('.quick-order-action [role=alert]')");
  assert.equal(await evaluate(`${savedLines}.length`), 1);
  await evaluate(`window.failQuickOrder = false; window.dishSoldOut = true; ${quickAdd}.click()`);
  await waitFor("document.querySelector('.quick-order-action [role=alert]')?.textContent.includes('no longer available')");
  assert.equal(await evaluate(`${quickAdd}.disabled`), true);
  assert.equal(await evaluate(`${savedLines}.length`), 1);
  await escape();

  await evaluate('window.dishSoldOut = false');
  await openDish();
  assert.equal(await evaluate(`${quickAdd}.disabled`), true);
  assert.equal(await evaluate("document.querySelector('.quick-order-total select').value"), '1');
  await setSelect('.quick-order-dialog .menu-option-group select', 'prawns');
  await evaluate(`document.querySelector('.quick-order-dialog input[aria-label="Extras: Rice"]').click()`);
  await setSelect('.quick-order-total select', '2');
  await waitFor("document.querySelector('.quick-order-total strong').textContent === 'Subtotal $54.00'");
  await evaluate(`window.priceIncrease = 100; ${quickAdd}.click()`);
  await waitFor("document.querySelector('.quick-order-action [role=alert]')?.textContent.includes('price or options have changed')");
  assert.equal(await evaluate(`${savedLines}.length`), 1);
  await waitFor("document.querySelector('.quick-order-total strong').textContent === 'Subtotal $56.00'");
  await evaluate(`${quickAdd}.click(); ${quickAdd}.click()`);
  await waitFor(`${savedLines}.length === 2 && !document.querySelector('.quick-order-dialog')`);
  const configured = await evaluate(`${savedLines}[1]`);
  assert.deepEqual([configured.collectionId, configured.variationId, configured.quantity, configured.unitPriceMinor], ['second', 'second-standard-0', 2, 2800]);
  assert.deepEqual(configured.selectedOptions.map(({ optionId, quantity }) => [optionId, quantity]), [['prawns', 1], ['rice', 1]]);
  assert.equal(await evaluate('location.hash'), '#home');
  await waitFor("document.querySelector('.featured-order-status')?.textContent.includes('added to your cart')");
  await evaluate("document.querySelector('.cart-dock button').click()");
  await waitFor(`document.querySelector(".cart-dialog[open] a[href='#/checkout']")`);
  await waitFor("document.querySelector('.cart-dialog .financial-summary')");
  await evaluate("document.querySelector('[aria-label=\"Close shopping cart\"]').click()");
  await evaluate("document.querySelector('.featured-order-status a[href=\"#/checkout\"]').click()");
  await waitFor("document.querySelector('h1')?.textContent === 'Pickup checkout' && document.querySelector('main').textContent.includes('Prawns')");
  await waitFor("document.querySelector('.checkout-summary .financial-summary')");
  assert.equal(await evaluate("document.querySelector('.checkout-quote-confirm input').checked"), false);

  await evaluate("window.location.hash='/menu'");
  const menuPhoto=await photoGeometry('.restaurant-menu-photo');
  assert.deepEqual(menuPhoto.presentation,homepagePhoto.presentation);
  assert.equal(menuPhoto.covered,true);
  const menuAdd = "document.querySelector('.restaurant-menu-item .button-primary')";
  await waitFor(`${menuAdd}.disabled`);
  await setSelect('.restaurant-menu-item .menu-option-group select', 'prawns');
  await evaluate(`document.querySelector('.restaurant-menu-item input[aria-label="Extras: Rice"]').click()`);
  await waitFor(`!${menuAdd}.disabled`);
  assert.equal(await evaluate("document.querySelector('.restaurant-menu-item .menu-unit-price').textContent"), '$28.00');
  await evaluate(`${menuAdd}.click()`);
  await waitFor(`${savedLines}[1].quantity === 3`);
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 1, mobile: true });
  assert.equal((await photoGeometry('.restaurant-menu-photo')).covered,true);
  await evaluate("window.location.hash = '/staff/homepage'");
  await waitFor("document.querySelectorAll('.homepage-collection-choices input').length === 3");
  await toggle('First collection'); await evaluate('window.failHomepageSave = true');
  await click('Save home page collections');
  await waitFor("document.body.innerText.includes('These settings changed elsewhere.')");
  assert.equal(await evaluate("document.querySelector('form fieldset').disabled"), true);
  await evaluate('window.failHomepageSave = false'); await click('Refresh settings');
  for (const name of ['First collection', 'Second collection', 'Draft collection']) await toggle(name);
  await click('Save home page collections');
  await waitFor('savedHomepage.collectionIds.length === 0');
  await evaluate("window.location.hash = 'home'");
  await waitFor("document.querySelector('.hero') && !document.querySelector('.signature')");
  assert.deepEqual(errors, []);
  console.log('Home page browser checks passed: dirty link/Back/Forward/sign-out guards, select/order/save/reload, conflict recovery, mobile layout, four dishes per published collection, empty selection, and full-source position/zoom/rotation parity across homepage, quick order and Menu, plus cart and route checks at mobile, tablet and desktop widths.');
} finally {
  await send('Page.close'); ws.close();
}
