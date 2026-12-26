#!/usr/bin/env bash
# Verification helper for Chronotif on the chronotif36 emulator, one instance per worktree.
# With EMU_SERIAL=emulator-NNNN it drives instead a shared instance an orchestrator booted.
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
# would sit over ours, so `prepare` pauses them; shutting down the read-only instance undoes it.
OTHERS=(app.chronotif/app.chronotif.ListenerService dev.chrono.shade/dev.chrono.shade.service.NotificationListener)
SDK=${ANDROID_HOME:-$HOME/.local/opt/android-sdk}
STATE_ROOT=${XDG_STATE_HOME:-$HOME/.local/state}/chronotif-verify
EVIDENCE_ROOT=${EVIDENCE_ROOT:-$HOME/.local/share/chronotif-verify}
REPO=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
# Each worktree owns one emulator instance. Its state (port, pid, log) lives in a directory named
# after the worktree, so parallel threads in different worktrees never drive each other's install.
STATE=$STATE_ROOT/$(basename "$REPO")-$(printf %s "$REPO" | sha1sum | cut -c1-8)
# Held while a boot picks its console port, so two boots at once can't pick the same one.
PORT_LOCK=$STATE_ROOT/ports.lock
# A booted instance holds about 4.5 GB of RAM once the app is installed and running (hw.ramSize 2G).
MIN_FREE_MB=${MIN_FREE_MB:-5000}
# A shared instance an orchestrator booted and handed out with `slot take`. Set, it is the target of
# every command; this worktree never boots or shuts it down.
EMU_SERIAL=${EMU_SERIAL:-}
# On the shared instance: which worktree last ran install or prepare there. It lives on the device,
# so every worktree reads the same answer and it goes with the instance at shutdown.
HOLDER=/data/local/tmp/chronotif-verify-holder
# Device settings recipes change, as `namespace key value`, with the values a fresh read-only boot
# of the AVD reads (`settings get`); its saved state is not stock, hence dark mode and the listed
# service. `reset` puts them back so the next thread on a shared instance starts from the same
# state. "null" deletes the key. Add a row when a recipe starts changing another setting.
DEFAULTS=(
  "secure lock_screen_allow_private_notifications 0"
  "secure lock_screen_show_notifications 1"
  "secure enabled_accessibility_services app.chronotif.debug/app.chronotif.StatusBarSwipe"
  "secure accessibility_enabled 0"
  "secure ui_night_mode 2"
  "system font_scale 1.0"
  "system accelerometer_rotation 1"
  "system user_rotation 0"
  "global window_animation_scale 1.0"
  "global transition_animation_scale 1.0"
  "global animator_duration_scale null"
  "global heads_up_notifications_enabled 1"
  "secure accessibility_interactive_ui_timeout_ms null"
)
mkdir -p "$STATE"
printf '%s\n' "$REPO" >"$STATE/worktree"

die() { echo "emu.sh: $*" >&2; exit 1; }

# The pid emu.sh boot recorded for this worktree, if that process is still this AVD's emulator on
# the recorded port. $1 is a state directory (default: this worktree's).
our_pid() {
  local dir=${1:-$STATE} pid port
  [[ -f $dir/emulator.pid && -f $dir/port ]] || return 1
  pid=$(cat "$dir/emulator.pid"); port=$(cat "$dir/port")
  [[ -r /proc/$pid/cmdline ]] || return 1
  tr '\0' ' ' <"/proc/$pid/cmdline" | grep -q -- "-avd $AVD .*-port $port " && echo "$pid"
}

# This worktree's instance: emulator-<its port>, once adb sees it online.
own_serial() {
  local s
  our_pid >/dev/null || return 1
  s=emulator-$(cat "$STATE/port")
  [[ $(adb -s "$s" get-state 2>/dev/null </dev/null) == device ]] && echo "$s"
}

