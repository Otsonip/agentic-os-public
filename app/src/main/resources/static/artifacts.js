/*
 * DT0's live buttons: run the workflow again, or remove one artifact's bytes.
 *
 * Both are POSTs with the XSRF-TOKEN cookie in a header, the same way version-bar.js talks to the app.
 * A button that silently fails is worse than no button, so a failure is written on the button itself.
 */
(function () {
  'use strict';

  function csrf() {
    var m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return m ? decodeURIComponent(m[1]) : '';
  }

  function send(button) {
    var action = button.getAttribute('data-artifact-action');
    var body = new URLSearchParams();
    body.set('workflow', button.getAttribute('data-workflow') || '');
    if (action === 'delete') {
      body.set('name', button.getAttribute('data-name') || '');
    }
    button.disabled = true;
    var label = button.textContent;
    button.textContent = action === 'run' ? 'ajetaan…' : 'poistetaan…';

    fetch('/api/artifacts/' + action, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'X-XSRF-TOKEN': csrf(), 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString()
    }).then(function (res) {
      if (!res.ok) {
        throw new Error('HTTP ' + res.status);
      }
      return res.json();
    }).then(function () {
      window.location.reload();
    }).catch(function (err) {
      button.disabled = false;
      button.textContent = label + ' (' + err.message + ')';
    });
  }

  document.querySelectorAll('[data-artifact-action]').forEach(function (button) {
    button.addEventListener('click', function () { send(button); });
  });
})();
