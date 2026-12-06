#!/usr/bin/env bash
set -euo pipefail

adb wait-for-device

for attempt in $(seq 1 60); do
  if adb shell service check package 2>/dev/null | grep -q 'Service package: found'; then
    break
  fi
  sleep 5
done

if ! adb shell service check package 2>/dev/null | grep -q 'Service package: found'; then
  adb shell getprop || true
  adb logcat -b all -d -t 3000 || true
  echo "Android package service never became available."
  exit 1
fi

gradle :app:connectedDebugAndroidTest --stacktrace --no-daemon

python3 - <<'PY'
import glob
import sys
import xml.etree.ElementTree as ET

reports = glob.glob("app/build/outputs/androidTest-results/connected/debug/**/*.xml", recursive=True)
if not reports:
    print("No Android instrumentation XML reports were generated.")
    sys.exit(1)

totals = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
for report in reports:
    root = ET.parse(report).getroot()
    for key in totals:
        totals[key] += int(root.attrib.get(key, 0))

print(f"Instrumentation result totals: {totals}")
if totals["tests"] < 1 or totals["failures"] or totals["errors"]:
    print("Instrumentation run is empty or contains failures/errors.")
    sys.exit(1)
PY
