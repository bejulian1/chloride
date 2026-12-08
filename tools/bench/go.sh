#!/usr/bin/env bash
# go.sh "<jobs>" <name>: holds the queue's second slot (quiet GPU) and runs the batch in the first one.
# BENCH_DIR: the working copy of tools/bench (default: this folder); TESTKO: shared test-queue script
cd "${BENCH_DIR:-$(dirname "$0")}" || exit 1
testko="${TESTKO:-$PWD/noqueue.sh}"
name=${2:?name}
touch hold.flag; rm -f held.flag
"$testko" "CHL-2B" "hold 2nd slot: quiet GPU for chloride fase2 bench ($name)" -- bash -c "touch '$PWD/held.flag'; while [ -e '$PWD/hold.flag' ]; do sleep 1; done" < /dev/null &
until [[ -e held.flag ]]; do sleep 2; done
"$testko" "CHL-2B" "chloride fase2 bench batch $name" -- ./batch.sh "$1" "$name" > "logs/$name.stdout" 2>&1 < /dev/null &
m=$!
wait $m
rm -f hold.flag
wait
echo "DONE $(date +%T)" > "logs/$name.done"