# The instance every command targets: EMU_SERIAL when set, else this worktree's own. EMU_SERIAL
# must name an online emulator running $AVD; `emu avd name` answers only for an emulator's
# console, so a physical device or another AVD never passes.
serial() {
  [[ -n $EMU_SERIAL ]] || { own_serial; return; }
  [[ $EMU_SERIAL =~ ^emulator-[0-9]+$ ]] || { echo "emu.sh: EMU_SERIAL=$EMU_SERIAL is not an emulator serial" >&2; return 1; }
  [[ $(adb -s "$EMU_SERIAL" get-state 2>/dev/null </dev/null) == device ]] \
    || { echo "emu.sh: $EMU_SERIAL is not online; tell the orchestrator" >&2; return 1; }
  local avd; avd=$(adb -s "$EMU_SERIAL" emu avd name 2>/dev/null </dev/null | head -n1 | tr -d '\r')
  [[ $avd == "$AVD" ]] || { echo "emu.sh: $EMU_SERIAL runs AVD '${avd:-?}', not $AVD" >&2; return 1; }
  echo "$EMU_SERIAL"
}
need_serial() {
  if [[ -n $EMU_SERIAL ]]; then SERIAL=$(serial) || exit 1
  else SERIAL=$(serial) || die "this worktree has no running $AVD instance; run: emu.sh boot"; fi
}
# True when EMU_SERIAL names an instance some other worktree booted. Decided from this worktree's
# pid and port, not from adb, so a hung or still-booting instance of its own still counts as its own.
shared() {
  [[ -n $EMU_SERIAL ]] || return 1
  our_pid >/dev/null && [[ $EMU_SERIAL == "emulator-$(cat "$STATE/port")" ]] && return 1
  return 0
}
# -n: adb shell must not read this script's stdin (it would eat a `while read` loop's input).
sh_() { adb -s "$SERIAL" shell -n "$@"; }
# Quote one argument for the device's shell, apostrophes included.
q() { printf "'%s'" "${1//\'/\'\\\'\'}"; }

# A model server holds the GPU; never stop it, render in software instead. llama-server is matched
# by name; other servers (Strata's engine) by holding 2 GB or more of video memory.
gpu_busy() {
  pgrep -x llama-server >/dev/null && return 0
  command -v nvidia-smi >/dev/null || return 1
  nvidia-smi --query-compute-apps=used_memory --format=csv,noheader,nounits 2>/dev/null \
    | awk '$1 ~ /^[0-9]+$/ && $1 + 0 >= 2048 {found=1} END {exit !found}'
}

port_taken() {
  local p=$1 dir
  # A port another worktree's live instance holds, even before its console starts listening.
  for dir in "$STATE_ROOT"/*/; do
    [[ ${dir%/} != "$STATE" && -f $dir/port && $(cat "$dir/port") == "$p" ]] && our_pid "${dir%/}" >/dev/null && return 0
  done
  # Anything else listening on the console port or the adb port after it.
  [[ -n $(ss -Htln "( sport = :$p or sport = :$((p + 1)) )") ]]
}

cmd_boot() {
  local pid
  shared && die "EMU_SERIAL=$EMU_SERIAL is a shared instance the orchestrator booted; don't boot one, use it as it is"
  if pid=$(our_pid); then
    if SERIAL=$(own_serial) && [[ $(sh_ getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then
      echo "already running: $SERIAL (pid $pid, this worktree's instance)"; return
    fi
  else
    [[ -x $SDK/emulator/emulator ]] || die "no emulator binary at $SDK/emulator/emulator; set ANDROID_HOME"
    local free; free=$(awk '/^MemAvailable:/ {print int($2 / 1024)}' /proc/meminfo)
    if (( free < MIN_FREE_MB )); then
      cmd_instances >&2
      die "only $free MB of RAM available and an instance needs about 4500; finish or clean up another run first (MIN_FREE_MB=$MIN_FREE_MB)"
    fi
    # Without -gpu the emulator distrusts NVIDIA's Linux driver and draws on the CPU, which costs
    # over twice the CPU and more RAM. Name the GPU when there is a working one; anywhere else the
    # emulator still decides.
    local gpu=()
    if gpu_busy; then gpu=(-gpu swiftshader_indirect)
    elif command -v nvidia-smi >/dev/null && nvidia-smi >/dev/null 2>&1; then gpu=(-gpu host); fi
    exec 9>"$PORT_LOCK"; flock 9
    local p port=""
    # The emulator's console ports: even numbers 5554-5584, the adb port is the next odd one.
    for p in $(seq 5554 2 5584); do port_taken "$p" || { port=$p; break; }; done
    [[ -n $port ]] || die "no free emulator port in 5554-5584; see: emu.sh instances"
    # -read-only lets several instances run on one AVD at once. Writes go to a temporary overlay,
    # so whatever a run installs or changes is gone after shutdown. 9>&- keeps the lock out of it.
    setsid nohup "$SDK/emulator/emulator" -avd "$AVD" -read-only -port "$port" -no-boot-anim "${gpu[@]}" \
      </dev/null >"$STATE/emulator.log" 2>&1 9>&- &
    pid=$!
    echo "$port" >"$STATE/port"; echo "$pid" >"$STATE/emulator.pid"
    # Hold the lock until the console listens, so the next boot sees this port taken.
    for _ in $(seq 1 30); do
      [[ -n $(ss -Htln "( sport = :$port )") ]] && break
      kill -0 "$pid" 2>/dev/null || break
      sleep 1
    done
    flock -u 9; exec 9>&-
    kill -0 "$pid" 2>/dev/null || die "emulator exited at start; see $STATE/emulator.log"
  fi
  for _ in $(seq 1 90); do
    if SERIAL=$(own_serial) && [[ $(sh_ getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then
      echo "booted: $SERIAL (pid $pid, worktree $REPO)"; return
    fi
    our_pid >/dev/null || die "emulator exited while booting; see $STATE/emulator.log"
    sleep 2
  done
  die "emulator did not finish booting in 180 s; see $STATE/emulator.log, then run: emu.sh cleanup"
}

# Every instance emu.sh started, from any worktree, plus emulators it didn't start.
cmd_instances() {
  local dir pid wt mark seen=()
  for dir in "$STATE_ROOT"/*/; do
    dir=${dir%/}
    pid=$(our_pid "$dir") || continue
    wt=$(cat "$dir/worktree" 2>/dev/null || echo "?")
    seen+=("emulator-$(cat "$dir/port")")
    mark=""; [[ $dir == "$STATE" ]] && mark=" (this worktree)"; [[ -d $wt ]] || mark=" (worktree gone)"
    echo "emulator-$(cat "$dir/port")  pid $pid  $wt$mark"
  done
  local s
  for s in $(adb devices | awk '/^emulator-[0-9]+\tdevice$/{print $1}'); do
    [[ " ${seen[*]} " == *" $s "* ]] || echo "$s  not started by emu.sh"
  done
}

