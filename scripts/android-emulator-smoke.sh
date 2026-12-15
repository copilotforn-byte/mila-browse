#!/usr/bin/env bash
set -Eeuo pipefail

PACKAGE_NAME="com.milagrobrowser.app"
APK_PATH="${1:-artifacts/apk/app-debug.apk}"
ARTIFACT_ROOT="artifacts"

if [[ ! -f "$APK_PATH" ]]; then
  echo "Debug APK not found: $APK_PATH" >&2
  exit 2
fi

adb wait-for-device
SDK_LEVEL="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
ARTIFACT_DIR="$ARTIFACT_ROOT/emulator-api-$SDK_LEVEL"
mkdir -p "$ARTIFACT_DIR"

capture_evidence() {
  local exit_code=$?
  adb logcat -d -v threadtime > "$ARTIFACT_DIR/logcat.txt" 2>&1 || true
  adb shell dumpsys activity activities > "$ARTIFACT_DIR/activities.txt" 2>&1 || true
  adb shell dumpsys window windows > "$ARTIFACT_DIR/windows.txt" 2>&1 || true
  adb shell ps -A > "$ARTIFACT_DIR/processes.txt" 2>&1 || true
  adb shell getprop > "$ARTIFACT_DIR/device-properties.txt" 2>&1 || true
  adb exec-out screencap -p > "$ARTIFACT_DIR/screenshot.png" 2>/dev/null || true
  adb shell uiautomator dump /sdcard/mila-window.xml > "$ARTIFACT_DIR/uiautomator-dump.txt" 2>&1 || true
  adb pull /sdcard/mila-window.xml "$ARTIFACT_DIR/window.xml" >/dev/null 2>&1 || true
  if [[ -n "${HTTP_SERVER_PID:-}" ]]; then
    kill "$HTTP_SERVER_PID" >/dev/null 2>&1 || true
  fi
  if [[ "$exit_code" -ne 0 ]]; then
    echo "Emulator smoke test failed with exit code $exit_code. Recent app crash records:" >&2
    grep -nE 'FATAL EXCEPTION|ANR in com\.milagrobrowser\.app|Process: com\.milagrobrowser\.app.*has died|Fatal signal' "$ARTIFACT_DIR/logcat.txt" | tail -80 >&2 || true
  fi
  return "$exit_code"
}
trap capture_evidence EXIT

case "$SDK_LEVEL" in
  28|35) ;;
  *) echo "Unexpected Android API level: $SDK_LEVEL" >&2; exit 3 ;;
esac

HTTP_PORT="${MILA_HTTP_SMOKE_PORT:-8765}"
HTTP_BASE_URL="http://10.0.2.2:$HTTP_PORT"
HTTP_REQUEST_LOG="$ARTIFACT_DIR/http-fixture-requests.jsonl"
: > "$HTTP_REQUEST_LOG"
python3 scripts/http-fixture/server.py "$HTTP_PORT" "$HTTP_REQUEST_LOG" \
  >"$ARTIFACT_DIR/http-fixture-server.log" 2>&1 &
HTTP_SERVER_PID=$!
for attempt in $(seq 1 20); do
  if python3 - "$HTTP_PORT" <<'PYHTTP'
import sys, urllib.request
try:
    with urllib.request.urlopen(f"http://127.0.0.1:{sys.argv[1]}/", timeout=1) as response:
        raise SystemExit(0 if response.status == 200 and b"HTTP_BROWSER_FIXTURE_OK" in response.read() else 1)
except Exception:
    raise SystemExit(1)
PYHTTP
  then
    break
  fi
  sleep 1
done
if ! kill -0 "$HTTP_SERVER_PID" 2>/dev/null; then
  echo "Could not start local HTTP compatibility fixture." >&2
  exit 6
fi

printf 'Android API: %s\n' "$SDK_LEVEL"
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r "$APK_PATH"
adb shell pm clear "$PACKAGE_NAME" >/dev/null
adb logcat -c
adb shell monkey -p "$PACKAGE_NAME" -c android.intent.category.LAUNCHER 1

wait_for_resumed_activity() {
  local expected_regex="$1"
  local timeout_seconds="$2"
  local resumed=""
  for attempt in $(seq 1 "$timeout_seconds"); do
    resumed="$(adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | grep -E "$expected_regex" | head -1 || true)"
    if [[ -n "$resumed" ]]; then
      printf '%s\n' "$resumed"
      return 0
    fi
    sleep 1
  done
  return 1
}

MAIN_ACTIVITY="$(wait_for_resumed_activity "$PACKAGE_NAME/.*MainActivity" 45)" || {
  echo "Mila Browse dashboard did not become the resumed activity." >&2
  exit 10
}
echo "Dashboard launched: $MAIN_ACTIVITY"

