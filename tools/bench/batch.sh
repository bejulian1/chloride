#!/usr/bin/env bash
# One queue slot for a whole batch (go.sh holds the other slot): runs are started without a queue ticket of their own.
#   batch.sh "<config:run:plan[:lite][:scenes]> ..." <name>
cd "${BENCH_DIR:-$(dirname "$0")}" || exit 1
export BENCH_NOQUEUE=1 BENCH_CALM=${BENCH_CALM:-60} BENCH_TRIES=${BENCH_TRIES:-3} BENCH_CALMLIMIT=${BENCH_CALMLIMIT:-3} BENCH_MAXFOREIGN=${BENCH_MAXFOREIGN:-4}
name=${2:-batch}
deadline=$(( $(date +%s) + ${BATCH_MAX:-7200} ))
for job in $1; do
	[[ -e stop.flag ]] && { echo "== stop.flag before $job"; break; }
	(( $(date +%s) > deadline )) && { echo "== deadline before $job"; break; }
	IFS=: read -r config run plan lite scenes <<<"$job"; args=()
	[[ ${lite:-} == lite ]] && args+=(-Pb_lite=true)
	[[ -n ${scenes:-} ]] && args+=("-Pb_scenes=$scenes")
	# other agents share the machine: wait (at most MAXCALM s) for 3 calm 5-second windows in a row before a run starts
	calm=0; waited=0
	while (( calm < 3 && waited * 5 < ${MAXCALM:-300} )); do
		read -r _ u1 n1 s1 i1 w1 q1 sq1 _ < /proc/stat; sleep 5; read -r _ u2 n2 s2 i2 w2 q2 sq2 _ < /proc/stat
		busy=$(( (u2-u1)+(n2-n1)+(s2-s1)+(q2-q1)+(sq2-sq1) )); cores100=$(( busy * 100 / (5 * $(getconf CLK_TCK)) ))
		if (( cores100 < ${CALMCORES:-150} )); then calm=$((calm+1)); else calm=0; fi
		waited=$((waited+1))
	done
	echo "== $(date +%T) $config $run $plan ${args[*]}  (calm=$calm after $((waited*5)) s, last window ${cores100}/100 cores busy)"
	./run3.sh bench "$config" "$run" "$plan" "${args[@]}" 2>&1 | tee -a "logs/$name.full" | grep -E "^(exit|pass|retry|NOT CALM|SETTLE|FAILED|TIMEOUT|DONE|BUILD|[0-9]+:.*(Exception|Better|could not))" | cut -c1-330
done
echo "== $(date +%T) batch done"
