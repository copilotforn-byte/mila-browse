#!/usr/bin/env bash
set -Eeuo pipefail

PACKAGE_NAME="com.milagrobrowser.app"
APK_PATH="${1:-artifacts/apk/app-debug.apk}"
ARTIFACT_ROOT="${MILA_ARTIFACT_ROOT:-artifacts}"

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
  31|36) ;;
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
        # Android's UIAutomator dump can show the app behind a system ANR dialog.
        # Inspect WindowManager as well; only the emulator's Pixel Launcher is
        # eligible for dismissal here, never Mila Browse or a website renderer.
        adb shell dumpsys window windows > "$ARTIFACT_DIR/current-windows.txt" 2>&1 || true
        if grep -q 'Application Not Responding: com.google.android.apps.nexuslauncher' \
          "$ARTIFACT_DIR/current-windows.txt"; then
          local anr_path="/sdcard/mila-anr-window.xml"
          adb shell rm -f "$anr_path" >/dev/null 2>&1 || true
          adb shell uiautomator dump "$anr_path" >"$ARTIFACT_DIR/launcher-anr-dump.txt" 2>&1 || true
          adb pull "$anr_path" "$ARTIFACT_DIR/launcher-anr-window.xml" >/dev/null 2>&1 || true
          local action_x="" action_y="" action=""
          read -r action_x action_y action < <(python3 - "$ARTIFACT_DIR/launcher-anr-window.xml" <<'PYANR'
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
path = Path(sys.argv[1])
if path.exists():
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError:
        root = ET.Element("hierarchy")
    nodes = list(root.iter("node"))
    for wanted, action in (("Close app", "CLOSE"), ("Wait", "WAIT")):
        for node in nodes:
            attrs = node.attrib
            if attrs.get("text") == wanted and attrs.get("clickable") == "true":
                coords = [int(value) for value in re.findall(r"-?\d+", attrs.get("bounds", ""))]
                if len(coords) == 4:
                    print((coords[0] + coords[2]) // 2,
                          (coords[1] + coords[3]) // 2, action)
                    raise SystemExit(0)
raise SystemExit(1)
PYANR
          ) || true
          if [[ -n "$action_x" && -n "$action_y" && "$action" == "CLOSE" ]]; then
            echo "Pixel Launcher is unresponsive; dismissing only its system ANR dialog." >&2
            adb shell input tap "$action_x" "$action_y" >/dev/null 2>&1 || true
          else
            echo "Pixel Launcher is unresponsive; restarting only the emulator launcher process." >&2
            adb shell am force-stop com.google.android.apps.nexuslauncher >/dev/null 2>&1 || true
          fi
          sleep 2
          continue
        fi
        if grep -q "package=\"$PACKAGE_NAME\"" "$ARTIFACT_DIR/current-window.xml"; then
          return 0
        fi
      fi
    fi
    sleep 1
  done
  echo "UIAutomator did not produce an unobstructed app accessibility hierarchy after 20 attempts." >&2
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
    match = next((n for n in nodes if
        n.attrib.get("resource-id", "").endswith(":id/browser_address")), None)
elif selector == "new-tab":
    match = next((n for n in nodes if n.attrib.get("content-desc") == "New tab" and n.attrib.get("clickable") == "true"), None)
elif selector == "more-options":
    match = next((n for n in nodes if n.attrib.get("content-desc", "").startswith("More options") and n.attrib.get("clickable") == "true"), None)
elif selector == "home":
    match = next((n for n in nodes if n.attrib.get("content-desc") == "Home" and n.attrib.get("clickable") == "true"), None)
elif selector == "tabs":
    match = next((n for n in nodes if re.fullmatch(r"\d+ open tabs", n.attrib.get("content-desc", "")) and n.attrib.get("clickable") == "true"), None)
elif selector == "done":
    match = next((n for n in nodes if n.attrib.get("text") == "Done" and n.attrib.get("clickable") == "true"), None)
elif selector == "web-input":
    # WebView form controls are exposed by WebView accessibility using their HTML
    # resource-id and hint, not the parent label's text/content-description. Match
    # those stable attributes across Android 12 and 16 WebView providers.
    match = next((n for n in nodes if
        n.attrib.get("resource-id") == "web-input" or
        (n.attrib.get("class") == "android.widget.EditText" and n.attrib.get("hint") == "Web form input") or
        n.attrib.get("content-desc") == "Web form input" or
        n.attrib.get("text") == "Type into webpage"), None)
elif selector == "second-page":
    match = next((n for n in nodes if n.attrib.get("text") == "Open second test page" or n.attrib.get("content-desc") == "Open second test page"), None)
elif selector == "back":
    match = next((n for n in nodes if n.attrib.get("content-desc") == "Back" and n.attrib.get("clickable") == "true"), None)
elif selector == "forward":
    match = next((n for n in nodes if n.attrib.get("content-desc") == "Forward" and n.attrib.get("clickable") == "true"), None)
elif selector == "starter-chatgpt":
    match = next((n for n in nodes if n.attrib.get("content-desc", "").startswith("Open ChatGPT profile")), None)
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

find_accessibility_text_center() {
  local wanted="$1"
  python3 - "$ARTIFACT_DIR/current-window.xml" "$wanted" <<'PYTEXT'
import re
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
wanted = sys.argv[2]
parents = {child: parent for parent in root.iter() for child in parent}
candidates = [node for node in root.iter("node") if
    node.attrib.get("text", "") == wanted or
    node.attrib.get("content-desc", "") in {wanted, wanted + ", selected"}]
for candidate in candidates:
    current = candidate
    while current is not None:
        attrs = current.attrib
        if attrs.get("clickable") == "true" or attrs.get("checkable") == "true":
            values = [int(value) for value in re.findall(r"-?\d+", attrs.get("bounds", ""))]
            if len(values) == 4:
                print((values[0] + values[2]) // 2, (values[1] + values[3]) // 2)
                raise SystemExit(0)
        current = parents.get(current)
# Some menu providers expose the clickable item only through an exact child node.
for candidate in candidates:
    values = [int(value) for value in re.findall(r"-?\d+", candidate.attrib.get("bounds", ""))]
    if len(values) == 4:
        print((values[0] + values[2]) // 2, (values[1] + values[3]) // 2)
        raise SystemExit(0)
print(f"Could not locate clickable accessibility text: {wanted}", file=sys.stderr)
print(ET.tostring(root, encoding="unicode")[:12000], file=sys.stderr)
raise SystemExit(1)
PYTEXT
}

tap_accessibility_text() {
  local wanted="$1"
  dump_accessibility_tree
  local x y
  read -r x y < <(find_accessibility_text_center "$wanted")
  adb shell input tap "$x" "$y"
  sleep 1
}

tap_scrollable_accessibility_text() {
  local wanted="$1"
  local action x y swipe_x swipe_from swipe_to attempt
  for attempt in $(seq 1 9); do
    dump_accessibility_tree
    read -r action x y swipe_x swipe_from swipe_to < <(python3 - "$ARTIFACT_DIR/current-window.xml" "$wanted" <<'PYSCROLL'
import re
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
wanted = sys.argv[2]
def bounds(node):
    values = [int(value) for value in re.findall(r"-?\d+", node.attrib.get("bounds", ""))]
    return values if len(values) == 4 else None

scrolls = [node for node in root.iter("node") if
    node.attrib.get("class") == "android.widget.ScrollView" and
    node.attrib.get("scrollable") == "true" and bounds(node) is not None]
if not scrolls:
    raise SystemExit("No scrollable popup viewport was exposed")
# The foreground popup is normally the largest scroll view in the hierarchy.
scroll = max(scrolls, key=lambda node: (bounds(node)[2] - bounds(node)[0]) * (bounds(node)[3] - bounds(node)[1]))
scroll_bounds = bounds(scroll)
if scroll_bounds is None:
    raise SystemExit("Scrollable popup bounds were invalid")
parents = {child: parent for parent in root.iter() for child in parent}
candidates = [node for node in root.iter("node") if
    node.attrib.get("text", "") == wanted or
    node.attrib.get("content-desc", "") in {wanted, wanted + ", selected"}]
for candidate in candidates:
    current = candidate
    clickable = None
    while current is not None and current is not scroll:
        if current.attrib.get("clickable") == "true" or current.attrib.get("checkable") == "true":
            clickable = current
            break
        current = parents.get(current)
    target = clickable or candidate
    target_bounds = bounds(target)
    if target_bounds is None:
        continue
    cx = (target_bounds[0] + target_bounds[2]) // 2
    cy = (target_bounds[1] + target_bounds[3]) // 2
    if (scroll_bounds[0] <= cx <= scroll_bounds[2] and
            scroll_bounds[1] <= cy <= scroll_bounds[3]):
        print("FOUND", cx, cy, 0, 0, 0)
        raise SystemExit(0)
# Scroll the foreground popup upward to reveal later More actions.
sx = (scroll_bounds[0] + scroll_bounds[2]) // 2
print("SWIPE", 0, 0, sx, scroll_bounds[3] - 120, scroll_bounds[1] + 120)
PYSCROLL
) || {
      echo "Could not scroll to $wanted; More menu did not expose a scrollable viewport." >&2
      head -100 "$ARTIFACT_DIR/current-window.xml" >&2 || true
      exit 34
    }
    if [[ "$action" == "FOUND" ]]; then
      adb shell input tap "$x" "$y"
      sleep 1
      return 0
    fi
    adb shell input swipe "$swipe_x" "$swipe_from" "$swipe_x" "$swipe_to" 450
    sleep 0.5
  done
  echo "Could not locate $wanted after scrolling the More menu." >&2
  head -100 "$ARTIFACT_DIR/current-window.xml" >&2 || true
  exit 35
}

assert_toolbar_more_position() {
  local expected="$1"
  dump_accessibility_tree
  python3 - "$ARTIFACT_DIR/current-window.xml" "$expected" <<'PYMORE'
import re
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
expected = sys.argv[2]

def center(node):
    coords = [int(value) for value in re.findall(r"-?\d+", node.attrib.get("bounds", ""))]
    if len(coords) != 4:
        raise SystemExit(f"Missing bounds for More/address node: {node.attrib}")
    return (coords[1] + coords[3]) // 2

more = next((node for node in root.iter("node") if
    node.attrib.get("content-desc", "").startswith("More options") and node.attrib.get("clickable") == "true"), None)
address = next((node for node in root.iter("node") if
    node.attrib.get("resource-id", "").endswith(":id/browser_address")), None)
if more is None or address is None:
    print("Toolbar More or address node is missing", file=sys.stderr)
    print(ET.tostring(root, encoding="unicode")[:12000], file=sys.stderr)
    raise SystemExit(1)
more_y = center(more)
address_y = center(address)
if expected == "bottom" and more_y <= address_y + 220:
    raise SystemExit(f"Expected bottom More button; More y={more_y}, address y={address_y}")
if expected == "top" and more_y >= address_y + 160:
    raise SystemExit(f"Expected top More button; More y={more_y}, address y={address_y}")
print(f"PASS profile More placement: expected={expected} more_y={more_y} address_y={address_y}")
PYMORE
}

assert_toolbar_home_position() {
  local expected="$1"
  dump_accessibility_tree
  python3 - "$ARTIFACT_DIR/current-window.xml" "$expected" <<'PYTOOLBAR'
import re
import sys
import xml.etree.ElementTree as ET

path, expected = sys.argv[1:]
root = ET.parse(path).getroot()

def center(node):
    coords = [int(value) for value in re.findall(r"-?\d+", node.attrib.get("bounds", ""))]
    if len(coords) != 4:
        raise SystemExit(f"Missing bounds for toolbar node: {node.attrib}")
    return ((coords[0] + coords[2]) // 2, (coords[1] + coords[3]) // 2)

home = next((node for node in root.iter("node") if
    node.attrib.get("content-desc", "") == "Home" and node.attrib.get("clickable") == "true"), None)
address = next((node for node in root.iter("node") if
    node.attrib.get("resource-id", "").endswith(":id/browser_address")), None)
if home is None or address is None:
    print("Toolbar Home or address node is missing", file=sys.stderr)
    print(ET.tostring(root, encoding="unicode")[:12000], file=sys.stderr)
    raise SystemExit(1)
home_y = center(home)[1]
address_y = center(address)[1]
if expected == "bottom" and home_y <= address_y + 220:
    raise SystemExit(f"Expected bottom button bar; Home y={home_y}, address y={address_y}")
if expected == "top" and home_y >= address_y + 160:
    raise SystemExit(f"Expected top toolbar; Home y={home_y}, address y={address_y}")
print(f"PASS profile toolbar placement: expected={expected} home_y={home_y} address_y={address_y}")
PYTOOLBAR
}

configure_profile_one_bottom_toolbar() {
  local more_x more_y
  dump_accessibility_tree
  read -r more_x more_y < <(find_node_center more-options)
  adb shell input tap "$more_x" "$more_y"
  sleep 1
  tap_scrollable_accessibility_text "Settings"
  wait_for_resumed_activity "$PACKAGE_NAME/.*SettingsActivity" 35 >/dev/null || {
    echo "Profile Settings did not open from the browser More menu." >&2
    exit 30
  }
  tap_accessibility_text "Customizations"
  tap_scrollable_accessibility_text "Toolbar layout"
  tap_accessibility_text "Button bar"
  tap_scrollable_accessibility_text "Navigation dock position"
  tap_accessibility_text "Bottom"
  tap_scrollable_accessibility_text "More button position"
  tap_accessibility_text "Bottom bar"
  adb shell input keyevent 4
  wait_for_resumed_activity "$PACKAGE_NAME/.*(BrowserActivity|ProfileBrowserSlot[0-9][0-9]Activity)" 35 >/dev/null || {
    echo "Browser did not return after changing profile toolbar layout." >&2
    exit 31
  }
  sleep 1
  dump_accessibility_tree
  if ! grep -q 'PROFILE_STORAGE_CHECK' "$ARTIFACT_DIR/current-window.xml"; then
    echo "Returning from Settings did not preserve the active profile page." >&2
    echo "Current accessibility tree:" >&2
    head -160 "$ARTIFACT_DIR/current-window.xml" >&2 || true
    exit 33
  fi
  echo "PROFILE_PAGE_PRESERVED_AFTER_SETTINGS_OK api=$SDK_LEVEL"
  assert_toolbar_home_position bottom
  assert_toolbar_more_position bottom
}

open_new_tab() {
  dump_accessibility_tree
  local before_count after_count before_home_requests after_home_requests attempt
  before_home_requests="$(adb logcat -d -v threadtime -s MilaHomeBridge:I | grep -c 'Home data requested for profile=' || true)"
  before_count="$(python3 - "$ARTIFACT_DIR/current-window.xml" <<'PYTABS'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for node in root.iter("node"):
    match = re.fullmatch(r"(\d+) open tabs", node.attrib.get("content-desc", ""))
    if match:
        print(match.group(1))
        raise SystemExit(0)
raise SystemExit("Tab counter was not exposed in accessibility")
PYTABS
)"
  read -r NEW_TAB_X NEW_TAB_Y < <(find_node_center new-tab)
  adb shell input tap "$NEW_TAB_X" "$NEW_TAB_Y"
  for attempt in $(seq 1 30); do
    sleep 1
    dump_accessibility_tree
    after_count="$(python3 - "$ARTIFACT_DIR/current-window.xml" <<'PYTABS'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for node in root.iter("node"):
    match = re.fullmatch(r"(\d+) open tabs", node.attrib.get("content-desc", ""))
    if match:
        print(match.group(1))
        raise SystemExit(0)
raise SystemExit(1)
PYTABS
)" || true
    if [[ "$after_count" == "$((before_count + 1))" ]]; then
      after_home_requests="$(adb logcat -d -v threadtime -s MilaHomeBridge:I | grep -c 'Home data requested for profile=' || true)"
      # Some WebView providers expose the home document as one accessibility node
      # and suppress its HTML descendants. Verify the active document title and a
      # fresh profile-scoped Quick Access bridge request instead of relying on H1 text.
      if grep -q 'text="Mila Browse"' "$ARTIFACT_DIR/current-window.xml" &&
          (( after_home_requests > before_home_requests )); then
        echo "New tab created once with Mila Browse home data: $before_count -> $after_count"
        return 0
      fi
    elif [[ -n "$after_count" && "$after_count" != "$before_count" ]]; then
      echo "New-tab action changed count by more than one: $before_count -> $after_count" >&2
      exit 29
    fi
  done
  echo "New-tab action did not create exactly one home-preview tab: $before_count -> ${after_count:-unavailable}" >&2
  exit 29
}

navigate_to_fixture() {
  local target="$1"
  local attempt
  local typed=false
  for attempt in 1 2 3; do
    dump_accessibility_tree
    read -r ADDRESS_X ADDRESS_Y < <(find_node_center address)
    adb shell input tap "$ADDRESS_X" "$ADDRESS_Y"
    # Wait for the editor/input connection to acquire focus before sending text.
    sleep 1
    dump_accessibility_tree
    if ! python3 - "$ARTIFACT_DIR/current-window.xml" <<'PYFOCUS'
import sys
import xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
field = next((n for n in root.iter("node") if n.attrib.get("resource-id", "").endswith(":id/browser_address")), None)
if field is None or field.attrib.get("focused") != "true":
    print("Browser address field did not acquire focus", file=sys.stderr)
    if field is not None: print(field.attrib, file=sys.stderr)
    raise SystemExit(1)
PYFOCUS
    then
      echo "Address field is not focused after tap on attempt $attempt/3; retrying." >&2
      continue
    fi
    # The address editor can already contain the current page title or URL.
    # Move the caret to the end and clear the complete value before typing so
    # repeated fixture navigations never concatenate a second URL into the first.
    adb shell input keyevent 123
    adb shell input keyevent $(python3 - <<'PYDELETE'
print(" ".join(["67"] * 160))
PYDELETE
    )
    sleep 0.2
    dump_accessibility_tree
    if ! python3 - "$ARTIFACT_DIR/current-window.xml" <<'PYCLEAR'
import sys
import xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
field = next((node for node in root.iter("node") if node.attrib.get("resource-id", "").endswith(":id/browser_address")), None)
if field is None:
    print("Browser address field was missing after clear", file=sys.stderr)
    raise SystemExit(1)
# Accessibility can expose the EditText hint as node text when the actual
# editable value is empty. Accept that exact placeholder, but no URL residue.
text = field.attrib.get("text", "")
hint = field.attrib.get("hint", "")
if text not in ("", hint, "Search or enter URL"):
    print("Browser address field retained text after clear", file=sys.stderr)
    print(field.attrib, file=sys.stderr)
    raise SystemExit(1)
if field.attrib.get("focused") != "true":
    print("Browser address field lost focus while clearing", file=sys.stderr)
    print(field.attrib, file=sys.stderr)
    raise SystemExit(1)
PYCLEAR
    then
      echo "Could not clear the browser address field on attempt $attempt/3; retrying." >&2
      continue
    fi
    adb shell input text "$target"
    sleep 1
    dump_accessibility_tree
    if python3 - "$ARTIFACT_DIR/current-window.xml" "$target" <<'PYVERIFY'
import sys
import xml.etree.ElementTree as ET

path, expected = sys.argv[1:]
root = ET.parse(path).getroot()
field = next((node for node in root.iter("node") if node.attrib.get("resource-id", "").endswith(":id/browser_address")), None)
actual = field.attrib.get("text", "") if field is not None else ""
focused = field.attrib.get("focused", "false") if field is not None else "false"
if actual != expected or focused != "true":
    print(f"Address entry mismatch; expected={expected!r} actual={actual!r} focused={focused}", file=sys.stderr)
    if field is not None: print(field.attrib, file=sys.stderr)
    raise SystemExit(1)
print("Browser address entry and focus verified")
PYVERIFY
    then
      typed=true
      break
    fi
    echo "Address entry incomplete on attempt $attempt/3; retrying." >&2
  done
  if [[ "$typed" != true ]]; then
    echo "Could not enter the exact fixture URL after three attempts." >&2
    exit 23
  fi
  # A URL can be present in the address editor while the keyboard's action key
  # has not yet dispatched IME_ACTION_GO. Confirm page navigation, not just text
  # entry. If the editor remains focused, tap Gboard's bottom-right Go key once.
  local expected_marker
  case "$target" in
    */storage-check*) expected_marker="PROFILE_STORAGE_CHECK" ;;
    */second) expected_marker="HTTP_SECOND_PAGE_OK" ;;
    *) expected_marker="HTTP_BROWSER_FIXTURE_OK" ;;
  esac
  adb shell input keyevent 66
  for attempt in $(seq 1 8); do
    sleep 1
    dump_accessibility_tree
    if grep -q "$expected_marker" "$ARTIFACT_DIR/current-window.xml"; then
      echo "Navigation committed: $target"
      return 0
    fi
  done

  # The CI AVDs use a 1080x2340 Gboard layout. Derive the screen dimensions so
  # this fallback remains valid if runner density/resolution changes.
  local screen_width screen_height
  read -r screen_width screen_height < <(adb shell wm size | python3 -c 'import re,sys; m=re.findall(r"(\d+)x(\d+)",sys.stdin.read()); print(*m[-1]) if m else print("1080 2340")')
  adb shell input tap "$((screen_width - 58))" "$((screen_height - 205))"
  for attempt in $(seq 1 8); do
    sleep 1
    dump_accessibility_tree
    if grep -q "$expected_marker" "$ARTIFACT_DIR/current-window.xml"; then
      echo "Navigation committed after IME action tap: $target"
      return 0
    fi
  done
  echo "Browser address text was entered but the requested page did not load: $target" >&2
  echo "Address field and IME diagnostics:" >&2
  grep -E 'browser_address|Search or enter URL|focused=|HTTP_BROWSER_FIXTURE_OK|PROFILE_STORAGE_CHECK' "$ARTIFACT_DIR/current-window.xml" | head -80 >&2 || true
  adb logcat -d -v threadtime -s MilaAddress:D MilaAddress:W MilaAddress:E MilaProfileRoute:I MilaProfileRoute:W MilaProfileRoute:E | tail -160 >&2 || true
  adb shell dumpsys activity activities | tail -100 >&2 || true
  adb shell dumpsys window windows | grep -E 'mCurrentFocus|mFocusedApp|InputMethod|isOnScreen=true' | tail -40 >&2 || true
  exit 27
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
            if "mila_profile_marker=profile1" in request_cookie or \
                    "mila_profile_marker=profile2" in request_cookie or \
                    "mila_profile_js=profile1" in request_cookie or \
                    "mila_profile_js=profile2" in request_cookie:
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
  local expected_identity="" expected_title=""
  case "$selector" in
    # The dashboard tile label contains "website icon", but the browser toolbar
    # intentionally exposes the profile's actual icon title/name. Assert the
    # browser identity, not the dashboard accessibility label, after navigation.
    starter-chatgpt) expected_identity="ChatGPT"; expected_title="ChatGPT" ;;
    profile-one) expected_identity="MilaCITest"; expected_title="MilaCITest" ;;
    profile-two) expected_identity="MilaCITestTwo"; expected_title="MilaCITestTwo" ;;
  esac
  local before_clicks=0 after_clicks=0
  if [[ -n "$expected_title" ]]; then
    before_clicks="$(adb logcat -d -v brief | grep -F "GridView item callback received for $expected_title at" | wc -l || true)"
  fi
  dump_accessibility_tree
  read -r PROFILE_X PROFILE_Y < <(find_node_center "$selector")
  adb shell input tap "$PROFILE_X" "$PROFILE_Y"
  wait_for_resumed_activity "$PACKAGE_NAME/.*(BrowserActivity|ProfileBrowserSlot[0-9][0-9]Activity)" 60 >/dev/null || {
    echo "Could not foreground the requested profile browser." >&2
    echo "Recent Mila profile-routing events:" >&2
    adb logcat -d -v threadtime -s MilaProfileRoute:I MilaProfileRoute:W MilaProfileRoute:E ActivityTaskManager:I AndroidRuntime:E | tail -180 >&2 || true
    echo "Current ActivityTaskManager state:" >&2
    adb shell dumpsys activity activities | tail -180 >&2 || true
    echo "Current window focus:" >&2
    adb shell dumpsys window windows | grep -E 'mCurrentFocus|mFocusedApp|mTopFullscreenOpaqueWindowState' | tail -20 >&2 || true
    exit 17
  }
  sleep 1
  if [[ -n "$expected_identity" ]]; then
    # Validate the single physical tap independently of the destination marker so
    # an accessibility-label mismatch cannot hide duplicate or missing dispatch.
    if [[ "${MILA_EXPECT_PROFILE_CALLBACK_LOG:-1}" != "0" ]]; then
      after_clicks="$(adb logcat -d -v brief | grep -F "GridView item callback received for $expected_title at" | wc -l || true)"
      if (( after_clicks - before_clicks != 1 )); then
        echo "Profile tile tap was dispatched $((after_clicks - before_clicks)) times for $expected_title; expected exactly once." >&2
        adb logcat -d -v threadtime -s MilaProfileRoute:I MilaProfileRoute:W MilaProfileRoute:E | tail -120 >&2 || true
        exit 19
      fi
    else
      echo "Release build disables debug-only profile callback logs; validating the destination activity and exact profile identity instead."
    fi
    dump_accessibility_tree
    if python3 - "$ARTIFACT_DIR/current-window.xml" "$expected_identity" <<'PYPROFILE'
