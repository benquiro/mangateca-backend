#!/usr/bin/env bash
# Rewrites config/test-timings.txt from the surefire reports of the last full run (nested classes add to their outer one).
set -euo pipefail
ls target/surefire-reports/TEST-*.xml > /dev/null # fail before truncating the timings when there are no reports

awk 'FNR <= 5 && /<testsuite / {
    match($0, / name="[^"]+"/); name = substr($0, RSTART + 7, RLENGTH - 8); sub(/\$.*/, "", name)
    match($0, / time="[^"]+"/); time = substr($0, RSTART + 7, RLENGTH - 8); gsub(/,/, "", time)
    seconds[name] += time
  }
  END { for (name in seconds) printf "%s %.1f\n", name, seconds[name] }' target/surefire-reports/TEST-*.xml \
  | LC_ALL=C sort > config/test-timings.txt
