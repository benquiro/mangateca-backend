#!/usr/bin/env bash
# Prints the test classes of one CI shard, comma separated, balanced by time. Usage: ci-test-shard.sh <shard> <total>
# Weights are seconds per class in config/test-timings.txt; a class missing there counts as 5 s. Stale weights only
# unbalance the shards, they never drop a test. Regenerate after a full ./mvnw verify: scripts/ci-test-timings.sh
# (CI runner times balance better than local ones: they come from the "Time elapsed ... -- in" lines of a ci run).
set -euo pipefail

find src/test/java \( -name '*Tests.java' -o -name '*IT.java' \) \
  | sed 's|^src/test/java/||; s|\.java$||; s|/|.|g' \
  | awk 'NR == FNR { weight[$1] = $2; next } { print ($1 in weight ? weight[$1] : 5), $1 }' config/test-timings.txt - \
  | LC_ALL=C sort -k1,1nr -k2,2 \
  | awk -v shard="$1" -v total="$2" '{
      lightest = 0
      for (i = 1; i < total; i++) if (load[i] < load[lightest]) lightest = i
      load[lightest] += $1
      if (lightest == shard) print $2
    }' \
  | paste -sd, -