keyguard_showing() { [[ $(sh_ dumpsys window) == *isKeyguardShowing=true* ]]; }

cmd_unlock() {
  need_serial
  # Keep the screen on for the whole run; the setting goes with the read-only instance, and on a
  # shared instance stays on for the next thread, which wants it too.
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
      || die "set JAVA_HOME to a JDK 21, or pass --no-build"
    (cd "$REPO" && ANDROID_HOME=$SDK ./gradlew -q assembleDebug)
  fi
  # -d: a shared instance may hold the previous thread's newer build.
  adb -s "$SERIAL" install -r -d "$REPO/app/build/outputs/apk/debug/app-debug.apk"
  cmd_prepare
}

cmd_prepare() {
  need_serial
  # A shared instance keeps what the previous thread left: its app data, settings and posted
  # cards. Start this worktree from a known state once; later installs keep its own changes.
  if shared && [[ $(sh_ cat "$HOLDER" 2>/dev/null | tr -d '\r') != "$REPO" ]]; then
    reset_device
    sh_ "echo $(q "$REPO") > $HOLDER"
  fi
  # Display over other apps: needed for the edge handle and the overlay Panel. Granted before the
  # listener connects, because the listener only places the edge handle when it connects.
  sh_ appops set "$PKG" SYSTEM_ALERT_WINDOW allow
  # The one runtime permission the AVD's install holds. `reset` (pm clear) revokes it; the others
  # (contacts, calendar, media) start ungranted there too, until a recipe grants them in the app.
  sh_ pm grant "$PKG" android.permission.POST_NOTIFICATIONS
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
  echo "prepared $PKG on $SERIAL; paused: ${paused[*]:-none}"
}

