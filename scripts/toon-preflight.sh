#!/usr/bin/env bash
set -eu

if pgrep -x Xvfb >/dev/null || ps -C java -o args= |
  awk '/GradleDaemon|GradleWrapperMain|net\.fabricmc|net\.minecraft|net\.neoforged/ { found=1 } END { exit !found }'; then
  echo 'BLOCKED: Minecraft, Gradle, or Xvfb is still running.' >&2
  exit 1
fi

available=$(awk '/^MemAvailable:/ { print $2 }' /proc/meminfo)
awk -v available="$available" 'BEGIN {
  gib = available / 1048576
  if (gib < 10) {
    printf "BLOCKED: MemAvailable %.2f GiB < 10 GiB\n", gib > "/dev/stderr"
    exit 1
  }
  printf "PREFLIGHT PASS: MemAvailable %.2f GiB\n", gib
}'
