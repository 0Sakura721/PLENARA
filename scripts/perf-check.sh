#!/usr/bin/env bash
# PLENARA performance red-line check (see PLAN.md "性能红线").
# Text-only grep checks; no build dependency. Exit 1 on violations.
# Whitelisted delays: network retry/backoff, request gate, JS sandbox
# polling, stream batching, widget refresh, onboarding/wizard timers,
# confetti dismissal, voice loop pacing, typing-dot phase offset.
set -u
cd "$(dirname "$0")/.." || exit 2
UI=app/src/main/java/com/plenara/app/ui
fail=0

echo "== 1. stagger / entrance delay (index * N) =="
if grep -rnE 'delay\(\s*\(?\s*index' "$UI" --include='*.kt'; then
  echo "FAIL: entrance stagger delay found"; fail=1
fi

echo "== 2. transition delayMillis in UI (typing dots whitelisted) =="
if grep -rn 'delayMillis' "$UI" --include='*.kt' | grep -v 'typingDot\|index \* 130'; then
  echo "FAIL: transition delayMillis found"; fail=1
fi

echo "== 3. long tween durations in UI (>300ms, decorative whitelisted) =="
# Whitelist: shimmer, flame pulse, confetti, skeleton, voice orb,
# animated progress/XP sweeps, typing dots.
if grep -rnE 'tween\((durationMillis = )?[3-9][0-9][0-9]|tween\((durationMillis = )?[0-9]{4,}' \
    "$UI" --include='*.kt' \
    | grep -viE 'shimmer|flame|confetti|skeleton|voice|progress|xp|typing|1150|1700|2400|900'; then
  echo "FAIL: long tween in interaction path"; fail=1
fi

echo "== 4. AnimatedContent/AnimatedVisibility without explicit spec =="
# Heuristic: bare fadeIn()/fadeOut()/expandVertically() with no tween arg.
if grep -rnE 'fadeIn\(\)|fadeOut\(\)|expandVertically\(\)|shrinkVertically\(\)' \
    "$UI" --include='*.kt'; then
  echo "FAIL: default-duration (300ms) transition found"; fail=1
fi

echo "== 5. synchronous file IO in UI click paths =="
if grep -rnE '\.readText\(\)|\.readBytes\(\)|openInputStream|openOutputStream' \
    "$UI" --include='*.kt' \
    | grep -v 'Dispatchers.IO' ; then
  echo "WARN: verify each hit runs on Dispatchers.IO (see context)"
fi

echo "== 6. Lazy items without key (manual review) =="
grep -rnE '^\s*items\(' "$UI" --include='*.kt' | grep -v 'key =' || true

if [ "$fail" -ne 0 ]; then
  echo "perf-check: FAILED"
  exit 1
fi
echo "perf-check: OK"