import sys
import xml.etree.ElementTree as ET
path, expected = sys.argv[1:]
root = ET.parse(path).getroot()
valid = {expected, expected + " website icon"}
found = any(n.attrib.get("content-desc", "") in valid for n in root.iter("node"))
if not found:
    print(f"No exact profile identity node found for {expected!r}", file=sys.stderr)
    for n in root.iter("node"):
        desc = n.attrib.get("content-desc", "")
        if desc: print(desc, file=sys.stderr)
    raise SystemExit(1)
PYPROFILE
    then
      :
    else
      echo "Wrong profile task was foregrounded: expected profile identity $expected_identity (with optional website icon suffix)" >&2
      echo "Current toolbar identity candidates:" >&2
      grep -oE 'content-desc=\"[^\"]+\"' "$ARTIFACT_DIR/current-window.xml" | tail -30 >&2 || true
      exit 18
    fi
  fi
}

sleep 2
dump_accessibility_tree
if ! grep -q 'Open ChatGPT profile' "$ARTIFACT_DIR/current-window.xml"; then
  echo "The first-run ChatGPT profile was not present on the profile dashboard." >&2
  exit 19
fi
open_profile_tile starter-chatgpt
sleep 2
dump_accessibility_tree
if ! grep -q 'ChatGPT' "$ARTIFACT_DIR/current-window.xml"; then
  echo "The built-in ChatGPT profile did not expose its browser identity." >&2
  exit 20
