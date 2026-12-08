#!/usr/bin/env bash
cd "${BENCH_DIR:-$(dirname "$0")}" || exit 1
./matrix.sh "vanilla:s1:split sodium:s1:split"
BENCH_W=960 BENCH_H=540 ./matrix.sh "vanilla:h1:split sodium:h1:split"
./matrix.sh "bare:r1:quick"
./matrix.sh "vanilla:j1:quick" -Pjfr=/tmp/chloride-baseline/out/vanilla-j1.jfr
./matrix.sh "sodium:r4 vanilla:r4 vanilla:r5 sodium:r5"
echo "== post done"
