#!/usr/bin/env bash
# ui-check.sh — run the browser half of the test harness against a real page.
#
#   tools/ui-check.sh http://localhost:8099/chat?check=1
#   tools/ui-check.sh http://localhost:8099/view/abc?check=1 tmp/out
#
# Opens the page in headless Chrome, lets ui-check.js measure the layout, reads the report out of
# the dumped DOM, prints it, and exits non-zero when the page has problems. On failure it also takes
# a screenshot, because the point of the check is to be able to look at what went wrong.
set -uo pipefail

URL=${1:-}
OUT=${2:-tmp/uicheck}
CHROME=${CHROME:-"C:/Program Files/Google/Chrome/Application/chrome.exe"}

if [ -z "$URL" ]; then
  echo "usage: $(basename "$0") <url-with-?check=1> [outdir]" >&2
  exit 2
fi

case "$URL" in
  *check=1*) ;;
  *) echo "warning: URL has no check=1 — ui-check.js will not run" >&2 ;;
esac

mkdir -p "$OUT"
OUTABS=$(cd "$OUT" && pwd -W 2>/dev/null || cd "$OUT" && pwd)
PROFILE=$(mktemp -d 2>/dev/null || echo "$OUT/profile")
DOM="$OUT/dom.html"

"$CHROME" --headless=new --disable-gpu --no-sandbox --hide-scrollbars \
  --user-data-dir="$PROFILE" --window-size=1440,900 \
  --virtual-time-budget=6000 --dump-dom "$URL" >"$DOM" 2>"$OUT/chrome.log"

LINE=$(grep -o '<script type="application/json" id="ui-check-report">.*</script>' "$DOM" | head -1)
if [ -z "$LINE" ]; then
  echo '{"ok":false,"problems":[{"code":"no-report","message":"ui-check.js did not run or produced no report"}]}'
  tail -5 "$OUT/chrome.log" >&2
  exit 1
fi

JSON=${LINE#*>}
JSON=${JSON%</script>}

if command -v jq >/dev/null 2>&1; then
  echo "$JSON" | jq .
else
  echo "$JSON"
fi

if printf '%s' "$JSON" | grep -q '"ok":true'; then
  exit 0
fi

SHOT_PROFILE=$(mktemp -d 2>/dev/null || echo "$OUT/profile2")
"$CHROME" --headless=new --disable-gpu --no-sandbox --hide-scrollbars \
  --user-data-dir="$SHOT_PROFILE" --window-size=1440,900 --virtual-time-budget=6000 \
  --screenshot="$OUTABS/fail.png" "$URL" >/dev/null 2>&1
echo "screenshot: $OUT/fail.png" >&2
exit 1
