const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const code = fs.readFileSync(path.join(__dirname, '../../main/webapp/scripts/GamiRecordBadges.js'), 'utf8');
function element() {
    return {textContent: '', children: [], dataset: {}, hidden: false,
        appendChild(child) { this.children.push(child); }, setAttribute(key, value) { this[key] = value; },
        replaceChildren(fragment) { this.children = fragment ? fragment.children : []; }};
}
function setup(fetch, absent = false) {
    const section = element(), status = element(), list = element();
    section.dataset.queryUrl = '/jenkins/user/participant/achievements/gamiRecordBadges';
    section.querySelectorAll = () => [{dataset: {projectName: 'folder/project A'}}, {dataset: {projectName: 'project B'}}];
    const events = {};
    vm.runInNewContext(code, {document: {
        addEventListener(event, handler) { if (event === 'DOMContentLoaded') handler(); else events[event] = handler; },
        getElementById(id) { return absent ? null : ({'gamirecord-badges': section, 'gamirecord-badges-status': status, 'gamirecord-badges-list': list})[id]; },
        createElement: element, createDocumentFragment: element
    }, fetch, AbortController, setTimeout, clearTimeout});
    return {section, status, list, select: projectName => events['gamekins:project-selected']?.({detail: {projectName}})};
}
const response = data => ({ok: true, json: async () => ({status: 'ok', data})});
test('renders only supplied text metadata with a simple visual symbol, never external images or HTML', async () => {
    const ui = setup(async (url, settings) => {
        assert.match(url, /projectName=folder%2Fproject%20A$/);
        assert.equal(settings.credentials, 'same-origin');
        return response({state: 'AVAILABLE', text: 'Awarded', badges: [{badgeIri: 'javascript:alert(1)',
            name: '<img src=x onerror=alert(1)>', description: '<script>unsafe</script>',
            earnedAt: '2026-11-23T12:00:00Z', imageUrl: 'https://external.invalid/track'}]});
    });
    await ui.select('folder/project A');
    assert.equal(ui.section.hidden, false);
    assert.equal(ui.status.dataset.state, 'AVAILABLE');
    const item = ui.list.children[0];
    assert.deepEqual(item.children.map(c => c.textContent), ['◆ ', '<img src=x onerror=alert(1)>', '<script>unsafe</script>', 'Awarded: 2026-11-23T12:00:00Z']);
    assert.ok(item.children.every(c => !Object.hasOwn(c, 'innerHTML') && !Object.hasOwn(c, 'src') && !Object.hasOwn(c, 'href')));
});
test('missing optional metadata uses only a neutral badge label', async () => {
    const ui = setup(async () => response({state: 'AVAILABLE', text: 'Awarded', badges: [{badgeIri: 'urn:badge:first'}]}));
    await ui.select('project B');
    assert.equal(ui.list.children[0].children[1].textContent, 'GamiRecord badge');
    assert.equal(ui.list.children[0].children.length, 2);
});
test('empty, missing email, missing settings and unavailable remain distinct', async () => {
    for (const state of ['EMPTY', 'MISSING_EMAIL', 'MISSING_CONFIGURATION', 'UNAVAILABLE']) {
        const ui = setup(async () => response({state, text: state, badges: []}));
        await ui.select('project B');
        assert.equal(ui.status.dataset.state, state);
        assert.equal(ui.list.children.length, 0);
    }
});
test('disabled projects display an explicit response and an empty selector never makes a request', async () => {
    let calls = 0;
    const ui = setup(async () => { calls++; return response({state: 'DISABLED', text: 'Integration disabled', badges: []}); });
    await ui.select('disabled project');
    assert.equal(calls, 1); // Local Jenkins endpoint, which does not call GamiRecord when disabled.
    assert.equal(ui.section.hidden, false);
    assert.equal(ui.status.dataset.state, 'DISABLED');
    await ui.select('');
    assert.equal(calls, 1);
    assert.equal(ui.status.dataset.state, 'MISSING_CONFIGURATION');
    assert.equal(setup(async () => { calls++; }, true).select('project B'), undefined);
});
test('HTTP, connection and malformed results never become empty success', async () => {
    for (const fetch of [async () => ({ok: false}), async () => {throw new Error('offline');},
        async () => response({}), async () => response({state: 'AVAILABLE', text: 'ok', badges: []}),
        async () => response({state: 'AVAILABLE', text: 'ok', badges: [{badgeIri: 'urn:first', name: 42}]})]) {
        const ui = setup(fetch);
        await ui.select('project B');
        assert.equal(ui.status.dataset.state, 'UNAVAILABLE');
        assert.equal(ui.list.children.length, 0);
    }
});
test('late responses from a previous selected project cannot overwrite the current view', async () => {
    let firstResolve;
    let firstSignal;
    const ui = setup((url, options) => {
        if (url.endsWith('projectName=project%20B')) return Promise.resolve(response({state: 'EMPTY', text: 'B empty', badges: []}));
        firstSignal = options.signal;
        return new Promise(resolve => { firstResolve = resolve; });
    });
    const first = ui.select('folder/project A');
    await ui.select('project B');
    assert.equal(firstSignal.aborted, true);
    firstResolve(response({state: 'AVAILABLE', text: 'Old A badge', badges: [{badgeIri: 'urn:first', name: 'Old'}]}));
    await first;
    assert.equal(ui.status.textContent, 'B empty');
    assert.equal(ui.list.children.length, 0);
});
