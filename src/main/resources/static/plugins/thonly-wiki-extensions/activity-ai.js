(function () {
    'use strict';
    var dialog = document.getElementById('thonly-ai-dialog');
    var config = document.getElementById('thonly-ai-config');
    if (config) config.addEventListener('click', function () {
        location.href = (window.mw && mw.config.get('wgArticlePath') || '/wiki/$1').replace('$1', encodeURIComponent('特殊:AI管理'));
    });
    if (!dialog) return;
    var BASE = '/api/thonly-activity/ai';
    var labels = {}, session = null, dirty = false, busy = false, images = [], opener;
    dialog.querySelectorAll('[data-ai-label]').forEach(function (el) { labels[el.dataset.aiLabel] = el.textContent; });
    function t(key) { return labels[key] || key; }
    function el(id) { return document.getElementById('thonly-ai-' + id); }
    function node(tag, value, className) {
        var item = document.createElement(tag);
        if (value != null) item.textContent = value;
        if (className) item.className = className;
        return item;
    }
    function button(label, action) {
        var item = node('button', label, 'wiki-button'); item.type = 'button'; item.addEventListener('click', action); return item;
    }
    function status(value) { el('status').textContent = value || ''; }
    function year() { return Number(document.querySelector('table.thonly-excel').dataset.year); }
    async function request(path, data) {
        var response = await fetch(BASE + path, {method: data ? 'POST' : 'GET', credentials: 'same-origin', cache: 'no-store',
            headers: {'Content-Type': 'application/json', 'X-Requested-With': 'XMLHttpRequest'}, body: data ? JSON.stringify(data) : undefined});
        var result = await response.json().catch(function () { return {}; });
        if (!response.ok) throw new Error(result.message || 'HTTP ' + response.status);
        return result;
    }
    function approvedCount() { return Array.from(el('result').querySelectorAll('[data-approve]')).filter(function (i) { return i.checked; }).length; }
    function controls() {
        ['organize', 'new', 'reload', 'save-review', 'apply', 'sessions', 'text', 'images'].forEach(function (id) { el(id).disabled = busy; });
        el('save-review').disabled = busy || !session || !dirty;
        el('apply').disabled = busy || !session || approvedCount() === 0;
        el('apply').textContent = t('apply') + ' (' + approvedCount() + ')';
        dialog.querySelectorAll('.thonly-ai-proposal input,.thonly-ai-proposal select').forEach(function (input) {
            input.disabled = busy || input.closest('.thonly-ai-proposal').dataset.applied === 'true';
        });
    }
    async function run(action) {
        if (busy) return;
        busy = true; controls();
        try { await action(); } catch (error) { status(error.message); }
        finally { busy = false; controls(); }
    }
    async function list() {
        var rows = await request('/sessions?year=' + year());
        el('sessions').replaceChildren(node('option', t('chooseSession')));
        el('sessions').firstChild.value = '';
        rows.forEach(function (row) {
            var option = node('option', row.title + ' · ' + new Date(row.updated_at).toLocaleString());
            option.value = row.id; el('sessions').appendChild(option);
        });
        el('sessions').value = session ? session.id : '';
    }
    async function save() {
        if (!dirty || !session) return;
        var decisions = [];
        el('result').querySelectorAll('.thonly-ai-proposal').forEach(function (card) {
            if (card.dataset.applied === 'true') return;
            var fields = {};
            card.querySelectorAll('[data-field]').forEach(function (input) { fields[input.dataset.field] = input.value; });
            decisions.push({key: card.dataset.key, revision: Number(card.dataset.revision), fields: fields,
                approved: card.querySelector('[data-approve]').checked, rejected: card.querySelector('[data-reject]').checked});
        });
        session = await request('/sessions/' + session.id + '/review', {version: session.version, decisions: decisions});
        dirty = false; render(); status(t('saved'));
    }
    function date(value) { return new Date(value).toLocaleString(document.documentElement.lang || undefined); }
    function imagePreview(image, parent) {
        var preview = node('img'); preview.src = 'data:' + image.mediaType + ';base64,' + image.data;
        preview.alt = t('images'); preview.loading = 'lazy'; parent.appendChild(preview);
    }
    function render() {
        el('meta').textContent = session ? session.year + ' · ' + session.owner + ' · v' + session.version : '';
        var turns = el('turns'); turns.replaceChildren();
        (session ? session.turns : []).forEach(function (turn) {
            var item = node('article'); item.appendChild(node('strong', turn.actor + ' · ' + date(turn.at) + ' · ' + turn.model + ' · ' + t(turn.outcome)));
            item.appendChild(node('p', turn.text));
            (turn.images || []).forEach(function (image) { imagePreview(image, item); });
            (turn.warnings || []).forEach(function (warning) { item.appendChild(node('p', warning, 'thonly-ai-warning')); });
            if (turn.error) item.appendChild(node('p', turn.error, 'thonly-ai-warning'));
            var raw = node('details'); raw.appendChild(node('summary', t('modelReply'))); raw.appendChild(node('pre', turn.reply)); item.appendChild(raw);
            turns.appendChild(item);
        });
        var result = el('result'); result.replaceChildren();
        if (!session || !session.proposals.length) result.appendChild(node('p', t('empty')));
        (session ? session.proposals : []).forEach(function (p) {
            var applied = p.state === 'applied';
            var card = node(applied ? 'details' : 'article', null, 'thonly-ai-proposal'); card.dataset.key = p.key; card.dataset.revision = p.revision;
            card.dataset.applied = String(applied);
            if (applied && p.type === 'query') card.open = true;
            card.appendChild(node(applied ? 'summary' : 'h4', t(p.type) + ' · ' + (p.fields.name || '#' + p.targetId) + ' · ' + t(p.state)));
            if (p.reason) card.appendChild(node('p', p.reason));
            if (p.error && !applied) card.appendChild(node('p', p.error, 'thonly-ai-warning'));
            if ((p.manualFields || []).length) card.appendChild(node('p', t('manual') + ': ' + p.manualFields.map(t).join('、'), 'wiki-hint'));
            var grid = node('div', null, 'thonly-ai-fields');
            ['category', 'status', 'name', 'region', 'date', 'qq'].forEach(function (field) {
                var label = node('label'); label.appendChild(node('span', t(field)));
                var before = p.before[field] || '', value = p.fields[field] || '';
                if (p.type === 'update' || p.type === 'delete') label.appendChild(node('span', t('before') + ': ' + (before || '—'), 'thonly-ai-before'));
                if (p.type === 'delete' || applied) label.appendChild(node('span', value || '—'));
                else {
                    var input = node(field === 'category' && p.type !== 'query' ? 'select' : 'input');
                    if (input.tagName === 'SELECT') ['tho', 'thp', 'school', 'live'].forEach(function (v) {
                        var option = node('option', v.toUpperCase()); option.value = v; input.appendChild(option);
                    });
                    input.value = value; input.dataset.field = field; input.maxLength = field === 'name' ? 200 : 100;
                    if (before !== value && p.type === 'update') label.classList.add('thonly-ai-changed');
                    label.appendChild(input);
                }
                grid.appendChild(label);
            });
            card.appendChild(grid);
            if (applied) card.appendChild(node('p', p.appliedBy + ' · ' + date(p.appliedAt) + (p.resultId ? ' · #' + p.resultId : '')));
            else {
                var choices = node('div', null, 'thonly-ai-actions');
                [['approve', 'approved', p.approved], ['reject', 'reject', p.state === 'rejected']].forEach(function (choice) {
                    var label = node('label'); var check = node('input'); check.type = 'checkbox'; check.checked = choice[2]; check.dataset[choice[0]] = '';
                    label.appendChild(check); label.appendChild(node('span', t(choice[1]))); choices.appendChild(label);
                });
                card.appendChild(choices);
            }
            if (p.results) {
                var output = node('div'); output.appendChild(node('p', t('queryResults') + ': ' + p.results.length));
                p.results.forEach(function (row) { output.appendChild(node('p', '#' + row.id + ' · ' + row.name + ' · ' + row.region + ' · ' + row.date + ' · ' + row.status + ' · ' + row.qq)); });
                card.appendChild(output);
            }
            result.appendChild(card);
        });
        var audit = el('audit'); audit.replaceChildren();
        (session ? session.audit : []).slice().reverse().forEach(function (entry) {
            var detail = node('details'); detail.appendChild(node('summary', date(entry.at) + ' · ' + entry.actor + ' · ' + t(entry.action)));
            detail.appendChild(node('pre', JSON.stringify(entry.detail, null, 2))); audit.appendChild(detail);
        });
        controls();
    }
    el('result').addEventListener('input', function (event) {
        var card = event.target.closest('.thonly-ai-proposal'); if (!card) return;
        var approve = card.querySelector('[data-approve]'), reject = card.querySelector('[data-reject]');
        if (event.target.hasAttribute('data-field')) { approve.checked = false; reject.checked = false; }
        if (event.target === approve && approve.checked) reject.checked = false;
        if (event.target === reject && reject.checked) approve.checked = false;
        dirty = true; status(t('unsaved')); controls();
    });
    function attachments() {
        el('attachments').replaceChildren();
        images.forEach(function (image, index) {
            var item = node('div'); imagePreview(image, item);
            item.appendChild(button(t('removeImage'), function () { if (!busy) { images.splice(index, 1); attachments(); } }));
            el('attachments').appendChild(item);
        });
    }
    el('images').addEventListener('change', function () { var files = Array.from(this.files); this.value = ''; run(async function () {
        if (images.length + files.length > 8) throw new Error(t('imageLimit'));
        var added = [];
        for (var file of files) {
            if (!['image/png', 'image/jpeg'].includes(file.type) || file.size > 2 * 1024 * 1024) throw new Error(t('imageLimit'));
            var data = await new Promise(function (resolve, reject) {
                var reader = new FileReader(); reader.onload = function () { resolve(reader.result.split(',')[1]); }; reader.onerror = reject; reader.readAsDataURL(file);
            });
            added.push({mediaType: file.type, data: data});
        }
        images = images.concat(added); attachments();
    }); });
    el('organize').addEventListener('click', function () { run(async function () {
        await save();
        if (!el('text').value.trim() && !images.length) throw new Error(t('inputEmpty'));
        if (!session) session = await request('/sessions', {year: year()});
        status(t('analyzing'));
        session = await request('/sessions/' + session.id + '/analyze', {version: session.version, text: el('text').value, images: images});
        el('text').value = ''; images = []; attachments(); dirty = false; render(); await list();
        var last = session.turns[session.turns.length - 1]; status(last.error || t('analyzed'));
    }); });
    el('save-review').addEventListener('click', function () { run(save); });
    el('apply').addEventListener('click', function () { run(async function () {
        await save();
        session = await request('/sessions/' + session.id + '/apply', {version: session.version}); render(); status(t('appliedMessage'));
        if (window.ThonlyActivity) await window.ThonlyActivity.refresh();
    }); });
    el('new').addEventListener('click', function () { run(async function () {
        await save(); session = await request('/sessions', {year: year()}); render(); await list(); status('');
    }); });
    el('sessions').addEventListener('change', function () { var id = this.value; run(async function () {
        await save(); session = id ? await request('/sessions/' + id) : null; render(); status('');
    }); });
    el('reload').addEventListener('click', function () { run(async function () {
        // A conflict leaves the draft visible. Explicit reload is the user's choice to discard it.
        if (session) session = await request('/sessions/' + session.id); dirty = false; render(); await list(); status('');
    }); });
    var open = document.getElementById('thonly-ai-import');
    if (open) open.addEventListener('click', function () { opener = open; dialog.hidden = false; run(async function () {
        var settings = await request('/config'); el('upload-label').hidden = !settings.images;
        el('image-hint').textContent = t(settings.images ? 'imageLimit' : 'imageDisabled');
        if (session && session.year !== year()) { await save(); session = null; }
        await list(); if (!dirty) render(); el('text').focus();
    }); });
    function hide() { dialog.hidden = true; if (opener) opener.focus(); }
    function close() {
        if (busy) { if (!dirty) hide(); return; }
        run(async function () { await save(); hide(); });
    }
    dialog.querySelectorAll('.wiki-dialog-close,.thonly-ai-cancel').forEach(function (b) { b.addEventListener('click', close); });
    dialog.addEventListener('click', function (event) { if (event.target === dialog) close(); });
    dialog.addEventListener('keydown', function (event) {
        if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); close(); }
        if (event.key === 'Tab') {
            var items = Array.from(dialog.querySelectorAll('button:not(:disabled),input:not(:disabled),select:not(:disabled),textarea:not(:disabled),summary'))
                .filter(function (item) { return item.getClientRects().length; });
            var first = items[0], last = items[items.length - 1];
            if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus(); }
            if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
        }
    });
    window.addEventListener('beforeunload', function (event) { if (dirty || el('text').value || images.length) { event.preventDefault(); event.returnValue = ''; } });
})();
