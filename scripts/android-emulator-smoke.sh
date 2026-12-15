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
python3 -m http.server "$HTTP_PORT" --bind 0.0.0.0 --directory scripts/http-fixture \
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
        return 0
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
    match = next((n for n in nodes if n.attrib.get("class") == "android.widget.EditText" and n.attrib.get("text") == "Search or enter URL"), None)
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
dump_accessibility_tree
read -r ADDRESS_X ADDRESS_Y < <(find_node_center address)
adb shell input tap "$ADDRESS_X" "$ADDRESS_Y"
adb shell input text "http://10.0.2.2:$HTTP_PORT/"
adb shell input keyevent 66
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
