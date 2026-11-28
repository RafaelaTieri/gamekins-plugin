const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const code = fs.readFileSync(path.join(__dirname, '../../main/webapp/scripts/GameUserPropertyIndex.js'), 'utf8');

function setup(value) {
    const events = [], handlers = {};
    const projects = {value, dataset: {jobBaseUrl: '/jenkins/job/'},
        addEventListener(name, handler) { handlers[name] = handler; }};
    const link = {removeAttribute(name) { delete this[name]; }};
    // No jQuery, fetch, achievement containers or legacy API is provided.
    vm.runInNewContext(code, {document: {
        addEventListener(name, handler) { assert.equal(name, 'DOMContentLoaded'); handler(); },
        getElementById(id) { return {projects, projectLink: link}[id]; },
        dispatchEvent(event) { events.push(event); }
    }, CustomEvent: class { constructor(type, options) { this.type = type; this.detail = options.detail; } }});
    return {projects, link, events, change(project) { projects.value = project; handlers.change(); }};
}

test('initial selection and nested project links work without any local achievement elements', () => {
    const ui = setup('folder A/project #1');
    assert.equal(ui.link.href, '/jenkins/job/folder%20A/job/project%20%231/leaderboard/');
    assert.equal(ui.link.hidden, false);
    assert.equal(ui.events[0].type, 'gamekins:project-selected');
    assert.equal(ui.events[0].detail.projectName, 'folder A/project #1');
});

test('changing project emits the external badge event and updates navigation', () => {
    const ui = setup('first');
    ui.change('second');
    assert.equal(ui.link.href, '/jenkins/job/second/leaderboard/');
    assert.equal(ui.events.length, 2);
    assert.equal(ui.events[1].detail.projectName, 'second');
});

test('no participating project removes navigation and emits an empty selection', () => {
    const ui = setup('first');
    ui.change('');
    assert.equal(ui.link.hidden, true);
    assert.equal(Object.hasOwn(ui.link, 'href'), false);
    assert.equal(ui.events[1].detail.projectName, '');
});
