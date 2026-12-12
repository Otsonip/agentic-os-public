/*
 * ui-check.js — the browser half of the test harness.
 *
 * SurfaceCheck proves things about the HTML the server ships. It cannot see geometry: an element
 * that renders at zero height, a card that runs off the right edge, a flex row that squashes its
 * last child to nothing. Those are the failures a model cannot imagine and a person notices first.
 *
 * This script measures the real DOM. It runs only when the page is opened with ?check=1, waits for
 * layout to settle, and writes a JSON report into <script id="ui-check-report"> so that a headless
 * Chrome run can read it with --dump-dom. No network, no dependencies, no build step.
 */
(function () {
  'use strict';

  if (!/[?&]check=1(&|$)/.test(window.location.search)) {
    return;
  }

  var errors = [];
  window.addEventListener('error', function (e) {
    errors.push(String((e && e.message) || 'script error'));
  });
  window.addEventListener('unhandledrejection', function (e) {
    errors.push('unhandled rejection: ' + String((e && e.reason) || ''));
  });

  var MIN_TOUCH = 24;          // below this a control is not reliably clickable
  var SLACK = 2;               // sub-pixel rounding is not a bug

  function visible(el) {
    var cs = window.getComputedStyle(el);
    if (cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') {
      return false;
    }
    return true;
  }

  function label(el) {
    var t = (el.textContent || '').trim().replace(/\s+/g, ' ');
    if (t.length > 48) {
      t = t.slice(0, 45) + '…';
    }
    var id = el.id ? '#' + el.id : '';
    var cls = el.className && typeof el.className === 'string' ? '.' + el.className.split(/\s+/)[0] : '';
    return el.tagName.toLowerCase() + id + cls + (t ? ' "' + t + '"' : '');
  }

  function measure() {
    var root = document.getElementById('surface') || document.body;
    var vw = document.documentElement.clientWidth;
    var vh = document.documentElement.clientHeight;
    var problems = [];

    // 1. The document itself must not scroll sideways. This is the single most common way a
    //    generated view looks broken, and it is invisible from the server.
    if (document.documentElement.scrollWidth > vw + SLACK) {
      problems.push({
        code: 'h-overflow',
        message: 'page scrolls sideways: ' + document.documentElement.scrollWidth + 'px wide in a ' + vw + 'px viewport'
      });
    }

    var all = root.querySelectorAll('*');
    var seen = Object.create(null);

    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (!visible(el)) {
        continue;
      }
      var r = el.getBoundingClientRect();
      if (r.width === 0 && r.height === 0) {
        continue; // legitimately out of flow
      }

      // 2. Leaf text that laid out at zero size: the data is there, the reader cannot see it.
      if (!el.children.length && (el.textContent || '').trim() && (r.width < 1 || r.height < 1)) {
        var kz = 'zero:' + label(el);
        if (!seen[kz]) {
          seen[kz] = 1;
          problems.push({ code: 'zero-size', message: 'text laid out at ' + Math.round(r.width) + '×' + Math.round(r.height) + ': ' + label(el) });
        }
      }

      // 3. Anything that runs off the right edge, or starts left of it.
      if (r.width > 0 && (r.right > vw + SLACK || r.left < -SLACK)) {
        var ko = 'clip:' + label(el);
        if (!seen[ko]) {
          seen[ko] = 1;
          problems.push({
            code: 'clipped',
            message: label(el) + ' spans ' + Math.round(r.left) + '…' + Math.round(r.right) + 'px in a ' + vw + 'px viewport'
          });
        }
      }

      // 4. A control too small to hit. Inline links inside a sentence are exempt: WCAG 2.5.8 says so
      //    explicitly, and flagging every citation link would train the reader to ignore this check.
      var isControl = /^(BUTTON|A|INPUT|SELECT|TEXTAREA)$/.test(el.tagName);
      var inlineLink = el.tagName === 'A' && window.getComputedStyle(el).display === 'inline';
      if (isControl && !inlineLink && (r.height > 0 && r.height < MIN_TOUCH)) {
        var kt = 'touch:' + label(el);
        if (!seen[kt]) {
          seen[kt] = 1;
          problems.push({ code: 'small-target', message: label(el) + ' is ' + Math.round(r.height) + 'px tall' });
        }
      }

      // 5. Content wider than its own box with no way to scroll to it.
      var cs2 = window.getComputedStyle(el);
      if (el.scrollWidth > el.clientWidth + SLACK && cs2.overflowX === 'visible' && el.clientWidth > 0) {
        var kx = 'squeeze:' + label(el);
        if (!seen[kx]) {
          seen[kx] = 1;
          problems.push({
            code: 'content-overflow',
            message: label(el) + ' holds ' + el.scrollWidth + 'px of content in ' + el.clientWidth + 'px'
          });
        }
      }
    }

    // 6. Images that failed to load look like empty boxes.
    var imgs = root.querySelectorAll('img');
    for (var j = 0; j < imgs.length; j++) {
      if (imgs[j].complete && imgs[j].naturalWidth === 0) {
        problems.push({ code: 'broken-image', message: 'image did not load: ' + (imgs[j].currentSrc || imgs[j].src) });
      }
    }

    return {
      ok: problems.length === 0 && errors.length === 0,
      url: window.location.pathname + window.location.search,
      viewport: { w: vw, h: vh, scrollWidth: document.documentElement.scrollWidth },
      components: root.querySelectorAll('[class]').length,
      problems: problems.slice(0, 25),
      errors: errors.slice(0, 10)
    };
  }

  function emit() {
    var report = measure();
    var s = document.createElement('script');
    s.type = 'application/json';
    s.id = 'ui-check-report';
    s.textContent = JSON.stringify(report);
    document.body.appendChild(s);
    document.title = 'uicheck:' + (report.ok ? 'ok' : 'fail') + ':' + report.problems.length;
  }

  // Layout must settle before measuring: fonts, images and the version bar all move things.
  window.addEventListener('load', function () {
    setTimeout(emit, 250);
  });
  // A page already loaded when this script ran (defer + cached) still gets measured.
  if (document.readyState === 'complete') {
    setTimeout(emit, 250);
  }
})();