fi
echo "CHATGPT_STARTER_PROFILE_OPEN_OK api=$SDK_LEVEL"
bring_dashboard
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

# Exercise a real DOM input, not only the native address field. The WebView and
# Activity stay alive while the IME appears; the fixture confirms received input.
dump_accessibility_tree
read -r WEB_INPUT_X WEB_INPUT_Y < <(find_node_center web-input)
adb shell input tap "$WEB_INPUT_X" "$WEB_INPUT_Y"
sleep 1
adb shell input text 'MilaWebInput'
WEB_INPUT_REPORTED=false
for attempt in $(seq 1 12); do
  if python3 - "$HTTP_REQUEST_LOG" <<'PYINPUT'
import json
import sys
from pathlib import Path

path = Path(sys.argv[1])
if not path.exists():
    raise SystemExit(1)
for line in path.read_text(encoding="utf-8").splitlines():
    try:
        record = json.loads(line)
    except json.JSONDecodeError:
        continue
    if record.get("path") == "/input-report" and record.get("value") == "MilaWebInput":
        print("WebView DOM input event confirmed by host fixture")
        raise SystemExit(0)
raise SystemExit(1)
PYINPUT
  then
    WEB_INPUT_REPORTED=true
    break
  fi
  sleep 1
done
if [[ "$WEB_INPUT_REPORTED" != true ]]; then
  echo "The webpage DOM input event did not report the exact typed value." >&2
  cat "$HTTP_REQUEST_LOG" >&2 || true
  exit 24
