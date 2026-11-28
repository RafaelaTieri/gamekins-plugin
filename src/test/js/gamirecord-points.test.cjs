const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const code = fs.readFileSync(path.join(__dirname, '../../main/webapp/scripts/GamiRecordPoints.js'), 'utf8');

function run(cells, fetch) {
    vm.runInNewContext(code, {document: {
        addEventListener(event, handler) { assert.equal(event, 'DOMContentLoaded'); handler(); },
        querySelectorAll() { return cells; }
    }, fetch, AbortController, setTimeout, clearTimeout});
}
function cell(id = 'participant') {
    return {textContent: 'Loading...', dataset: {userId: id, queryUrl: '/jenkins/job/demo/leaderboard/gamiRecordPoints'}};
}
async function finished(cells) {
    for (let i = 0; i < 100; i++) {
        if (cells.every(c => c.textContent !== 'Loading...')) return;
        await new Promise(resolve => setTimeout(resolve, 5));
    }
    assert.fail('UI cells did not finish');
}

test('renders available, missing email and unavailable values using textContent', async () => {
    const cells = [cell('available'), cell('missing'), cell('unavailable')];
    run(cells, async url => ({ok: true, json: async () => ({status: 'ok', data:
        url.endsWith('userId=available') ? {state: 'AVAILABLE', text: '4'} :
        url.endsWith('userId=missing') ? {state: 'MISSING_EMAIL', text: 'No email configured'} :
        {state: 'UNAVAILABLE', text: 'Unavailable'}})}));
    await finished(cells);
    assert.deepEqual(cells.map(c => c.textContent), ['4', 'No email configured', 'Unavailable']);
    assert.equal(cells[2].dataset.state, 'UNAVAILABLE');
    assert.ok(cells.every(c => !Object.hasOwn(c, 'innerHTML')));
});

test('failed or malformed Jenkins responses never appear as zero', async () => {
    for (const response of [{ok: false}, {ok: true, json: async () => ({})}]) {
        const cells = [cell()];
        run(cells, async () => response);
        await finished(cells);
        assert.equal(cells[0].textContent, 'Unavailable');
    }
});

test('encodes the Jenkins user ID and limits concurrent requests to four', async () => {
    const cells = Array.from({length: 9}, (_, i) => cell(`user ${i}+`));
    let active = 0;
    let maximum = 0;
    run(cells, async (url, options) => {
        assert.match(url, /userId=user%20\d%2B$/);
        assert.equal(options.credentials, 'same-origin');
        maximum = Math.max(maximum, ++active);
        await new Promise(resolve => setTimeout(resolve, 5));
        --active;
        return {ok: true, json: async () => ({status: 'ok', data: {state: 'AVAILABLE', text: '4'}})};
    });
    await finished(cells);
    assert.equal(maximum, 4);
});
