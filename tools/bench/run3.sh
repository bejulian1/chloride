#!/usr/bin/env bash
# Chloride phase 1B: Minecraft 26.3 on the real RTX 2080 through Vulkan, headless (own Xvfb display, no WAYLAND_DISPLAY,
# NVIDIA ICD only, sound muted), always through the shared test queue. Copy of chloride/tools/bench with a `chloride` config.
#   run.sh prepare                      make the seeded world + scenes once  -> world-pristine/, out/scenes.properties
#   run.sh bench <config> <run> [plan]  config: vanilla | sodium | chloride | chloride-<variant>; plan: full | quick | split
#       variants: nocull (faceCulling off) · nomesh (module mesh off) · nogpu (module gpu off) · nograss (Better Grass off) · safe
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
# TESTKO: shared test-queue script ("<agent> <label> -- <command...>"); default runs directly
testko="${TESTKO:-$here/noqueue.sh}"
# SODIUM_JAR: the Sodium jar for the `sodium` config (Modrinth: sodium-fabric-0.9.3-beta.1+mc26.3.jar)
sodium="${SODIUM_JAR:-$here/jars/sodium-fabric-0.9.3-beta.1+mc26.3.jar}"
chloride="$here/jars/chloride-f2.jar"; chloride_f1="$here/jars/chloride-f1.jar"
stack=$(ls "$here"/jars/stack/*.jar 2>/dev/null | paste -sd: || true)
export JAVA_HOME="${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
export PATH="$JAVA_HOME/bin:$PATH"
gradle=$(ls -d "$HOME"/.gradle/wrapper/dists/gradle-9.7.1-bin/*/gradle-9.7.1/bin/gradle | head -1)
mode=${1:?prepare|bench}; shift
out="$here/out"; mkdir -p "$out" "$here/logs"
W=${BENCH_W:-1920}; H=${BENCH_H:-1080}
if [[ $mode == prepare ]]; then
	config=vanilla; run=prepare; plan=full; rundir=run/prepare
	rm -rf "$here/bench/$rundir/saves/chloridebench"
else
	config=${1:?config}; run=${2:?run id}; plan=${3:-full}; shift 2; [[ $# -gt 0 && $1 != -P* ]] && shift
	rundir=run/$config; [[ $plan == shots ]] && rundir=run/$config-shots
	[[ -d $here/world-pristine ]] || { echo "run 'run.sh prepare' first" >&2; exit 2; }
	mkdir -p "$here/bench/$rundir/saves"
	rm -rf "$here/bench/$rundir/saves/chloridebench" "$here/bench/$rundir/debug"
	cp -r "$here/world-pristine" "$here/bench/$rundir/saves/chloridebench"
	rm -f "$out/results-$config-$run.jsonl" "$out/log-$config-$run.txt"
fi
mkdir -p "$here/bench/$rundir/config"
# first-launch screens off, sound muted, no pause when the (invisible) window has no focus
if [[ ! -f $here/bench/$rundir/options.txt ]]; then
	printf 'onboardAccessibility:false\npauseOnLostFocus:false\nsoundCategory_master:0.0\nnarrator:0\ntutorialStep:none\nskipMultiplayerWarning:true\njoinedFirstServer:true\n' > "$here/bench/$rundir/options.txt"
fi
extra=(); queue=("$testko" "CHL-25B" "chloride fase2.5 bench $config $run" --); [[ -n ${BENCH_NOQUEUE:-} ]] && queue=()
jvm=()
# suffixes: -zgc (generational ZGC instead of G1), -g1p (G1 with a 20 ms pause goal), -stack (the four own performance mods)
gcbase=${config%-zgc}; [[ $gcbase != "$config" ]] && jvm+=(-XX:+UseZGC)
g1base=${gcbase%-g1p}; [[ $g1base != "$gcbase" ]] && jvm+=(-XX:MaxGCPauseMillis=20)
base=${g1base%-stack}; [[ $base != "$g1base" ]] && { [[ -n $stack ]] || { echo "no stack jars" >&2; exit 2; }; extra+=("-PextraJars=$stack"); }
case $base in
	vanilla) extra+=(-PfabricApi=true) ;;
	sodium) [[ -f $sodium ]] || { echo "missing $sodium" >&2; exit 2; }; extra+=(-PfabricApi=true "-PsodiumJar=$sodium") ;;
	chloride|chloride-*)
		jar=$chloride; variant=${base#chloride}
		[[ $variant == -f1 ]] && { jar=$chloride_f1; variant=; }; [[ $variant == -f2 ]] && { jar=$here/jars/chloride-f2old.jar; variant=; }
		[[ -f $jar ]] || { echo "missing $jar" >&2; exit 2; }; extra+=(-PfabricApi=true "-PchlorideJar=$jar")
		cfg="$here/bench/$rundir/config/chloride.json"
		rm -f "$cfg"   # shipped defaults unless the variant writes a file
		case $variant in
			"") ;;
			-nocull) echo '{"configVersion":1,"performance":{"faceCulling":false}}' > "$cfg" ;;
			-nomesh) echo '{"configVersion":1,"modules":{"mesh":false}}' > "$cfg" ;;
			-nogpu) echo '{"configVersion":1,"modules":{"gpu":false}}' > "$cfg" ;;
			-nograss) echo '{"configVersion":1,"quality":{"betterGrass":"off"}}' > "$cfg" ;;
			-smooth) echo '{"configVersion":1,"performance":{"smoothFps":true}}' > "$cfg" ;;   # K2.8 is defined with Smooth FPS on
			-safe) echo '{"configVersion":1,"safeMode":true}' > "$cfg" ;;
			-nobudget) jvm+=(-Dchloride.gpu.uploadBudget=false) ;;       # phase 2 mechanisms one at a time
			-noincr) jvm+=(-Dchloride.gpu.plan.incremental=false) ;;
			-noqueue) jvm+=(-Dchloride.mesh.queue=false) ;;
			-noguard) jvm+=(-Dchloride.graphGuard=false) ;;               # exact frustum every frame (no guard band around the view)
			*) echo "unknown variant $config" >&2; exit 2 ;;
		esac ;;
	*) echo "unknown config $config" >&2; exit 2 ;;
