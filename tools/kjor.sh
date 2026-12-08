#!/usr/bin/env bash
# Chloride's build and test runs, headless. Everything that starts Minecraft can go through a shared test queue
# (set TESTKO to a queue script that takes "<agent> <label> -- <command...>"); without TESTKO the command runs directly.
#
#   tools/kjor.sh bygg            ./gradlew build (module borders, lang check, compile, jar)
#   tools/kjor.sh server          runGameTest: the server starts without the client-only mod
#   tools/kjor.sh klient [args]   runClientGameTest on a private Xvfb display (never a window on the desktop)
#   tools/kjor.sh safe            the client test with -Dchloride.safeMode=true
#   tools/kjor.sh vulkan [args]   the client test on Minecraft's Vulkan backend (-Pvulkan), on the same Xvfb display
#
# Extra Gradle arguments are passed on, e.g.
#   tools/kjor.sh klient -PclientTests=ChlorideClientTest,CompatClientGameTest -PextraJars=/path/a.jar,/path/b.jar
#
# Environment: JAVA_HOME (a JDK 25; required unless java 25 is on PATH), TESTKO (optional queue script),
# SKJERM (Xvfb display, default :161), plus any Vulkan loader variables you need (VK_ICD_FILENAMES, ...).
# Logs: build/resultat/<name>.log (or $LOGG.log); screenshots: build/run/clientGameTest/screenshots/.
cd "$(dirname "$0")/.." || exit 1
exec 9>.build.lock
flock -x 9
if [ -n "${JAVA_HOME:-}" ]; then
	export JAVA_HOME
elif ! command -v java > /dev/null; then
	echo "Set JAVA_HOME to a JDK 25 (or put java 25 on PATH)." >&2
	exit 2
fi
SKJERM="${SKJERM:-:161}"
NAVN="${1:?bygg | server | klient | safe | vulkan}"; shift
UT=build/resultat; mkdir -p "$UT"
G="./gradlew --no-daemon --no-configuration-cache"
kjor() {
	if [ -n "${TESTKO:-}" ]; then
		"$TESTKO" chloride "$NAVN" -- timeout 45m "$@" > "$UT/${LOGG:-$NAVN}.log" 2>&1
	else
		timeout 45m "$@" > "$UT/${LOGG:-$NAVN}.log" 2>&1
	fi
	local rc=$?
	echo "== $NAVN rc=$rc"
	grep -E "BUILD (SUCCESSFUL|FAILED)|required tests|tests? (passed|failed)|checks passed|AssertionError|Chloride [0-9]|companions|safe mode|Mod Menu|clientTests:|error:" "$UT/${LOGG:-$NAVN}.log" | cut -c1-260
	return $rc
}
xvfb() {
	pgrep -f "Xvfb $SKJERM " > /dev/null || (Xvfb "$SKJERM" -screen 0 1280x720x24 -nolisten tcp > /dev/null 2>&1 9>&- &)
	sleep 1
}
# no desktop window, no sound
klientmiljo=(env -u WAYLAND_DISPLAY SDL_VIDEODRIVER=x11 SDL_AUDIODRIVER=dummy ALSOFT_DRIVERS=null DISPLAY="$SKJERM")
case "$NAVN" in
	bygg) kjor $G build "$@" ;;
	server) kjor $G runGameTest "$@" ;;
	klient) xvfb; kjor "${klientmiljo[@]}" $G runClientGameTest "$@" ;;
	safe) xvfb; kjor "${klientmiljo[@]}" $G runClientGameTest -Pchloride.safeMode=true "$@" ;;
	vulkan) xvfb; kjor "${klientmiljo[@]}" $G runClientGameTest -Pvulkan=true "$@" ;;
	*) echo "unknown run: $NAVN"; exit 2 ;;
esac
