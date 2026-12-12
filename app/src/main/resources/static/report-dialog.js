/*
 * The Ctrl+K report dialog: three fields, an optional picture, and a rectangle.
 *
 * The design goal is that filing a report costs less than describing it would: the situation is
 * already collected (report.js), so a person writes one line, optionally pastes a screenshot and
 * drags a box over the part that is wrong. Everything else is measured.
 *
 * The image never leaves the page until submit; the region is stored in the *image's* pixel
 * coordinates, not the on-screen ones, so the same report is readable on any display.
 */
(function () {
  var state = { image: null, region: null, dragging: null, scale: 1, kind: 'bug' };

  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }

  function build() {
    if (document.getElementById('report-dialog')) return;

    var wrap = el('div', 'report-overlay');
    wrap.id = 'report-overlay';
    wrap.hidden = true;

    var box = el('div', 'report-box');
    box.id = 'report-dialog';
    box.setAttribute('role', 'dialog');
    box.setAttribute('aria-modal', 'true');

    var head = el('div', 'report-head');
    head.appendChild(el('strong', null, 'Report a problem or an idea'));
    var close = el('button', 'report-close', '×');
    close.type = 'button';
    close.setAttribute('aria-label', 'Close');
    close.addEventListener('click', hide);
    head.appendChild(close);
    box.appendChild(head);

    var kind = el('select', 'report-kind');
    kind.id = 'report-kind';
    kind.setAttribute('aria-label', 'Kind of report');
    [['bug', 'Bug'], ['feature', 'Feature'], ['question', 'Question']].forEach(function (k) {
      var o = el('option', null, k[1]);
      o.value = k[0];
      kind.appendChild(o);
    });
    kind.addEventListener('change', function () { state.kind = kind.value; });
    box.appendChild(kind);

    var title = el('input', 'report-title');
    title.id = 'report-title';
    title.type = 'text';
    title.placeholder = 'One line: what is wrong, or what should exist';
    title.setAttribute('aria-label', 'Title');
    title.maxLength = 200;
    box.appendChild(title);

    var body = el('textarea', 'report-body');
    body.id = 'report-body';
    body.placeholder = 'Anything else worth knowing (optional). The state, trace and viewport are attached automatically.';
    body.rows = 3;
    body.setAttribute('aria-label', 'Details');
    box.appendChild(body);

    var shotRow = el('div', 'report-shot-row');
    var file = el('input', 'report-file');
    file.id = 'report-file';
    file.type = 'file';
    file.accept = 'image/png,image/jpeg';
    file.addEventListener('change', function () {
      if (file.files && file.files[0]) loadImage(file.files[0]);
    });
    shotRow.appendChild(file);
    shotRow.appendChild(el('span', 'report-hint', 'or paste a screenshot (Ctrl+V) — then drag a box over the part that is wrong'));
    box.appendChild(shotRow);

    var canvasWrap = el('div', 'report-canvas-wrap');
    canvasWrap.hidden = true;
    var canvas = el('canvas', 'report-canvas');
    canvas.id = 'report-canvas';
    canvasWrap.appendChild(canvas);
    box.appendChild(canvasWrap);

    var status = el('div', 'report-status');
    status.id = 'report-status';
    box.appendChild(status);

    var actions = el('div', 'report-actions');
    var cancel = el('button', 'report-cancel', 'Cancel');
    cancel.type = 'button';
    cancel.addEventListener('click', hide);
    var send = el('button', 'report-send', 'Send report');
    send.type = 'button';
    send.id = 'report-send';
    send.addEventListener('click', submit);
    actions.appendChild(cancel);
    actions.appendChild(send);
    box.appendChild(actions);

    wrap.appendChild(box);
    wrap.addEventListener('click', function (e) { if (e.target === wrap) hide(); });
    document.body.appendChild(wrap);

    canvas.addEventListener('mousedown', startDrag);
    canvas.addEventListener('mousemove', moveDrag);
    canvas.addEventListener('mouseup', endDrag);
    document.addEventListener('paste', onPaste);
    document.addEventListener('keydown', function (e) {
      if (e.key === 'Escape' && !wrap.hidden) hide();
    });
  }

  function show(kind) {
    build();
    state = { image: null, region: null, dragging: null, scale: 1, kind: kind || 'bug' };
    var kindEl = document.getElementById('report-kind');
    kindEl.value = state.kind;
    document.getElementById('report-title').value = '';
    document.getElementById('report-body').value = '';
    document.getElementById('report-status').textContent = '';
    var wrapEl = document.querySelector('.report-canvas-wrap');
    wrapEl.hidden = true;
    document.getElementById('report-overlay').hidden = false;
    document.getElementById('report-title').focus();
    // W1.4: if the agent proposed a draft, the form arrives filled — the person reads and approves it.
    fetch('/api/reports/draft', { headers: { 'Accept': 'application/json' } })
      .then(function (r) { return r.status === 200 ? r.json() : null; })
      .then(function (d) {
        if (!d || !d.title) return;
        var kindEl = document.getElementById('report-kind');
        if (d.kind && kindEl) kindEl.value = d.kind;
        document.getElementById('report-title').value = d.title || '';
        document.getElementById('report-body').value = d.body || '';
        var status = document.getElementById('report-status');
        if (status) {
          status.textContent = 'Filled in by the agent — check it, then send. Nothing is filed until you do.';
        }
      })
      .catch(function () { /* no draft is the normal case */ });
  }

  function hide() {
    var overlay = document.getElementById('report-overlay');
    if (overlay) overlay.hidden = true;
  }

  function onPaste(e) {
    var overlay = document.getElementById('report-overlay');
    if (!overlay || overlay.hidden) return;
    var items = (e.clipboardData && e.clipboardData.items) || [];
    for (var i = 0; i < items.length; i++) {
      if (items[i].type && items[i].type.indexOf('image/') === 0) {
        var blob = items[i].getAsFile();
        if (blob) {
          loadImage(blob);
          e.preventDefault();
          return;
        }
      }
    }
  }

  function loadImage(blob) {
    var url = URL.createObjectURL(blob);
    var img = new Image();
    img.onload = function () {
      state.image = blob;
      var canvas = document.getElementById('report-canvas');
      var wrap = document.querySelector('.report-canvas-wrap');
      var maxW = 640;
      state.scale = Math.min(1, maxW / img.width);
      canvas.width = Math.round(img.width * state.scale);
      canvas.height = Math.round(img.height * state.scale);
      var ctx = canvas.getContext('2d');
      ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
      canvas.dataset.ready = '1';
      wrap.hidden = false;
      document.getElementById('report-status').textContent =
        'Drag a box over the part that is wrong (optional).';
      URL.revokeObjectURL(url);
    };
    img.src = url;
  }

  function point(e, canvas) {
    var r = canvas.getBoundingClientRect();
    return { x: Math.round(e.clientX - r.left), y: Math.round(e.clientY - r.top) };
  }

  function startDrag(e) {
    var canvas = e.currentTarget;
    if (!canvas.dataset.ready) return;
    var p = point(e, canvas);
    state.dragging = { x0: p.x, y0: p.y, x1: p.x, y1: p.y };
    redraw();
  }

  function moveDrag(e) {
    if (!state.dragging) return;
    var p = point(e, e.currentTarget);
    state.dragging.x1 = p.x;
    state.dragging.y1 = p.y;
    redraw();
  }

  function endDrag() {
    if (!state.dragging) return;
    var d = state.dragging;
    var x = Math.min(d.x0, d.x1), y = Math.min(d.y0, d.y1);
    var w = Math.abs(d.x1 - d.x0), h = Math.abs(d.y1 - d.y0);
    state.dragging = null;
    if (w < 8 || h < 8) {           // a click is not a box
      state.region = null;
      redraw();
      return;
    }
    state.region = {
      x: Math.round(x / state.scale), y: Math.round(y / state.scale),
      w: Math.round(w / state.scale), h: Math.round(h / state.scale)
    };
    redraw();
  }

  function redraw() {
    var canvas = document.getElementById('report-canvas');
    if (!state.image) return;
    var ctx = canvas.getContext('2d');
    var img = new Image();
    img.onload = function () {
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
      var box = state.dragging;
      if (!box && state.region) {
        box = { x0: state.region.x * state.scale, y0: state.region.y * state.scale,
                x1: (state.region.x + state.region.w) * state.scale,
                y1: (state.region.y + state.region.h) * state.scale };
      }
      if (box) {
        var x = Math.min(box.x0, box.x1), y = Math.min(box.y0, box.y1);
        ctx.strokeStyle = '#ff3b30';
        ctx.lineWidth = 2;
        ctx.strokeRect(x, y, Math.abs(box.x1 - box.x0), Math.abs(box.y1 - box.y0));
        ctx.fillStyle = 'rgba(255,59,48,0.12)';
        ctx.fillRect(x, y, Math.abs(box.x1 - box.x0), Math.abs(box.y1 - box.y0));
      }
    };
    img.src = URL.createObjectURL(state.image);
  }

  function csrf() {
    var m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return m ? decodeURIComponent(m[1]) : '';
  }

  function submit() {
    var title = document.getElementById('report-title').value.trim();
    var status = document.getElementById('report-status');
    if (!title) {
      status.textContent = 'A title is required — one line is enough.';
      document.getElementById('report-title').focus();
      return;
    }
    var fields = {
      kind: document.getElementById('report-kind').value,
      title: title,
      body: document.getElementById('report-body').value.trim(),
      region: state.region
    };
    var collected = window.agenticReport ? window.agenticReport.collect() : {};
    for (var k in fields) {
      if (fields[k] !== null && fields[k] !== undefined) collected[k] = fields[k];
    }
    status.textContent = 'Sending…';

    if (state.image) {
      var form = new FormData();
      form.append('meta', JSON.stringify(collected));
      form.append('shot', state.image, 'report.png');
      fetch('/api/reports/upload', { method: 'POST', credentials: 'same-origin',
        headers: { 'X-XSRF-TOKEN': csrf() }, body: form })
        .then(function (r) { return r.json(); })
        .then(done, failed);
    } else {
      fetch('/api/reports', { method: 'POST', credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrf() },
        body: JSON.stringify(collected) })
        .then(function (r) { return r.json(); })
        .then(done, failed);
    }
  }

  function done(res) {
    var status = document.getElementById('report-status');
    if (res && res.ok) {
      status.textContent = 'Saved as ' + res.id + '. Thank you — the state went with it.';
      document.getElementById('report-title').value = '';
      document.getElementById('report-body').value = '';
      setTimeout(hide, 2200);
    } else {
      status.textContent = 'Not saved: ' + ((res && res.errors) ? res.errors.join('; ') : 'unknown error');
    }
  }

  function failed() {
    document.getElementById('report-status').textContent = 'Not saved: the request failed.';
  }

  window.openReportDialog = function (kind) { show(kind); };
})();