# UIAutomator can briefly report a null accessibility root while Android 12+
# is attaching the first app window. Retry until a fresh, complete hierarchy
# arrives; never use a stale file left by an earlier attempt.
dump_accessibility_tree() {
  local attempt
  local remote_path="/sdcard/mila-window.xml"
  for attempt in $(seq 1 20); do
    adb shell rm -f "$remote_path" >/dev/null 2>&1 || true
    if adb shell uiautomator dump "$remote_path" >"$ARTIFACT_DIR/uiautomator-attempt-$attempt.txt" 2>&1 \
      && adb shell test -s "$remote_path" >/dev/null 2>&1; then
      if adb pull "$remote_path" "$ARTIFACT_DIR/current-window.xml" >/dev/null 2>&1 \
        && grep -q '<hierarchy' "$ARTIFACT_DIR/current-window.xml"; then
        # Pixel Launcher can show its own ANR dialog during a cold API 35 boot.
        # Do not mistake the system dialog for the app's accessibility tree.
        if grep -q "package=\"$PACKAGE_NAME\"" "$ARTIFACT_DIR/current-window.xml"; then
          return 0
        fi
        if grep -qi "isn't responding" "$ARTIFACT_DIR/current-window.xml"; then
          read -r WAIT_X WAIT_Y < <(python3 - "$ARTIFACT_DIR/current-window.xml" <<'PYWAIT'
import re
import sys
import xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for node in root.iter("node"):
    attrs = node.attrib
    if attrs.get("text") == "Wait" and attrs.get("clickable") == "true":
        values = [int(value) for value in re.findall(r"-?\d+", attrs.get("bounds", ""))]
        if len(values) == 4:
            print((values[0] + values[2]) // 2, (values[1] + values[3]) // 2)
            raise SystemExit(0)
raise SystemExit(1)
PYWAIT
          ) || true
          if [[ -n "${WAIT_X:-}" && -n "${WAIT_Y:-}" ]]; then
            echo "System launcher is unresponsive; tapping Wait and retrying app window attachment." >&2
            adb shell input tap "$WAIT_X" "$WAIT_Y" || true
          fi
        fi
      fi
    fi
    sleep 1
  done
  echo "UIAutomator did not produce an accessibility hierarchy after 20 attempts." >&2
  tail -40 "$ARTIFACT_DIR/uiautomator-attempt-$attempt.txt" >&2 || true
  adb shell dumpsys activity activities | tail -100 >&2 || true
  exit 5
}

find_node_center() {
  local selector="$1"
  python3 - "$ARTIFACT_DIR/current-window.xml" "$selector" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

path, selector = sys.argv[1:]
root = ET.parse(path).getroot()
nodes = list(root.iter("node"))
match = None
if selector == "new":
    match = next((n for n in nodes if n.attrib.get("content-desc") == "New" and n.attrib.get("clickable") == "true"), None)
elif selector == "edit":
    fields = [n for n in nodes if n.attrib.get("class") == "android.widget.EditText"]
    match = fields[-1] if fields else None
elif selector == "address":
    fields = [n for n in nodes if n.attrib.get("class") == "android.widget.EditText"]
    match = fields[0] if fields else None
elif selector == "new-tab":
    match = next((n for n in nodes if n.attrib.get("content-desc") == "New tab" and n.attrib.get("clickable") == "true"), None)
elif selector == "profile-one":
    match = next((n for n in nodes if n.attrib.get("content-desc", "").startswith("Open MilaCITest profile")), None)
elif selector == "profile-two":
    match = next((n for n in nodes if n.attrib.get("content-desc", "").startswith("Open MilaCITestTwo profile")), None)
elif selector == "create":
    match = next((n for n in nodes if (n.attrib.get("text") == "Create" or n.attrib.get("content-desc") == "Create") and n.attrib.get("clickable") == "true"), None)
if match is None:
    print(f"Could not locate accessibility target: {selector}", file=sys.stderr)
    print(ET.tostring(root, encoding="unicode")[:12000], file=sys.stderr)
    sys.exit(4)
bounds = match.attrib.get("bounds", "")
coords = [int(v) for v in re.findall(r"-?\d+", bounds)]
if len(coords) != 4:
    raise SystemExit(f"Invalid bounds for {selector}: {bounds}")
print((coords[0] + coords[2]) // 2, (coords[1] + coords[3]) // 2)
PY
}

open_new_tab() {
  dump_accessibility_tree
  read -r NEW_TAB_X NEW_TAB_Y < <(find_node_center new-tab)
  adb shell input tap "$NEW_TAB_X" "$NEW_TAB_Y"
  sleep 1
}

navigate_to_fixture() {
  local target="$1"
  dump_accessibility_tree
  read -r ADDRESS_X ADDRESS_Y < <(find_node_center address)
  adb shell input tap "$ADDRESS_X" "$ADDRESS_Y"
  adb shell input text "$target"
  adb shell input keyevent 66
}

report_offset() {
  wc -l < "$HTTP_REQUEST_LOG"
}

wait_for_storage_report() {
  local expected_local="$1"
  local expected_profile_cookie="$2"
  local expected_js_cookie="$3"
  local expected_request_marker="$4"
  local start_line="$5"
  python3 - "$HTTP_REQUEST_LOG" "$expected_local" "$expected_profile_cookie" \
    "$expected_js_cookie" "$expected_request_marker" "$start_line" <<'PYREPORT'
import json
import sys
import time
from pathlib import Path

path = Path(sys.argv[1])
expected_local, expected_profile_cookie, expected_js_cookie, expected_marker = sys.argv[2:6]
start_line = int(sys.argv[6])
for _ in range(60):
    try:
        lines = path.read_text(encoding="utf-8").splitlines()
    except FileNotFoundError:
        lines = []
    for line in lines[start_line:]:
        try:
            record = json.loads(line)
        except Exception:
            continue
        if record.get("path") != "/report":
            continue
        request_cookie = record.get("requestCookie", "")
        if (record.get("local") != expected_local or
                record.get("profileCookie") != expected_profile_cookie or
                record.get("jsCookie") != expected_js_cookie):
            continue
        if expected_marker == "EMPTY":
            if "mila_profile_marker=PROFILE_ONE" in request_cookie or \
                    "mila_profile_marker=PROFILE_TWO" in request_cookie or \
                    "mila_profile_js=PROFILE_ONE" in request_cookie or \
                    "mila_profile_js=PROFILE_TWO" in request_cookie:
                continue
        else:
            if (f"mila_profile_marker={expected_marker}" not in request_cookie or
                    f"mila_profile_js={expected_marker}" not in request_cookie):
                continue
        print("PASS profile storage: " + expected_local + "/" + expected_profile_cookie)
        raise SystemExit(0)
    time.sleep(0.5)
print("Profile storage isolation report did not match: local=" + expected_local +
      " cookie=" + expected_profile_cookie + " request marker=" + expected_marker,
      file=sys.stderr)
if path.exists():
    print(path.read_text(encoding="utf-8")[-8000:], file=sys.stderr)
raise SystemExit(1)
PYREPORT
}

bring_dashboard() {
  adb shell am start -n "$PACKAGE_NAME/.MainActivity" >/dev/null
  wait_for_resumed_activity "$PACKAGE_NAME/.*MainActivity" 40 >/dev/null || {
    echo "Mila Browse dashboard did not return to foreground." >&2
    exit 16
  }
}

open_profile_tile() {
  local selector="$1"
  dump_accessibility_tree
  read -r PROFILE_X PROFILE_Y < <(find_node_center "$selector")
  adb shell input tap "$PROFILE_X" "$PROFILE_Y"
  wait_for_resumed_activity "$PACKAGE_NAME/.*(BrowserActivity|ProfileBrowserSlot[0-9][0-9]Activity)" 60 >/dev/null || {
    echo "Could not foreground the requested profile browser." >&2
    exit 17
  }
}

sleep 2
dump_accessibility_tree
read -r NEW_X NEW_Y < <(find_node_center new)
adb shell input tap "$NEW_X" "$NEW_Y"
sleep 1
dump_accessibility_tree
read -r INPUT_X INPUT_Y < <(find_node_center edit)
adb shell input tap "$INPUT_X" "$INPUT_Y"
adb shell input text 'MilaCITest'
adb shell input keyevent 4
sleep 1
dump_accessibility_tree
read -r CREATE_X CREATE_Y < <(find_node_center create)
adb shell input tap "$CREATE_X" "$CREATE_Y"

PROFILE_ACTIVITY="$(wait_for_resumed_activity "$PACKAGE_NAME/.*(BrowserActivity|ProfileBrowserSlot[0-9][0-9]Activity)" 60)" || {
  echo "A newly created profile did not open its browser activity." >&2
  adb shell dumpsys activity activities | tail -160 >&2 || true
  exit 11
}
echo "Profile browser opened: $PROFILE_ACTIVITY"

# Assert the extracted browser chrome and the WebView viewport are attached to
# the profile Activity on both Android API levels.
dump_accessibility_tree
python3 - "$ARTIFACT_DIR/current-window.xml" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
nodes = [node.attrib for node in root.iter("node")]
checks = {
    "profile identity": any(
        node.get("content-desc", "") == "MilaCITest"
        or node.get("content-desc", "").startswith("MilaCITest ")
        for node in nodes
    ),
    "address field": any(node.get("class") == "android.widget.EditText" and node.get("text") == "Search or enter URL" for node in nodes),
    "back control": any(node.get("content-desc") == "Back" for node in nodes),
    "tab counter": any(re.fullmatch(r"\d+ open tabs", node.get("content-desc", "")) for node in nodes),
    "new-tab control": any(node.get("content-desc") == "New tab" for node in nodes),
    "more menu": any(node.get("content-desc", "").startswith("More options") for node in nodes),
    "WebView viewport": any(node.get("class") == "android.webkit.WebView" for node in nodes),
}
for label, passed in checks.items():
    print(("PASS" if passed else "FAIL") + " browser chrome: " + label)
if not all(checks.values()):
    print(ET.tostring(root, encoding="unicode")[:16000], file=sys.stderr)
    raise SystemExit(14)
PY

# Real HTTP is part of browser compatibility. The host-side fixture is reached
# through the Android Emulator host bridge, so this catches a cleartext-policy
# regression in the merged application manifest.
navigate_to_fixture "$HTTP_BASE_URL/"
HTTP_PAGE_LOADED=false
for attempt in $(seq 1 30); do
  dump_accessibility_tree
  if grep -q 'HTTP_BROWSER_FIXTURE_OK' "$ARTIFACT_DIR/current-window.xml" \
    && grep -q 'HTTP_JS_OK' "$ARTIFACT_DIR/current-window.xml"; then
    HTTP_PAGE_LOADED=true
    break
  fi
  sleep 1
done
if [[ "$HTTP_PAGE_LOADED" != true ]]; then
  echo "Browser did not load the HTTP compatibility fixture with JavaScript." >&2
  exit 15
fi
echo "HTTP_SMOKE_OK api=$SDK_LEVEL"

# Verify two user profiles do not share WebView cookies or localStorage and
# both retain their own values after switching browser tasks.
open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check?set=PROFILE_ONE"
wait_for_storage_report PROFILE_ONE PROFILE_ONE PROFILE_ONE PROFILE_ONE "$REPORT_OFFSET"

# Keep the first browser task alive while bringing the separate dashboard task forward.
bring_dashboard
dump_accessibility_tree
read -r NEW_X NEW_Y < <(find_node_center new)
adb shell input tap "$NEW_X" "$NEW_Y"
sleep 1
dump_accessibility_tree
read -r INPUT_X INPUT_Y < <(find_node_center edit)
adb shell input tap "$INPUT_X" "$INPUT_Y"
adb shell input text 'MilaCITestTwo'
adb shell input keyevent 4
sleep 1
dump_accessibility_tree
read -r CREATE_X CREATE_Y < <(find_node_center create)
adb shell input tap "$CREATE_X" "$CREATE_Y"
wait_for_resumed_activity "$PACKAGE_NAME/.*(BrowserActivity|ProfileBrowserSlot[0-9][0-9]Activity)" 60 >/dev/null || {
  echo "The second profile did not open its browser activity." >&2
  exit 18
}

open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check"
wait_for_storage_report EMPTY EMPTY EMPTY EMPTY "$REPORT_OFFSET"

open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check?set=PROFILE_TWO"
wait_for_storage_report PROFILE_TWO PROFILE_TWO PROFILE_TWO PROFILE_TWO "$REPORT_OFFSET"

# Reopen profile one and confirm its values survived switching to profile two.
bring_dashboard
open_profile_tile profile-one
open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check"
wait_for_storage_report PROFILE_ONE PROFILE_ONE PROFILE_ONE PROFILE_ONE "$REPORT_OFFSET"

# Reopen profile two and confirm its values also survived the reverse switch.
bring_dashboard
open_profile_tile profile-two
open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check"
wait_for_storage_report PROFILE_TWO PROFILE_TWO PROFILE_TWO PROFILE_TWO "$REPORT_OFFSET"

echo "PROFILE_ISOLATION_SMOKE_OK api=$SDK_LEVEL"

adb logcat -d -v threadtime > "$ARTIFACT_DIR/live-logcat.txt"
if ! grep -E 'Browser entry: profile=.*route=(NamedWebViewProfile|IsolatedProcess)' "$ARTIFACT_DIR/live-logcat.txt" >/dev/null; then
  echo "No successful profile storage route was logged during browser entry." >&2
  exit 12
fi

if adb logcat -d -v brief | grep -E 'FATAL EXCEPTION|ANR in com\.milagrobrowser\.app|Process: com\.milagrobrowser\.app.*has died|Fatal signal' >/dev/null; then
  echo "Android reported an application crash or ANR during the profile launch smoke test." >&2
  exit 13
fi

printf 'EMULATOR_SMOKE_OK api=%s package=%s\n' "$SDK_LEVEL" "$PACKAGE_NAME"
echo "Profile creation and isolated browser launch passed."
