#!/usr/bin/env bash
# Stand-in for a shared test queue: noqueue.sh <agent> <label> -- <command...> runs <command> directly.
# Point TESTKO at your own queue script to serialise Minecraft runs with other jobs on the machine.
shift 2
[ "${1:-}" = "--" ] && shift
exec "$@"
