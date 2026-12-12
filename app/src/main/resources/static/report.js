/*
 * The situation, not just the sentence.
 *
 * A report is only worth filing if it carries enough of the moment to rebuild it: which route, which
 * viewport, what the last messages were, what the tools actually did. This file collects that from
 * the live DOM (the same DOM the user is looking at) so the author can write one line instead of a
 * description of the screen.
 *
 * Two rules:
 *  - collecting never throws: a report about a broken page must not be blocked by the broken page;
 *  - submitting is the same call for a person and for the agent — one shape, one endpoint.
 */
(function () {
  var MAX_ITEMS = 8;

  function csrf() {
    var m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return m ? decodeURIComponent(m[1]) : '';
  }

  function clip(s, n) {
    s = (s || '').replace(/\s+/g, ' ').trim();
    return s.length > n ? s.slice(0, n) + '…' : s;
  }

  function textOf(el, n) {
    try {
      return clip(el && (el.innerText || el.textContent), n);
    } catch (e) {
      return '';
    }
  }

  /**
   * A bubble's words without its label: innerText includes the "You" / "AGENT" header, and a report
   * that says the user wrote "YOU what is this?" is a report that will be misread.
   */
  function bubbleText(b, n) {
    try {
      var copy = b.cloneNode(true);
      var head = copy.querySelector('.bubble-head');
      if (head) head.remove();
      var t = copy.querySelector('.md');
      return clip(t ? t.innerText : copy.innerText, n);
    } catch (e) {
      return textOf(b, n);
    }
  }

  function bubbles() {
    var out = [];
    var nodes = document.querySelectorAll('#chat-log .bubble');
    for (var i = Math.max(0, nodes.length - MAX_ITEMS); i < nodes.length; i++) {
      var b = nodes[i];
      out.push({
        role: b.classList.contains('from-agent') ? 'agent' : 'user',
        text: bubbleText(b, 300)
      });
    }
    return out;
  }

  function trace() {
    var out = [];
    var nodes = document.querySelectorAll('#chat-log .trace');
    for (var i = Math.max(0, nodes.length - MAX_ITEMS); i < nodes.length; i++) {
      var t = nodes[i];
      var code = t.querySelector('code');
      var ms = t.querySelector('.trace-ms');
      var label = textOf(code, 200);
      var space = label.indexOf(' ');
      out.push({
        name: space > 0 ? label.slice(0, space) : label,
        ok: t.classList.contains('ok'),
        ms: ms ? (parseFloat(ms.textContent) || 0) : 0,
        result: t.classList.contains('ok') ? '' : clip(label, 200)
      });
    }
    return out;
  }

  function surfaceId() {
    var el = document.querySelector('#surface [data-surface-id]');
    return el ? el.getAttribute('data-surface-id') : null;
  }

  function graphId() {
    var el = document.querySelector('#surface [data-graph-id]');
    return el ? el.getAttribute('data-graph-id') : null;
  }

  function build() {
    var body = document.body;
    return {
      gitSha: (body && body.getAttribute('data-build')) || '',
      version: (body && body.getAttribute('data-version')) || '',
      locale: document.documentElement.lang || ''
    };
  }

  function area() {
    var p = location.pathname;
    if (p.indexOf('/chat') === 0) return 'chat';
    if (p.indexOf('/artifacts') === 0) return 'artifacts';
    if (p.indexOf('/agents') === 0) return 'agents';
    if (p.indexOf('/reports') === 0) return 'reports';
    if (p === '/' || p === '') return 'home';
    return 'other';
  }

  function collect() {
    var messages = [];
    var steps = [];
    var sid = null;
    var gid = null;
    try { messages = bubbles(); } catch (e) { /* a broken log is still a reportable page */ }
    try { steps = trace(); } catch (e) { /* same */ }
    try { sid = surfaceId(); gid = graphId(); } catch (e) { /* same */ }
    var lastUser = null;
    for (var i = messages.length - 1; i >= 0; i--) {
      if (messages[i].role === 'user') { lastUser = messages[i].text; break; }
    }
    return {
      kind: null,
      source: 'human',
      title: '',
      body: '',
      area: area(),
      route: location.pathname + location.search,
      viewport: { w: window.innerWidth, h: window.innerHeight },
      build: build(),
      run: {
        sessionId: null,
        graphId: gid,
        surfaceId: sid,
        lastUserMessage: lastUser,
        turns: steps.length
      },
      trace: steps,
      state: { jobs: 0, agentsLive: null, alerts: [] },
      repro: []
    };
  }

  /**
   * Sends the report. `partial` is what the author wrote (kind, title, body, region…) and wins over
   * anything collected automatically.
   */
  function submit(partial) {
    var payload = collect();
    if (partial) {
      for (var key in partial) {
        if (Object.prototype.hasOwnProperty.call(partial, key) && partial[key] !== undefined
            && partial[key] !== null) {
          payload[key] = partial[key];
        }
      }
    }
    return fetch('/api/reports', {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrf() },
      body: JSON.stringify(payload)
    }).then(function (r) { return r.json(); });
  }

  window.agenticReport = { collect: collect, submit: submit };
})();
