const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const code = fs.readFileSync(path.join(__dirname, '../../main/webapp/scripts/GamiRecordRanking.js'), 'utf8');

function element() {
    return {textContent: '', children: [], dataset: {}, hidden: true,
        appendChild(child) { this.children.push(child); },
        replaceChildren(fragment) { this.children = fragment ? fragment.children : []; }};
}
async function run(data, options = {}) {
    const status = element(), table = element(), rows = element();
    status.dataset.queryUrl = '/jenkins/job/demo/leaderboard/gamiRecordRanking';
    let completion;
    let requests = 0;
    vm.runInNewContext(code, {document: {
        addEventListener(event, handler) { assert.equal(event, 'DOMContentLoaded'); completion = handler(); },
        getElementById(id) { return options.absent ? null : ({'gamirecord-ranking-status': status,
            'gamirecord-ranking-table': table, 'gamirecord-ranking-rows': rows})[id]; },
        createDocumentFragment: element, createElement: element
    }, fetch: async (url, settings) => {
        requests++;
        assert.equal(url, status.dataset.queryUrl);
        assert.equal(settings.credentials, 'same-origin');
        assert.equal(settings.cache, 'no-store');
        if (options.offline) throw new Error('offline');
        return {ok: options.ok !== false, json: async () => ({status: 'ok', data})};
    }, AbortController, setTimeout, clearTimeout});
    await completion;
    return {status, table, rows, requests};
}

test('renders project ranking positions, names and scores as text without parsing HTML', async () => {
    const result = await run({state: 'AVAILABLE', text: 'Project top 10', entries: [
        {position: 1, name: '<img src=x onerror=alert(1)>', points: 2},
        {position: 2, name: 'Second', points: 0}]});
    assert.equal(result.table.hidden, false);
    assert.equal(result.rows.children.length, 2);
    assert.deepEqual(result.rows.children[0].children.map(c => c.textContent), ['1', '<img src=x onerror=alert(1)>', '2']);
    assert.ok(result.rows.children.every(row => row.children.every(c => !Object.hasOwn(c, 'innerHTML'))));
});
test('empty, missing settings and unavailable are distinct states with no table', async () => {
    for (const state of ['EMPTY', 'MISSING_PROJECT', 'MISSING_CONFIGURATION', 'UNAVAILABLE', 'DISABLED']) {
        const result = await run({state, text: state, entries: []});
        assert.equal(result.status.dataset.state, state);
        assert.equal(result.status.textContent, state);
        assert.equal(result.table.hidden, true);
    }
});
test('HTTP, connection and incompatible responses become unavailable, never empty', async () => {
    for (const [data, options] of [[{}, {}], [null, {}], [{}, {ok: false}], [{}, {offline: true}],
        [{state: 'AVAILABLE', text: 'ok', entries: []}, {}],
        [{state: 'AVAILABLE', text: 'ok', entries: [{position: 2, name: 'bad', points: 1}]}, {}],
        [{state: 'AVAILABLE', text: 'ok', entries: [{position: 1, name: 'bad', points: '2'}]}, {}]]) {
        const result = await run(data, options);
        assert.equal(result.status.dataset.state, 'UNAVAILABLE');
        assert.equal(result.table.hidden, true);
        assert.equal(result.rows.children.length, 0);
    }
});
test('disabled page without ranking elements makes no remote request', async () => {
    assert.equal((await run(null, {absent: true})).requests, 0);
});

test('API positions and order are preserved rather than alphabetically ranking participants', async () => {
    const result = await run({state: 'AVAILABLE', text: 'Project top 10', entries: [
        {position: 1, name: 'Zeta', points: 50}, {position: 2, name: 'Alpha', points: 4}]});
    assert.deepEqual(result.rows.children.map(row => row.children.map(cell => cell.textContent)),
        [['1', 'Zeta', '50'], ['2', 'Alpha', '4']]);
});

test('a limited response creates only API rows, with no zero-point rows for other participants', async () => {
    const result = await run({state: 'AVAILABLE', text: 'Project top 10', entries: [
        {position: 1, name: 'Returned participant', points: 7}]});
    assert.equal(result.rows.children.length, 1);
    assert.deepEqual(result.rows.children[0].children.map(cell => cell.textContent), ['1', 'Returned participant', '7']);
});