fi

# Verify the actual IME window is on-screen. This is more stable across Android
# versions than relying on version-specific InputMethodManager dump property names.
IME_WINDOW_DUMP="$(adb shell dumpsys window windows 2>/dev/null || true)"
if ! python3 - "$IME_WINDOW_DUMP" <<'PYIME'
import re
import sys

dump = sys.argv[1]
match = re.search(
    r"^\s*Window #\d+ Window\{[^\n]*InputMethod[^\n]*\}:(.*?)(?=^\s*Window #\d+ |\Z)",
    dump,
    flags=re.MULTILINE | re.DOTALL,
)
if match is None or re.search(r"\bisOnScreen=true\b", match.group(1)) is None:
    print("No on-screen InputMethod window was found", file=sys.stderr)
    print(dump[-12000:], file=sys.stderr)
    raise SystemExit(1)
print("System InputMethod window is on-screen")
PYIME
then
  echo "The webpage input event fired, but the system keyboard window was not visible." >&2
  exit 25
fi
echo "WEBPAGE_KEYBOARD_SMOKE_OK api=$SDK_LEVEL"
adb shell input keyevent 4
sleep 1

# Test WebView history and the title/label path using the same tab instance.
dump_accessibility_tree
read -r SECOND_LINK_X SECOND_LINK_Y < <(find_node_center second-page)
adb shell input tap "$SECOND_LINK_X" "$SECOND_LINK_Y"
for attempt in $(seq 1 20); do
  dump_accessibility_tree
  if grep -q 'HTTP_SECOND_PAGE_OK' "$ARTIFACT_DIR/current-window.xml"; then break; fi
  sleep 1
