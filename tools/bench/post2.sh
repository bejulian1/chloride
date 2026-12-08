#!/usr/bin/env bash
cd "${BENCH_DIR:-$(dirname "$0")}" || exit 1
until grep -q '== post done' logs/post.stdout; do sleep 10; done
./matrix.sh "vanilla:s2:split sodium:s2:split"
BENCH_W=960 BENCH_H=540 ./matrix.sh "vanilla:h2:split sodium:h2:split"
echo "== post2 done"
