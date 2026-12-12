/*
 * MC3's buttons: move an agent to another area, or retire it.
 *
 * A move asks for the area instead of offering a dropdown, because the areas come from the work,
 * not from a list the page knows. Retiring has no undo, so it asks once.
 */
(function () {
  'use strict';

  function csrf() {
    var m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return m ? decodeURIComponent(m[1]) : '';
  }

  function post(url, body) {
    return fetch(url, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'X-XSRF-TOKEN': csrf(), 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams(body).toString()
    });
  }

  document.querySelectorAll('[data-agent-action]').forEach(function (button) {
    button.addEventListener('click', function () {
      var id = button.getAttribute('data-agent') || '';
      var action = button.getAttribute('data-agent-action');
      if (!id) {
        return;
      }
      var body;
      if (action === 'retire') {
        if (!window.confirm('Remove ' + id + ' from the registry?')) {
          return;
        }
        body = { id: id };
      } else {
        var area = window.prompt('Uusi alue agentille ' + id + ':', '');
        if (!area) {
          return;
        }
        body = { id: id, area: area };
      }
      var label = button.textContent;
      button.disabled = true;
      button.textContent = '…';
      post('/api/agents/' + action, body).then(function (res) {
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
    });
  });
  // ---- MC1: presence from the wire -------------------------------------------------------
  //
  // The server derives presence from heartbeat age and pushes it every two seconds, because a
  // client that only reloads would show a dead agent as alive until someone pressed F5.
  var LABELS = { live: 'elossa', stale: 'hiljaa', gone: 'poissa' };

  function applyPresence(snapshot) {
    (snapshot.agents || []).forEach(function (agent) {
      var cell = document.querySelector('[data-presence="' + agent.id + '"]');
      if (!cell) {
        return;
      }
      cell.classList.remove('live', 'stale', 'gone');
      cell.classList.add(agent.presence);
      cell.textContent = LABELS[agent.presence] || agent.presence;
    });
  }

  if (window.EventSource) {
    var stream = new EventSource('/api/agents/stream');
    stream.addEventListener('agents', function (event) {
      try {
        applyPresence(JSON.parse(event.data));
      } catch (e) {
        // A malformed frame is not worth breaking the page over; the next one is two seconds away.
      }
    });
    window.addEventListener('beforeunload', function () { stream.close(); });
  }
})();
