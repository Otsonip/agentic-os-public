/*
 * DT1: speak instead of typing, and hear the answer.
 *
 * Both directions are the browser's own Web Speech API — no key, no upload, and no new dependency
 * in the server. Text stays the fallback in the strongest sense: if the browser has no recogniser,
 * the mic button hides itself and the composer is exactly what it was.
 *
 * Interruption is a click, not a race: a second press stops recognition (and nothing is sent), and a
 * second press on the speaker cancels speech mid-sentence.
 */
(function () {
  'use strict';

  var form = document.getElementById('composer');
  var input = form && form.querySelector('textarea');
  var mic = document.getElementById('mic');
  var speaker = document.getElementById('speak');
  if (!form || !input || !mic) {
    return;
  }

  // ---- in: speech to text -------------------------------------------------------------------
  var Recogniser = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!Recogniser) {
    mic.hidden = true;
    mic.setAttribute('data-unsupported', '1');
  } else {
    var listening = false;
    var rec = new Recogniser();
    rec.lang = 'fi-FI';
    rec.interimResults = true;
    rec.continuous = false;

    function setListening(on) {
      listening = on;
      mic.setAttribute('aria-pressed', on ? 'true' : 'false');
      mic.classList.toggle('listening', on);
    }

    rec.onresult = function (event) {
      var text = '';
      for (var i = 0; i < event.results.length; i++) {
        text += event.results[i][0].transcript;
      }
      input.value = text.trim();
    };

    rec.onend = function () {
      var spoke = input.value.trim().length > 0;
      setListening(false);
      // A finished sentence is sent, because that is what speaking is for. A cancelled one is not.
      if (spoke && !rec.__cancelled) {
        form.requestSubmit();
      }
    };

    mic.addEventListener('click', function () {
      if (listening) {
        rec.__cancelled = true;
        rec.stop();
        return;
      }
      rec.__cancelled = false;
      try {
        rec.start();
        setListening(true);
      } catch (e) {
        setListening(false);
      }
    });
  }

  // ---- out: text to speech ------------------------------------------------------------------
  if (speaker && window.speechSynthesis && window.SpeechSynthesisUtterance) {
    var speakOn = false;
    var spoken = new WeakSet();

    function say(node) {
      if (!speakOn) {
        return;
      }
      var text = (node.textContent || '').trim();
      if (!text || spoken.has(node)) {
        return;
      }
      spoken.add(node);
      var u = new SpeechSynthesisUtterance(text);
      u.lang = 'fi-FI';
      window.speechSynthesis.speak(u);
    }

    speaker.addEventListener('click', function () {
      speakOn = !speakOn;
      speaker.setAttribute('aria-pressed', speakOn ? 'true' : 'false');
      if (!speakOn) {
        window.speechSynthesis.cancel();   // interrupt mid-sentence on purpose
        return;
      }
      var last = document.querySelector('#history .bubble.from-agent:last-of-type');
      if (last) {
        say(last);
      }
    });

    var history = document.getElementById('history');
    if (history) {
      new MutationObserver(function (records) {
        records.forEach(function (r) {
          r.addedNodes.forEach(function (node) {
            if (node.nodeType === 1 && node.classList && node.classList.contains('from-agent')) {
              say(node);
            }
          });
        });
      }).observe(history, { childList: true, subtree: true });
    }
  } else if (speaker) {
    speaker.hidden = true;
  }
})();
