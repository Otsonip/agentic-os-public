/*
 * Time travel for a generated view.
 *
 * The bar is chrome: it renders whatever /api/view/{id}/versions reports and never invents state.
 * Two verbs, on purpose — scrubbing previews a version without moving the pointer, and "Palauta"
 * is the explicit decision that moves it. A slider should not rewrite history by accident.
 */
(function () {
  'use strict';

  function csrf() {
    var m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return m ? decodeURIComponent(m[1]) : '';
  }

  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = text;
    return n;
  }

  function surface() {
    return document.getElementById('surface');
  }

  function init(root) {
    if (root.__vb) return root.__vb.sync();
    var chips = root.querySelector('.vb-chips');
    var restore = root.querySelector('.vb-restore');
    var diffBtn = root.querySelector('.vb-diff');
    var panel = root.querySelector('.vb-diff-panel');
    var status = root.querySelector('.vb-status');
    var state = { viewId: root.getAttribute('data-view') || '', versions: [], active: 0, head: 0, preview: 0 };
    if (!state.viewId) { root.hidden = true; return; }

    function label(v) {
      return 'v' + v.version + ' · ' + v.authorType + ' · ' + v.reason;
    }

    function paint() {
      chips.textContent = '';
      state.versions.forEach(function (v) {
        var b = el('button', 'vb-chip');
        b.type = 'button';
        b.title = label(v);
        b.setAttribute('data-v', String(v.version));
        b.appendChild(el('span', 'vb-chip-v', 'v' + v.version));
        if (v.version === state.head) b.appendChild(el('span', 'vb-head', '•'));
        if (v.version === state.active) b.classList.add('is-active');
        if (v.version === state.preview && v.version !== state.active) b.classList.add('is-preview');
        b.addEventListener('click', function () { preview(v.version); });
        chips.appendChild(b);
      });
      restore.hidden = state.preview === state.active;
      status.textContent = state.preview === state.active
        ? 'v' + state.active + ' / ' + state.head
        : 'v' + state.preview + ' / ' + state.head;
      // No history, no bar: a "Aika ‹ ›" strip over a view with one version is just noise.
      root.hidden = state.versions.length === 0;
    }

    function adopt(window) {
      state.versions = window.versions || [];
      state.active = window.active;
      state.head = window.head;
      if (!state.preview) state.preview = window.active;
      paint();
    }

    function preview(version) {
      if (!version || version === state.preview) return;
      fetch('/api/view/' + encodeURIComponent(state.viewId) + '/version/' + version, { credentials: 'same-origin' })
        .then(function (r) { return r.ok ? r.json() : Promise.reject(r.status); })
        .then(function (d) {
          state.preview = d.version;
          var s = surface();
          if (s && typeof d.html === 'string') s.innerHTML = d.html;
          panel.hidden = true;
          paint();
        })
        .catch(function () { status.textContent = ''; });
    }

    function checkout() {
      fetch('/api/view/' + encodeURIComponent(state.viewId) + '/checkout?version=' + state.preview, {
        method: 'POST',
        credentials: 'same-origin',
        headers: { 'X-XSRF-TOKEN': csrf() }
      })
        .then(function (r) { return r.ok ? r.json() : Promise.reject(r.status); })
        .then(function (d) {
          adopt(d.window);
          state.preview = d.window.active;
          var s = surface();
          if (s && typeof d.html === 'string') s.innerHTML = d.html;
          panel.hidden = true;
          paint();
        })
        .catch(function () { status.textContent = ''; });
    }

    function diff() {
      if (panel.hidden === false) { panel.hidden = true; return; }
      var from = Math.min(state.active, state.preview) - 1;
      var to = Math.max(state.active, state.preview);
      if (from < 1) {
        panel.textContent = '';
        panel.appendChild(el('p', 'vb-empty', '—'));
        panel.hidden = false;
        return;
      }
      fetch('/api/view/' + encodeURIComponent(state.viewId) + '/diff?from=' + from + '&to=' + to,
        { credentials: 'same-origin' })
        .then(function (r) { return r.ok ? r.json() : Promise.reject(r.status); })
        .then(function (d) {
          panel.textContent = '';
          var row = el('div', 'vb-diff-head', 'v' + d.from + ' → v' + d.to);
          panel.appendChild(row);
          if (!d.entries.length) panel.appendChild(el('p', 'vb-empty', '—'));
          d.entries.forEach(function (e) {
            var line = el('div', 'vb-diff-row is-' + e.change.toLowerCase());
            line.appendChild(el('span', 'vb-sym', e.symbol));
            line.appendChild(el('code', null, e.componentId));
            line.appendChild(el('span', 'vb-detail', e.detail));
            panel.appendChild(line);
          });
          panel.hidden = false;
        })
        .catch(function () { panel.hidden = true; });
    }

    root.querySelectorAll('.vb-step').forEach(function (btn) {
      btn.addEventListener('click', function () {
        var i = state.versions.findIndex(function (v) { return v.version === state.preview; });
        if (i < 0) return;
        var next = state.versions[i + Number(btn.getAttribute('data-step'))];
        if (next) preview(next.version);
      });
    });
    restore.addEventListener('click', checkout);
    diffBtn.addEventListener('click', diff);

    function sync() {
      if (!state.viewId) { root.hidden = true; return Promise.resolve(); }
      root.hidden = false;
      return fetch('/api/view/' + encodeURIComponent(state.viewId) + '/versions', { credentials: 'same-origin' })
        .then(function (r) { return r.ok ? r.json() : Promise.reject(r.status); })
        .then(function (d) { adopt(d); state.preview = d.active; paint(); })
        .catch(function () { state.versions = []; paint(); });
    }

    /*
     * A generated button: state and picture move together, the version number does not. The server
     * answers with the rebuilt HTML, so the surface is swapped from the response rather than
     * re-fetched.
     */
    function event(action, inputs) {
      if (!state.viewId || !action) {
        return Promise.resolve();
      }
      return fetch('/api/view/' + encodeURIComponent(state.viewId) + '/events', {
        method: 'POST',
        credentials: 'same-origin',
        headers: { 'X-XSRF-TOKEN': csrf(), 'Content-Type': 'application/json' },
        body: JSON.stringify({ action: action, inputs: inputs || {} })
      })
        .then(function (r) { return r.ok ? r.json() : Promise.reject(r.status); })
        .then(function (d) {
          adopt(d.window);
          state.preview = d.window.active;
          paint();
          var s = surfaceEl();
          if (s && d.html) s.innerHTML = d.html;
        })
        .catch(function () { paint(); });
    }

    root.__vb = {
      sync: sync,
      event: event,
      setView: function (id) {
        if (state.viewId !== id) { state.viewId = id; state.preview = 0; state.versions = []; }
        return sync();
      }
    };
    return sync();
  }

  function currentSurfaceId() {
    return fetch('/api/state', { credentials: 'same-origin' })
      .then(function (r) { return r.ok ? r.json() : Promise.reject(r.status); })
      .then(function (s) { return s.surfaceId || ''; })
      .catch(function () { return ''; });
  }

  /* The chat page exists before its view does: re-sync when a surface streams in. */
  window.hermesVersions = {
    refresh: function (viewId) {
      var roots = document.querySelectorAll('.version-bar');
      if (!roots.length) return Promise.resolve();
      var p = viewId ? Promise.resolve(viewId) : currentSurfaceId();
      return p.then(function (id) {
        Array.prototype.forEach.call(roots, function (root) {
          root.setAttribute('data-view', id || '');
          init(root);
          if (root.__vb) root.__vb.setView(id);
        });
      });
    }
  };

  /*
   * Generated buttons carry data-vb-action. When the view has history, the event goes through the
   * view's event channel (state + rebuild under the same version) and htmx must not also post it.
   * Capture phase: htmx listens on document during bubbling, so stopping here is what prevents the
   * double submission.
   */
  document.addEventListener('click', function (ev) {
    var button = ev.target && ev.target.closest ? ev.target.closest('[data-vb-action]') : null;
    if (!button) return;
    var bar = document.querySelector('.version-bar[data-view]');
    if (!bar || !bar.__vb) return;
    ev.preventDefault();
    ev.stopPropagation();
    bar.__vb.event(button.getAttribute('data-vb-action'));
  }, true);

  document.addEventListener('DOMContentLoaded', function () {
    var roots = document.querySelectorAll('.version-bar');
    if (!roots.length) return;
    Array.prototype.forEach.call(roots, function (root) {
      if (root.getAttribute('data-view')) init(root);
    });
    if (document.body.classList.contains('has-surface')
        && !document.querySelector('.version-bar:not([data-view=""])')) {
      window.hermesVersions.refresh();
    }
  });
})();