done
if ! grep -q 'HTTP_SECOND_PAGE_OK' "$ARTIFACT_DIR/current-window.xml"; then
  echo "The webpage link did not navigate to the second history page." >&2
  exit 26
fi
read -r BACK_X BACK_Y < <(find_node_center back)
adb shell input tap "$BACK_X" "$BACK_Y"
for attempt in $(seq 1 20); do
  dump_accessibility_tree
  if grep -q 'HTTP_BROWSER_FIXTURE_OK' "$ARTIFACT_DIR/current-window.xml"; then break; fi
  sleep 1
done
if ! grep -q 'HTTP_BROWSER_FIXTURE_OK' "$ARTIFACT_DIR/current-window.xml"; then
  echo "Browser Back did not restore the prior page." >&2
  exit 27
fi
read -r FORWARD_X FORWARD_Y < <(find_node_center forward)
adb shell input tap "$FORWARD_X" "$FORWARD_Y"
for attempt in $(seq 1 20); do
  dump_accessibility_tree
  if grep -q 'HTTP_SECOND_PAGE_OK' "$ARTIFACT_DIR/current-window.xml"; then break; fi
  sleep 1
done
if ! grep -q 'HTTP_SECOND_PAGE_OK' "$ARTIFACT_DIR/current-window.xml"; then
  echo "Browser Forward did not restore the next history page." >&2
  exit 28
