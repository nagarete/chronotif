#!/usr/bin/env bash
# Verification helper for Chronotif on the chronotif36 emulator.
# Every adb call goes through `adb -s $SERIAL`: the user's own phone may be on adb over Wi-Fi.
# UI actions (taps, text, screenshots) are NOT done here; they go through the agent-device
# command that T3's device_open returns. This script covers what agent-device can't:
# boot, unlock, install, permissions, posting notifications, logs, teardown.
set -euo pipefail

AVD=${AVD:-chronotif36}
PIN=${PIN:-1234}
PKG=app.chronotif.debug
LISTENER=$PKG/app.chronotif.ListenerService
# Other notification panels that may be installed on the AVD. Their edge handles and lock views
# would sit over ours, so `prepare` pauses them and `cleanup` gives them back.
OTHERS=(app.chronotif/app.chronotif.ListenerService dev.chrono.shade/dev.chrono.shade.service.NotificationListener)
SDK=${ANDROID_HOME:-$HOME/.local/opt/android-sdk}
STATE=${XDG_STATE_HOME:-$HOME/.local/state}/chronotif-verify
EVIDENCE_ROOT=${EVIDENCE_ROOT:-$HOME/.local/share/chronotif-verify}
REPO=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
mkdir -p "$STATE"

die() { echo "emu.sh: $*" >&2; exit 1; }

# The serial of the running chronotif36 emulator, found by asking each emulator its AVD name.
# Never falls back to a physical device.
serial() {
  local s name
  for s in $(adb devices | awk '/^emulator-[0-9]+\tdevice$/{print $1}'); do
    name=$(adb -s "$s" emu avd name 2>/dev/null </dev/null || true)
    if [[ $(head -1 <<<"$name" | tr -d '\r') == "$AVD" ]]; then
      echo "$s"; return 0
    fi
  done
  return 1
}
need_serial() { SERIAL=$(serial) || die "no running $AVD emulator; run: emu.sh boot"; }
# -n: adb shell must not read this script's stdin (it would eat a `while read` loop's input).
sh_() { adb -s "$SERIAL" shell -n "$@"; }
# Quote one argument for the device's shell, apostrophes included.
q() { printf "'%s'" "${1//\'/\'\\\'\'}"; }

# The pid emu.sh boot recorded, if that process is still this AVD's emulator.
our_pid() {
  local pid
  [[ -f $STATE/emulator.pid ]] || return 1
  pid=$(cat "$STATE/emulator.pid")
  [[ -r /proc/$pid/cmdline ]] && tr '\0' ' ' <"/proc/$pid/cmdline" | grep -q -- "-avd $AVD " && echo "$pid"
}

