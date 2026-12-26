#!/usr/bin/env bash
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && -n "${RUNNER_TEMP:-}" ]] || { echo 'Disposable hosted Linux runner required'; exit 1; }
out="$PWD/qa-evidence"
mkdir -p "$out"
root="$RUNNER_TEMP/xege-clion-linux"
mkdir -p "$root/install" "$root/profile/plugins"
archive="$root/CLion-2026.3.2.1.tar.gz"
echo 'Official CLion 2026.3.2.1 Linux x86_64' > "$out/first-run.txt"
# The public candidate plugin comes from an exact successful candidate build run.
plugin="$(find "$PWD/qa-plugin" -maxdepth 2 -type f -name '*.zip' -print -quit)"
[[ -n "$plugin" ]] || { echo 'Missing formal plugin archive'; exit 1; }
echo "${EXPECTED_PLUGIN_SHA:?expected SHA required}  $plugin" | sha256sum -c -
echo "Plugin SHA256=$EXPECTED_PLUGIN_SHA" >> "$out/first-run.txt"
python3 scripts/check_plugin_zip.py "$plugin" --report "$out/plugin-validation.json"
unzip -q "$plugin" -d "$root/profile/plugins"
curl --fail --location --silent --show-error --max-time 420 \
    'https://download.jetbrains.com/cpp/CLion-2026.3.2.1.tar.gz' -o "$archive"
echo "5d49fcf318a7fe14c07bb823453baa72c9fc462aa480a10580522957de171650  $archive" | sha256sum -c -
tar -xzf "$archive" -C "$root/install"
rm "$archive"
ide="$(find "$root/install" -type f -name clion.sh -print -quit)"
[[ -n "$ide" ]]
home="$(dirname "$(dirname "$ide")")"
python3 - "$home/product-info.json" >> "$out/first-run.txt" <<'PY'
import json, sys
d=json.load(open(sys.argv[1]))
assert d["buildNumber"] == "263.9005.122", d["buildNumber"]
print("IDE", d["version"], d["buildNumber"])
PY
# Isolated config and logs, no account sync, license import or changes to license/consent/telemetry.
printf 'idea.config.path=%s\nidea.system.path=%s\nidea.plugins.path=%s\nidea.log.path=%s\n' \
    "$root/profile/config" "$root/profile/system" "$root/profile/plugins" "$root/profile/logs" > "$root/profile/idea.properties"
export CLION_PROPERTIES="$root/profile/idea.properties"
export DISPLAY=:89
Xvfb "$DISPLAY" -screen 0 1600x1000x24 -nolisten tcp > "$out/xvfb.log" 2>&1 &
xvfb=$!
wm= ide_pid=
cleanup() {
    if [[ -n "$ide_pid" ]]; then kill "$ide_pid" 2>/dev/null || true; fi
    if [[ -n "$wm" ]]; then kill "$wm" 2>/dev/null || true; fi
    kill "$xvfb" 2>/dev/null || true
    if [[ -f "$root/profile/logs/idea.log" ]]; then
        grep -Ei 'IDE STARTED|Welcome Frame|PluginManager.*Xege Creator|EgeProjectGenerator|CMakeProjectLinker|CMake.*(load|link)|Exception' "$root/profile/logs/idea.log" |
            grep -Eiv 'token|password|license|activation|account|secret' | tail -80 > "$out/startup-markers.txt" || true
    fi
}
trap cleanup EXIT
for i in {1..10}; do if xdpyinfo >/dev/null 2>&1; then break; fi; sleep 1; done
xdpyinfo >/dev/null
openbox > "$out/openbox.log" 2>&1 & wm=$!
# WM startup is asynchronous. Do not launch until its EWMH properties exist.
for i in {1..30}; do
    if wmctrl -m >/dev/null 2>&1 && wmctrl -l >/dev/null 2>&1; then break; fi
    kill -0 "$wm"
    sleep 1
done
wmctrl -m >> "$out/first-run.txt"
wmctrl -l >/dev/null
"$ide" > "$root/clion-launch.log" 2>&1 & ide_pid=$!
# OCR is scoped only to disposable desktop screenshots. Unknown/consent/license UI
# is a hard stop; never click it. Only explicit product actions are targeted later.
python3 qa/clion-linux-gui.py "$out" "$root" "$ide_pid"