fi
echo "BROWSER_HISTORY_SMOKE_OK api=$SDK_LEVEL"
# The native tab switcher must show the committed webpage title, not its URL or host.
dump_accessibility_tree
read -r TABS_X TABS_Y < <(find_node_center tabs)
adb shell input tap "$TABS_X" "$TABS_Y"
sleep 1
dump_accessibility_tree
if ! grep -q 'Mila second history page' "$ARTIFACT_DIR/current-window.xml"; then
  echo "The tab switcher did not show the current webpage title." >&2
  exit 31
fi
read -r DONE_X DONE_Y < <(find_node_center done)
adb shell input tap "$DONE_X" "$DONE_Y"
echo "TAB_TITLE_PREVIEW_SMOKE_OK api=$SDK_LEVEL"

# The starter profile home page must render its ChatGPT Quick Access card;
# the generic new-tab check below verifies the Quick Access section for any profile.
dump_accessibility_tree
read -r HOME_X HOME_Y < <(find_node_center home)
adb shell input tap "$HOME_X" "$HOME_Y"
HOME_QUICK_ACCESS=false
for attempt in $(seq 1 30); do
  dump_accessibility_tree
  if grep -qi 'Open ChatGPT' "$ARTIFACT_DIR/current-window.xml"; then
    HOME_QUICK_ACCESS=true
    break
  fi
  sleep 1