cmd_boot() {
  if SERIAL=$(serial); then echo "already running: $SERIAL (not started by this boot; cleanup leaves it running)"; return; fi
  if pgrep -f -- "-avd $AVD( |\$)" >/dev/null; then
    die "an $AVD emulator process exists but isn't online in adb yet; wait and run boot again"
  fi
  [[ -x $SDK/emulator/emulator ]] || die "no emulator binary at $SDK/emulator/emulator; set ANDROID_HOME"
  local gpu=()
  # A running llama-server holds the GPU; never stop it, render in software instead.
  if pgrep -x llama-server >/dev/null; then gpu=(-gpu swiftshader_indirect); fi
  # -no-snapshot-save: whatever a run changes on the AVD is gone after shutdown.
  setsid nohup "$SDK/emulator/emulator" -avd "$AVD" -no-snapshot-save -no-boot-anim "${gpu[@]}" \
    </dev/null >"$STATE/emulator.log" 2>&1 &
  echo $! >"$STATE/emulator.pid"
  for _ in $(seq 1 90); do
    if SERIAL=$(serial) && [[ $(sh_ getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then
      echo "booted: $SERIAL (pid $(cat "$STATE/emulator.pid"))"; return
    fi
    sleep 2
  done
  die "emulator did not finish booting in 180 s; see $STATE/emulator.log, then run: emu.sh cleanup"
}

keyguard_showing() { [[ $(sh_ dumpsys window) == *isKeyguardShowing=true* ]]; }

cmd_unlock() {
  need_serial
  # Keep the screen on for the whole run; cleanup turns this off again.
  sh_ svc power stayon true
  sh_ input keyevent KEYCODE_WAKEUP
  sleep 1
  local try i
  for try in 1 2 3; do
    keyguard_showing || break
    # The AVD has PIN $PIN. MENU raises the PIN bouncer; a swipe races the screen-off animation.
    sh_ input keyevent KEYCODE_MENU
    sleep 1
    sh_ input text "$PIN"
    sh_ input keyevent KEYCODE_ENTER
    # Right after boot the keyguard takes several seconds to go away after a correct PIN.
    for i in $(seq 1 10); do keyguard_showing || break; sleep 1; done
  done
  if keyguard_showing; then die "still locked; take a device_screenshot to see what is on screen"; fi
  echo "unlocked: $SERIAL"
}

cmd_install() {
  need_serial
  if [[ ${1:-} != --no-build ]]; then
    [[ -n ${JAVA_HOME:-} && -x $JAVA_HOME/bin/java ]] \
      || die "set JAVA_HOME to a JDK (earlier runs used /tmp/chronotif-jdk), or pass --no-build"
    (cd "$REPO" && ANDROID_HOME=$SDK ./gradlew -q assembleDebug)
  fi
  adb -s "$SERIAL" install -r "$REPO/app/build/outputs/apk/debug/app-debug.apk"
  cmd_prepare
}

cmd_prepare() {
  need_serial
  # Display over other apps: needed for the edge handle and the overlay Panel. Granted before the
  # listener connects, because the listener only places the edge handle when it connects.
  sh_ appops set "$PKG" SYSTEM_ALERT_WINDOW allow
  # Reconnect the listener after every install; a reinstall can leave it bound but silent.
  sh_ cmd notification disallow_listener "$LISTENER" || true
  sh_ cmd notification allow_listener "$LISTENER"
  local c p paused=()
  for c in "${OTHERS[@]}"; do
    p=${c%%/*}
    sh_ pm path "$p" >/dev/null 2>&1 || continue
    sh_ cmd notification disallow_listener "$c" || true
    sh_ appops set "$p" SYSTEM_ALERT_WINDOW ignore
    sh_ am force-stop "$p"
    paused+=("$c")
  done
  : >"$STATE/paused"
  if [[ ${#paused[@]} -gt 0 ]]; then printf '%s\n' "${paused[@]}" >"$STATE/paused"; fi
  echo "prepared $PKG on $SERIAL; paused: ${paused[*]:-none}"
}

cmd_doctor() {
  local ok=1 s pkg
  if ! SERIAL=$(serial); then echo "FAIL no running $AVD emulator"; exit 1; fi
  echo "ok   emulator $SERIAL ($AVD)"
  [[ $(sh_ getprop sys.boot_completed | tr -d '\r') == 1 ]] && echo "ok   boot completed" || { echo "FAIL not booted"; ok=0; }
  pkg=$(sh_ dumpsys package "$PKG" || true)
  s=$(grep -m1 versionName <<<"$pkg" | tr -d ' \r' || true)
  [[ -n $s ]] && echo "ok   $PKG installed ($s)" || { echo "FAIL $PKG not installed; run: emu.sh install"; ok=0; }
  local apk="$REPO/app/build/outputs/apk/debug/app-debug.apk"
  if [[ -n $s && -f $apk ]]; then
    local dev; dev=$(grep -m1 lastUpdateTime <<<"$pkg" | sed 's/.*=//' | tr -d '\r' || true)
    echo "info installed $dev; local apk built $(date -r "$apk" '+%F %T')"
  fi
  local live; live=$(sh_ dumpsys notification | sed -n '/Live notification listeners/,/^ *$/p' || true)
  [[ $live == *"$LISTENER"* ]] \
    && echo "ok   listener connected" || { echo "FAIL listener not connected; run: emu.sh prepare"; ok=0; }
  [[ $(sh_ appops get "$PKG" SYSTEM_ALERT_WINDOW) == *allow* ]] \
    && echo "ok   display over other apps" || { echo "FAIL overlay not allowed; run: emu.sh prepare"; ok=0; }
  [[ $(sh_ dumpsys power) == *mWakefulness=Awake* ]] \
    && echo "ok   screen awake" || { echo "FAIL screen asleep; run: emu.sh unlock"; ok=0; }
  if keyguard_showing; then echo "FAIL keyguard showing; run: emu.sh unlock"; ok=0; else echo "ok   unlocked"; fi
  local focus; focus=$(sh_ dumpsys window | grep -m1 mCurrentFocus || true)
  echo "info focus: $(sed 's/.*{[^ ]* [^ ]* //; s/}.*//' <<<"$focus")"
  [[ $ok == 1 ]] || exit 1
}

# post TAG TEXT [TITLE]: a plain card from the "Shell" app. Reposting a TAG replaces that card.
cmd_post() {
  need_serial
  [[ $# -ge 2 ]] || die "usage: emu.sh post TAG TEXT [TITLE]"
  local args=(cmd notification post)
  [[ -n ${3:-} ]] && args+=(-t "$(q "$3")")
  sh_ "${args[@]}" "$(q "$1")" "$(q "$2")" >/dev/null
  echo "posted $1"
}

# chat TAG CONVERSATION WHO:TEXT [WHO:TEXT...]: a MessagingStyle card, so it forms a Conversation stack.
cmd_chat() {
  need_serial
  [[ $# -ge 3 ]] || die "usage: emu.sh chat TAG CONVERSATION WHO:TEXT..."
  local tag=$1 conv=$2; shift 2
  local args=(cmd notification post -S messaging --conversation "$(q "$conv")")
  local m; for m in "$@"; do args+=(--message "$(q "$m")"); done
  sh_ "${args[@]}" "$(q "$tag")" "$(q "${@: -1}")" >/dev/null
  echo "posted chat $tag"
}

cmd_logs() { need_serial; adb -s "$SERIAL" logcat -d -s Chronotif:V AndroidRuntime:E | tail -n "${1:-80}"; }

# evidence NAME: create and print a fresh evidence directory for this run.
cmd_evidence() {
  local dir="$EVIDENCE_ROOT/$(date +%Y%m%d-%H%M%S)-${1:-run}"
  mkdir -p "$dir"; echo "$dir"
}

cmd_cleanup() {
  local pid=""
  pid=$(our_pid) || pid=""
  if SERIAL=$(serial); then
    if [[ -s $STATE/paused ]]; then
      local c
      while read -r c; do
        [[ -n $c ]] || continue
        sh_ cmd notification allow_listener "$c" || true
        sh_ appops set "${c%%/*}" SYSTEM_ALERT_WINDOW allow || true
      done <"$STATE/paused"
    fi
    sh_ svc power stayon false || true
    if [[ -n $pid ]]; then adb -s "$SERIAL" emu kill >/dev/null </dev/null || true; fi
  fi
  rm -f "$STATE/paused"
  # Only shut down an emulator this script booted: the recorded pid, still running this AVD.
  if [[ -n $pid ]]; then
    for _ in $(seq 1 30); do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
    if kill -0 "$pid" 2>/dev/null; then kill "$pid"; fi
    echo "emulator (pid $pid) shut down"
  else
    echo "no emulator started by emu.sh boot is running; nothing shut down"
  fi
  rm -f "$STATE/emulator.pid"
  echo "evidence kept in $EVIDENCE_ROOT"
}

case ${1:-} in
  boot|unlock|install|prepare|doctor|post|chat|logs|evidence|cleanup) c=$1; shift; "cmd_$c" "$@" ;;
  serial) serial ;;
  *) sed -n '2,6p' "$0"; echo "usage: emu.sh boot|unlock|install [--no-build]|prepare|doctor|post|chat|logs [N]|evidence NAME|serial|cleanup"; exit 2 ;;
esac
