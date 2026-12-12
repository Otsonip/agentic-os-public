#!/usr/bin/env bash
# G4: the sandbox driver. A prototype buys a decision, and this is the gate that keeps that true.
#
#   bash tools/sandbox.sh new  <name>     # scaffold sandbox/<name>/manifest.md, dated today
#   bash tools/sandbox.sh check <name>    # can this prototype be shown? exit 0 = yes, 1 = refused
#   bash tools/sandbox.sh list            # every prototype with its age and status
#
# The rules come from OPERATING-MODEL.md §6 and are enforced rather than described:
#   * a manifest with the four questions answered and a creation date;
#   * 14 days of life, after which the decision is overdue and the prototype is refused;
#   * no production packages and no writes into data/ — the sandbox has its own fixtures;
#   * at most two live prototypes, because a third means review is the bottleneck.
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# Tests point this at a temporary tree; production uses the repository's own sandbox/.
SB="${SANDBOX_ROOT:-$ROOT/sandbox}"
MAX_AGE_DAYS="${SANDBOX_MAX_AGE_DAYS:-14}"
MAX_LIVE="${SANDBOX_MAX_LIVE:-2}"

fail() { echo "REFUSED: $*" >&2; exit 1; }

today() { date +%Y-%m-%d; }

# "**Luotu:** 2026-12-05" → 2026-12-05
created_on() {
  # Both markers: a prototype written before 2026-12-08 says **Luotu:**, and refusing to read it would
  # turn a language change into an expired experiment.
  grep -m1 -E '^\*\*(Luotu|Created):\*\*' "$1" \
    | sed -E 's/^\*\*(Luotu|Created):\*\* *//; s/ *$//'
}

age_days() {
  local date_str="$1" created now
  created=$(date -d "$date_str" +%s 2>/dev/null) || fail "creation date not readable: $date_str"
  now=$(date +%s)
  echo $(( (now - created) / 86400 ))
}

status_of() {
  local dir="$1" manifest="$1/manifest.md" date_str age
  [ -f "$manifest" ] || { echo "no-manifest"; return; }
  date_str=$(created_on "$manifest")
  [[ "$date_str" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]] || { echo "no-date"; return; }
  age=$(age_days "$date_str")
  if [ "$age" -gt "$MAX_AGE_DAYS" ]; then echo "expired"; else echo "ok"; fi
}

count_live() {
  local n=0 d
  for d in "$SB"/*/; do
    [ -d "$d" ] || continue
    [ "$(status_of "${d%/}")" = "ok" ] && n=$((n + 1))
  done
  echo "$n"
}

cmd_new() {
  local name="${1:-}"
  [ -n "$name" ] || fail "usage: sandbox.sh new <name>"
  [[ "$name" =~ ^[a-z0-9][a-z0-9._-]{0,63}$ ]] || fail "name must be a slug: $name"
  local dir="$SB/$name"
  [ -e "$dir" ] && fail "already exists: sandbox/$name"

  local live; live=$(count_live)
  [ "$live" -lt "$MAX_LIVE" ] || fail "already $live live prototypes (cap $MAX_LIVE) — review is the bottleneck, not prototyping"

  mkdir -p "$dir"
  cat > "$dir/manifest.md" <<EOF
# ${name}

**Created:** $(today)
**Owner:** —

## What it proves

(one claim that can be refuted)

## How to run it

(the commands, from an empty directory)

## What adoption would touch

(which production files, components, keys — a list, not an estimate)

## What is lost if this is not taken

(what stays missing — not "\\$0")
EOF
  echo "created: sandbox/$name/manifest.md (expires in ${MAX_AGE_DAYS} days unless adopted or dropped)"
}

cmd_check() {
  local name="${1:-}"
  [ -n "$name" ] || fail "usage: sandbox.sh check <name>"
  local dir="$SB/$name"
  [ -d "$dir" ] || fail "no such prototype: sandbox/$name"

  local status; status=$(status_of "$dir")
  case "$status" in
    no-manifest) fail "sandbox/$name has no manifest.md — a prototype without a claim is a scratch file" ;;
    no-date)     fail "sandbox/$name: manifest has no readable '**Created:**' date" ;;
    expired)     fail "sandbox/$name is expired ($(age_days "$(created_on "$dir/manifest.md")") days) — decide or drop it" ;;
  esac

  local missing=""
  for heading in "What it proves" "How to run it" "What adoption would touch" "What is lost"; do
    grep -q "^## ${heading}" "$dir/manifest.md" || missing="$missing\n  - ${heading}"
  done
  [ -z "$missing" ] || fail "sandbox/$name: manifest answers $(printf '%b' "$missing")"

  # The sandbox may not reach into production: same protocol, own fixtures, no writes to data/.
  local offenders
  offenders=$(grep -rn --include='*.java' --include='*.js' --include='*.html' \
      -E 'fi\.otsonip\.agentic\.app\.|"data/' "$dir" 2>/dev/null | head -5)
  [ -z "$offenders" ] || fail "sandbox/$name touches production:\n$offenders"

  echo "OK: sandbox/$name — $(age_days "$(created_on "$dir/manifest.md")") days old, $((${MAX_AGE_DAYS} - $(age_days "$(created_on "$dir/manifest.md")"))) days left"
}

cmd_list() {
  local d any=0
  printf '%-24s %-10s %s\n' "PROTOTYPE" "STATUS" "AGE"
  for d in "$SB"/*/; do
    [ -d "$d" ] || continue
    any=1
    local name status age
    name=$(basename "$d")
    status=$(status_of "${d%/}")
    age=$( [ -f "$d/manifest.md" ] && age_days "$(created_on "$d/manifest.md")" 2>/dev/null || echo "—")
    printf '%-24s %-10s %s\n' "$name" "$status" "${age}d"
  done
  [ "$any" = 1 ] || echo "(no prototypes)"
}

main() {
  local cmd="${1:-}"
  shift || true
  case "$cmd" in
    new)   cmd_new "$@" ;;
    check) cmd_check "$@" ;;
    list)  cmd_list ;;
    *)     fail "usage: sandbox.sh new|check|list [name]" ;;
  esac
}

main "$@"
