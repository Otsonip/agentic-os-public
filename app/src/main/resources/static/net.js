/**
 * The approve button on /network.
 *
 * A denied egress row carries the host, the port and the sandbox id as data attributes; pressing the
 * button turns the decision into a time-boxed grant. Fifteen minutes is the default because the point
 * of the window is that it ends — a person who needs longer can grant again.
 */
(function () {
  function csrf() {
    var m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return m ? decodeURIComponent(m[1]) : '';
  }

  document.addEventListener('click', function (event) {
    var revoke = event.target.closest('[data-revoke-host]');
    if (revoke) {
      event.preventDefault();
      revoke.disabled = true;
      fetch('/api/egress/revoke', {
        method: 'POST',
        headers: { 'X-XSRF-TOKEN': csrf(), 'Content-Type': 'application/json' },
        body: JSON.stringify({
          host: revoke.getAttribute('data-revoke-host'),
          port: Number(revoke.getAttribute('data-revoke-port') || 443)
        })
      }).then(function (r) { return r.json(); }).then(function (d) {
        var row = revoke.closest('.net-grant-row');
        if (d && d.ok && row) { row.remove(); } else { revoke.textContent = 'virhe'; }
      }).catch(function () { revoke.textContent = 'virhe'; revoke.disabled = false; });
      return;
    }
    var button = event.target.closest('[data-grant-host]');
    if (!button || button.disabled) {
      return;
    }
    event.preventDefault();
    var body = {
      host: button.getAttribute('data-grant-host'),
      port: Number(button.getAttribute('data-grant-port') || 443),
      sandbox: button.getAttribute('data-grant-sandbox') || '',
      minutes: 15,
      reason: 'approved from /network'
    };
    button.disabled = true;
    button.textContent = '…';
    fetch('/api/egress/grant', {
      method: 'POST',
      headers: { 'X-XSRF-TOKEN': csrf(), 'Content-Type': 'application/json' },
      body: JSON.stringify(body)
    })
      .then(function (r) { return r.json(); })
      .then(function (d) {
        button.textContent = d && d.ok ? 'ok · ' + d.minutes + ' min' : 'ei onnistunut';
        button.classList.add(d && d.ok ? 'granted' : 'failed');
      })
      .catch(function () {
        button.textContent = 'virhe';
        button.classList.add('failed');
        button.disabled = false;
      });
  });
})();