esac
extra+=("-PgcLog=$out/gc-$config-$run.log"); rm -f "$out/gc-$config-$run.log"
[[ ${#jvm[@]} -gt 0 ]] && extra+=("-PjvmArgs=${jvm[*]}")
xvfb_out=$(mktemp)
Xvfb -displayfd 3 -screen 0 ${W}x${H}x24 -nolisten tcp 3>"$xvfb_out" >/dev/null 2>&1 &
xvfb_pid=$!
smi_pid=
trap 'kill $xvfb_pid $smi_pid 2>/dev/null || true; rm -f "$xvfb_out"' EXIT
for _ in $(seq 100); do
	[[ -s $xvfb_out ]] && xdisp=":$(tr -dc 0-9 < "$xvfb_out")"
	[[ -n ${xdisp:-} && -S /tmp/.X11-unix/X${xdisp#:} ]] && break
	sleep 0.1
done
[[ -n ${xdisp:-} && -S /tmp/.X11-unix/X${xdisp#:} ]] || { echo "Xvfb did not start" >&2; exit 2; }
echo "Xvfb on $xdisp (pid $xvfb_pid), ${W}x${H}"
nvidia-smi --query-gpu=timestamp,utilization.gpu,utilization.memory,memory.used,power.draw,temperature.gpu,clocks.gr --format=csv,nounits -lms 500 \
	> "$out/gpu-$config-$run.csv" 2>/dev/null &
smi_pid=$!
log="$here/logs/$config-$run-$(date +%H%M%S).log"
set +e
# the machine is shared with other projects' test suites: the measured game gets a high CPU weight in its own user scope, so
# it is scheduled ahead of them whenever it wants a core (no root needed; nothing of the other jobs is touched)
systemd-run --user --scope --quiet -p CPUWeight=${BENCH_WEIGHT:-10000} -- \
"${queue[@]}" timeout 20m \
	env -u DISPLAY -u WAYLAND_DISPLAY DISPLAY="$xdisp" SDL_VIDEODRIVER=x11 SDL_AUDIODRIVER=dummy \
	VK_ICD_FILENAMES=/usr/share/vulkan/icd.d/nvidia_icd.json VK_DRIVER_FILES=/usr/share/vulkan/icd.d/nvidia_icd.json \
	__EGL_VENDOR_LIBRARY_FILENAMES=/usr/share/glvnd/egl_vendor.d/10_nvidia.json \
	"$gradle" -p "$here/bench" --no-daemon --no-configuration-cache --max-workers=2 -Dorg.gradle.jvmargs=-Xmx1g \
	"-PrunDir=$rundir" "-Pb_mode=$([[ $mode == prepare ]] && echo prepare || echo bench)" "-Pb_config=$config" "-Pb_run=$run" "-Pb_plan=$plan" \
	"-Pb_out=$out" "-Pwidth=$W" "-Pheight=$H" "-Pb_calmWait=${BENCH_CALM:-75}" "-Pb_tries=${BENCH_TRIES:-3}" "-Pb_calmLimit=${BENCH_CALMLIMIT:-6}" "-Pb_maxForeign=${BENCH_MAXFOREIGN:-7.5}" "${extra[@]}" "$@" runClient > "$log" 2>&1
rc=$?
set -e
# keep the vanilla profiler reports of this run (the run directory is wiped before the next run)
if compgen -G "$here/bench/$rundir/debug/profiling/*.zip" > /dev/null; then
	mkdir -p "$out/prof/$config-$run"; cp "$here/bench/$rundir/debug/profiling/"*.zip "$out/prof/$config-$run/"
fi
[[ -f $here/bench/$rundir/config/chloride.json ]] && cp "$here/bench/$rundir/config/chloride.json" "$out/chloride-json-$config-$run.json"
# the game's own log of this run: what the visual/log check reads (warnings, stack traces)
[[ -f $here/bench/$rundir/logs/latest.log ]] && gzip -c "$here/bench/$rundir/logs/latest.log" > "$here/logs/game-$config-$run.log.gz"
echo "exit $rc  log $log"
grep -E "\[bench\]|BUILD (SUCCESSFUL|FAILED)" "$log" | sed -E 's/^.*\[bench\] //' | tail -${TAIL:-60} || true
grep -nE "Mixin apply|InvalidInjection|InjectionError|MixinTransformerError|VK_ERROR|Exception in|Caused by|FAILED|NullPointerException|Better (Grass|Snow)|Chloride.*(failed|disabled|veto|fallback|could not)" "$log" | grep -v "swapchain out of date" | head -20 || true
if [[ $mode == prepare && $rc == 0 ]]; then
	rm -rf "$here/world-pristine"
	cp -r "$here/bench/$rundir/saves/chloridebench" "$here/world-pristine"
	rm -f "$here/world-pristine/session.lock"
	du -sh "$here/world-pristine"
fi
# /tmp is a small tmpfs: drop the world copy of this run and compress what is kept
rm -rf "$here/bench/$rundir/saves/chloridebench" "$here/bench/$rundir/debug" "$here/bench/$rundir/logs"
gzip -f "$out"/frames/"$config-$run"-*.csv 2>/dev/null || true
gzip -f "$log" 2>/dev/null || true
exit $rc