done
if [[ "$HOME_QUICK_ACCESS" != true ]]; then
  echo "The profile home page did not expose its ChatGPT Quick Access card." >&2
  exit 21
fi
adb logcat -d -v threadtime > "$ARTIFACT_DIR/home-logcat.txt"
if grep -q 'root.replaceChildren is not a function' "$ARTIFACT_DIR/home-logcat.txt"; then
  echo "The profile home page hit an unsupported DOM method." >&2
  exit 22
fi
echo "HOME_QUICK_ACCESS_SMOKE_OK api=$SDK_LEVEL"

open_new_tab
dump_accessibility_tree
if ! grep -q '2 open tabs' "$ARTIFACT_DIR/current-window.xml"; then
  echo "One New tab action did not produce exactly two tabs." >&2
  exit 29
fi
if ! grep -q 'text="Mila Browse"' "$ARTIFACT_DIR/current-window.xml"; then
  echo "A newly opened tab did not expose the Mila Browse home document title." >&2
  exit 30
fi
echo "NEW_TAB_PREVIEW_SMOKE_OK api=$SDK_LEVEL"

# Verify two user profiles do not share WebView cookies or localStorage and
# both retain their own values after switching browser tasks.
open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check/profile1"
wait_for_storage_report profile1 profile1 profile1 profile1 "$REPORT_OFFSET"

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
dump_accessibility_tree
if ! python3 - "$ARTIFACT_DIR/current-window.xml" "MilaCITestTwo" <<'PYPROFILE'
import sys
import xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
expected = sys.argv[2]
valid = {expected, expected + " website icon"}
if not any(n.attrib.get("content-desc", "") in valid for n in root.iter("node")):
    print(f"New browser task does not belong to {expected}", file=sys.stderr)
    for n in root.iter("node"):
        value = n.attrib.get("content-desc", "")
        if value: print(value, file=sys.stderr)
    raise SystemExit(1)