cmd_doctor() {
  local ok=1 s pkg
  if [[ -n $EMU_SERIAL ]]; then
    SERIAL=$(serial) || { echo "FAIL EMU_SERIAL=$EMU_SERIAL is not a usable $AVD instance"; exit 1; }
    if shared; then
      echo "ok   emulator $SERIAL ($AVD, shared instance from EMU_SERIAL)"
      echo "info last prepared by $(sh_ cat "$HOLDER" 2>/dev/null | tr -d '\r' || echo nobody)"
    else
      echo "ok   emulator $SERIAL ($AVD, pid $(our_pid), this worktree's instance)"
    fi
  else
    if ! SERIAL=$(serial); then echo "FAIL this worktree has no running $AVD instance; run: emu.sh boot"; exit 1; fi
    echo "ok   emulator $SERIAL ($AVD, pid $(our_pid), this worktree's instance)"
  fi
  echo "info worktree $REPO"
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

cmd_logs() {
  need_serial
  # Many classes log under their own name, so the tags come from the source.
  local tags; mapfile -t tags < <(grep -rhoP '(\bTAG = |\bLog\.\w+\()"\K\w+' "$REPO/app/src/main/java" | sort -u)
  adb -s "$SERIAL" logcat -d -s "${tags[@]/%/:V}" AndroidRuntime:E | tail -n "${1:-80}"
}

# evidence NAME: create and print a fresh evidence directory for this run.
cmd_evidence() {
  local dir="$EVIDENCE_ROOT/$(date +%Y%m%d-%H%M%S)-${1:-run}"
  mkdir -p "$dir"; echo "$dir"
}

# Put the instance back in the state a thread starts from: the debug app's data cleared (its install
# stays; pm clear also revokes its runtime permissions and drops it from
# enabled_accessibility_services, which DEFAULTS then puts back), Shell's cards gone, Do Not Disturb off, the DEFAULTS settings back, the shade closed and
# the launcher in front. The stable app and other panels stay paused until `prepare` runs.
reset_device() {
  local row ns key val
  sh_ pm clear "$PKG" >/dev/null 2>&1 || true
  # Force-stopping Shell cancels every card `post` and `chat` made.
  sh_ am force-stop com.android.shell
  sh_ cmd notification set_dnd off
  for row in "${DEFAULTS[@]}"; do
    read -r ns key val <<<"$row"
    if [[ $val == null ]]; then sh_ settings delete "$ns" "$key" >/dev/null
    else sh_ settings put "$ns" "$key" "$(q "$val")"; fi
  done
  sh_ appops set "$PKG" MANAGE_EXTERNAL_STORAGE default
  sh_ appops set "$PKG" REQUEST_INSTALL_PACKAGES default
  sh_ cmd statusbar collapse
  sh_ input keyevent KEYCODE_HOME
}

# reset: undo what this thread did to a shared instance, before `slot give`. Run `prepare` (or
# `install`) after it to use the instance again.
cmd_reset() {
  need_serial
  reset_device
  sh_ rm -f "$HOLDER"
  echo "reset $SERIAL: $PKG data and runtime permissions cleared, Shell cards gone, settings back to the AVD's; run prepare to use it again"
}

# Shut down one instance emu.sh booted: adb's emu kill, then the pid if it hangs on.
shutdown_instance() {
  local dir=$1 pid s
  pid=$(our_pid "$dir") || return 1
  s=emulator-$(cat "$dir/port")
  adb -s "$s" emu kill >/dev/null </dev/null 2>&1 || true
  for _ in $(seq 1 30); do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
  if kill -0 "$pid" 2>/dev/null; then kill "$pid"; fi
  rm -f "$dir/emulator.pid" "$dir/port"
  echo "$s (pid $pid) shut down"
}

# cleanup: shut down this worktree's instance. Nothing else is touched: with -read-only the run's
# installs, permissions and paused panels vanish with the instance.
# cleanup --gone: shut down instead the instances whose worktree was deleted while they ran.
cmd_cleanup() {
  # The orchestrator owns shared instances and shuts them down itself.
  shared && die "EMU_SERIAL=$EMU_SERIAL is a shared instance this worktree didn't boot; give it back with: slot give $EMU_SERIAL"
  if [[ ${1:-} == --gone ]]; then
    local dir n=0
    # Instances an orchestrator handed out (orchestrate skill's `slot setup`) stay up even when
    # the worktree that booted them is gone: the orchestrator shuts them down.
    local envs=${ORCH_STATE:-${XDG_STATE_HOME:-$HOME/.local/state}/orchestrate}/envs
    for dir in "$STATE_ROOT"/*/; do
      dir=${dir%/}
      [[ -d $(cat "$dir/worktree" 2>/dev/null) ]] && continue
      if [[ -f $dir/port && -f $envs ]] && grep -qx "emulator-$(cat "$dir/port")" "$envs"; then
        echo "emulator-$(cat "$dir/port") is a shared instance in $envs; left running"; continue
      fi
      shutdown_instance "$dir" && n=$((n + 1))
      rm -rf "$dir"
    done
    echo "$n instance(s) of deleted worktrees shut down"
    return
  fi
  shutdown_instance "$STATE" || echo "this worktree has no running instance; nothing shut down"
  echo "evidence kept in $EVIDENCE_ROOT"
}

case ${1:-} in
  boot|unlock|install|prepare|reset|doctor|post|chat|logs|evidence|instances|cleanup) c=$1; shift; "cmd_$c" "$@" ;;
  serial) serial ;;
  *) sed -n '2,7p' "$0"; echo "usage: [EMU_SERIAL=emulator-NNNN] emu.sh boot|unlock|install [--no-build]|prepare|reset|doctor|post|chat|logs [N]|evidence NAME|serial|instances|cleanup [--gone]"; exit 2 ;;
esac
