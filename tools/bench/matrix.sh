#!/usr/bin/env bash
# Runs the measuring matrix one Minecraft at a time on a quiet machine: while a run is measured, a second queue job holds the
# other slot of tools/testko (so other agents' Minecraft jobs wait in the queue instead of running next to the benchmark).
#   matrix.sh "<config:run[:plan]> ..." [gradle -P args]
set -uo pipefail
here=$(cd "$(dirname "$0")" && pwd)
testko="${TESTKO:-$here/noqueue.sh}"
jobs_list=$1; shift
flag="$here/hold.flag"
for job in $jobs_list; do
	IFS=: read -r config run plan <<<"$job"
	# other agents share the machine: wait (up to 2 min) for 3 calm 5-second windows in a row before starting a run
	calm=0; waited=0
	while (( calm < 3 && waited < 24 )); do
		read -r _ u1 n1 s1 i1 w1 q1 sq1 _ < /proc/stat; sleep 5; read -r _ u2 n2 s2 i2 w2 q2 sq2 _ < /proc/stat
		busy=$(( (u2-u1)+(n2-n1)+(s2-s1)+(q2-q1)+(sq2-sq1) )); cores100=$(( busy * 100 / (5 * $(getconf CLK_TCK)) ))
		if (( cores100 < 120 )); then calm=$((calm+1)); else calm=0; fi
		waited=$((waited+1))
	done
	echo "== $(date +%T) machine calm=$calm after $((waited*5)) s (last window ${cores100}/100 cores busy)"
	touch "$flag"
	"$testko" "CHL-0B" "hold 2nd slot: quiet machine for chloride baseline $config $run" -- bash -c "while [ -e '$flag' ]; do sleep 1; done" &
	holder=$!
	sleep 2
	echo "== $(date +%T) $config $run ${plan:-full}"
	"$here/run.sh" bench "$config" "$run" "${plan:-full}" "$@" 2>&1 | grep -E "^(exit|pass|settled|SETTLE|FAILED|TIMEOUT|DONE|BUILD)" | cut -c1-330
	rm -f "$flag"
	wait $holder
done
echo "== $(date +%T) matrix done"