print("Second profile task identity verified")
PYPROFILE
then
  echo "The second browser activity opened, but its active profile identity is wrong." >&2
  exit 18
fi

open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check"
wait_for_storage_report EMPTY EMPTY EMPTY EMPTY "$REPORT_OFFSET"

open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check/profile2"
wait_for_storage_report profile2 profile2 profile2 profile2 "$REPORT_OFFSET"

# Reopen profile one and confirm its values survived switching to profile two.
bring_dashboard
open_profile_tile profile-one
open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check"
wait_for_storage_report profile1 profile1 profile1 profile1 "$REPORT_OFFSET"

# Reopen profile two and confirm its values also survived the reverse switch.
bring_dashboard
open_profile_tile profile-two
open_new_tab
REPORT_OFFSET="$(report_offset)"
navigate_to_fixture "$HTTP_BASE_URL/storage-check"
wait_for_storage_report profile2 profile2 profile2 profile2 "$REPORT_OFFSET"

echo "PROFILE_ISOLATION_SMOKE_OK api=$SDK_LEVEL"

# Profile one chooses a bottom button bar; profile two must keep inheriting the
# app-wide top toolbar. Reopening profile one must restore its own saved layout.
bring_dashboard
open_profile_tile profile-one
configure_profile_one_bottom_toolbar
bring_dashboard
open_profile_tile profile-two
assert_toolbar_home_position top
assert_toolbar_more_position top
bring_dashboard
open_profile_tile profile-one
assert_toolbar_home_position bottom
assert_toolbar_more_position bottom
echo "PROFILE_TOOLBAR_CUSTOMIZATION_SMOKE_OK api=$SDK_LEVEL"

# Profile interface overrides are durable app data, not only activity state.
adb shell am force-stop "$PACKAGE_NAME"
sleep 1
adb shell am start -n "$PACKAGE_NAME/.MainActivity" -f 0x10008000 >/dev/null
wait_for_resumed_activity "$PACKAGE_NAME/.*MainActivity" 45 >/dev/null || {
  echo "Mila Browse dashboard did not return after the process restart." >&2
  exit 32
}
open_profile_tile profile-one
assert_toolbar_home_position bottom
assert_toolbar_more_position bottom
echo "PROFILE_TOOLBAR_RESTORE_AFTER_RESTART_OK api=$SDK_LEVEL"

adb logcat -d -v threadtime > "$ARTIFACT_DIR/live-logcat.txt"
if ! grep -E 'Browser storage ready: profile=.*backend=(named|process-slot)' "$ARTIFACT_DIR/live-logcat.txt" >/dev/null; then
  echo "No profile WebView storage backend reached its ready state during browser entry." >&2
  exit 12
fi

if adb logcat -d -v brief | awk '
  /ANR in com\.milagrobrowser\.app/ { app_failure = 1 }
  # UIAutomator has its own process; an accessibility Binder failure there is
  # not evidence that the Mila Browse application process crashed.
  /FATAL EXCEPTION: UiAutomation/ { in_fatal = 0; next }
  /FATAL EXCEPTION/ { in_fatal = 1; next }
  in_fatal && /Process: / {
    if ($0 ~ /Process: com\.milagrobrowser\.app/) app_failure = 1
    in_fatal = 0
  }
  /Process: com\.milagrobrowser\.app.*has died/ { app_failure = 1 }
  /Fatal signal/ && /com\.milagrobrowser\.app/ { app_failure = 1 }
  END { exit app_failure ? 0 : 1 }
' >/dev/null; then
  echo "Android reported a Mila Browse process crash or ANR during the profile launch smoke test." >&2
  adb logcat -d -v brief | grep -A12 -E 'FATAL EXCEPTION|ANR in com\.milagrobrowser\.app|Process: com\.milagrobrowser\.app|Fatal signal' | tail -100 >&2 || true
  exit 13
fi

printf 'EMULATOR_SMOKE_OK api=%s package=%s\n' "$SDK_LEVEL" "$PACKAGE_NAME"
echo "Profile creation and isolated browser launch passed."
