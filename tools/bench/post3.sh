#!/bin/bash
# Rerun of sodium r4 (first attempt failed: /tmp was full while the world opened).
cd "${BENCH_DIR:-$(dirname "$0")}" || exit 1
until grep -q '== post2 done' logs/post2.stdout 2>/dev/null; do sleep 10; done
./matrix.sh "sodium:r4"
echo "== post3 done"
