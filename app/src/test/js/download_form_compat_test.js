'use strict';

const assert = require('assert');
const fs = require('fs');
const vm = require('vm');
const source = fs.readFileSync(require('path').join(__dirname, '../../main/assets/download_form_compat.js'), 'utf8');

class Element {
  constructor(tag, attrs = {}) {
    this.tagName = tag.toUpperCase(); this.attrs = { ...attrs }; this.parentNode = null;
    this.id = attrs.id || ''; this.name = attrs.name || ''; this.action = attrs.action || '';
  }
  getAttribute(key) { return Object.prototype.hasOwnProperty.call(this.attrs, key) ? this.attrs[key] : null; }
  setAttribute(key, value) { this.attrs[key] = String(value); }
  removeAttribute(key) { delete this.attrs[key]; }
  hasAttribute(key) { return Object.prototype.hasOwnProperty.call(this.attrs, key); }
}

const handlers = {}, timers = [], calls = [];
const download = new Element('form', { id: 'download-app', action: '/generate-download-link', method: 'post' });
const unrelated = new Element('form', { id: 'contact', action: '/contact', method: 'post' });
const declared = new Element('form', { id: 'download-explicit', action: '/generate-download-link', target: '_self' });
const anchor = new Element('a', { href: '#', onclick: "document.getElementById('download-app').submit();" });
const document = {
  addEventListener(type, callback, capture) { (handlers[type] ||= []).push({ callback, capture }); },
  getElementById(id) { return ({ 'download-app': download, contact: unrelated, 'download-explicit': declared })[id] || null; }
};
function nativeSubmit() {
  calls.push({ form: this, targetDuringSubmit: this.getAttribute('target'), action: this.getAttribute('action'), method: this.getAttribute('method') });
}
const window = { setTimeout(fn) { timers.push(fn); }, HTMLFormElement: { prototype: { submit: nativeSubmit } } };
vm.runInNewContext(source, { window, document });
const wrappedSubmit = window.HTMLFormElement.prototype.submit;
vm.runInNewContext(source, { window, document });
assert.strictEqual(window.HTMLFormElement.prototype.submit, wrappedSubmit, 'the shim is idempotent');
assert.strictEqual(handlers.click.length, 2);
function flushTimers() { while (timers.length) timers.shift()(); }
function dispatch(type, target, trusted = true, betweenPhases) {
  const event = { type, target, isTrusted: trusted, prevented: false, stopped: false,
    preventDefault() { this.prevented = true; }, stopPropagation() { this.stopped = true; } };
  for (const h of handlers[type] || []) if (h.capture) h.callback(event);
  if (betweenPhases) betweenPhases();
  for (const h of handlers[type] || []) if (!h.capture) h.callback(event);
  return event;
}

// The site's actual inline onclick must run once and the # default must not scroll.
for (let i = 0; i < 2; i++) {
  const before = calls.length;
  const click = dispatch('click', anchor, true, () => wrappedSubmit.call(download));
  assert.strictEqual(calls.length, before + 1);
  assert.strictEqual(click.prevented, true); assert.strictEqual(click.stopped, false);
  assert.strictEqual(calls.at(-1).targetDuringSubmit, '_blank');
  assert.strictEqual(calls.at(-1).action, '/generate-download-link');
  assert.strictEqual(calls.at(-1).method, 'post');
  assert.strictEqual(download.hasAttribute('target'), false);
  flushTimers();
}
// Timer-driven or synthetic submissions are not modified.
wrappedSubmit.call(download);
assert.strictEqual(calls.at(-1).targetDuringSubmit, null);
dispatch('click', anchor, false, () => wrappedSubmit.call(download));
assert.strictEqual(calls.at(-1).targetDuringSubmit, null);
flushTimers();
// Explicit targets and unrelated forms retain their original behavior.
dispatch('click', anchor, true, () => wrappedSubmit.call(declared));
assert.strictEqual(calls.at(-1).targetDuringSubmit, '_self');
dispatch('click', anchor, true, () => wrappedSubmit.call(unrelated));
assert.strictEqual(calls.at(-1).targetDuringSubmit, null); flushTimers();
// Native submit event path keeps _blank until the browser processes its default action.
const eventForm = new Element('form', { name: 'download-link', action: '/generate-download-link', method: 'post' });
dispatch('click', anchor, true, () => dispatch('submit', eventForm));
assert.strictEqual(eventForm.getAttribute('target'), '_blank'); flushTimers();
assert.strictEqual(eventForm.hasAttribute('target'), false);
const ordinary = new Element('form', { action: '/search' });
dispatch('click', anchor, true, () => dispatch('submit', ordinary));
assert.strictEqual(ordinary.hasAttribute('target'), false); flushTimers();
console.log('download_form_compat: all assertions passed');
