#!/usr/bin/env bash
# Existing GitHub-hosted Ubuntu runner only. Never fall back to same-UID Gradle.
set -euo pipefail
umask 077
MODE="${1:-}"
OUT="${2:-}"
[[ "$MODE" == --qualify || "$MODE" == --build ]]
[[ "$GITHUB_SHA" =~ ^[0-9a-f]{40}$ && "$(git rev-parse HEAD)" == "$GITHUB_SHA" ]]
[[ "$(id -u)" != 0 && -f /sys/fs/cgroup/cgroup.controllers ]]
[[ -d "$RUNNER_TEMP" && "$(realpath "$OUT")" == "$(realpath "$RUNNER_TEMP")/"* && ! -e "$OUT" && ! -L "$OUT" ]]
for name in ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PATH ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD FACTORY_PRIVATE_DELIVERY_TOKEN TABLETOP_PLAY_KEYSTORE_BASE64 TABLETOP_PLAY_KEYSTORE_PASSWORD TABLETOP_PLAY_KEY_ALIAS TABLETOP_PLAY_KEY_PASSWORD; do
  [[ -z "${!name:-}" ]]
done
sudo -n true
command -v systemd-run >/dev/null
command -v systemctl >/dev/null
command -v pgrep >/dev/null
command -v findmnt >/dev/null
# Service must be on the existing disposable runner, with cgroup v2.
sudo -n systemctl show --property=Version --value | grep -Eq '^[0-9]+'
ROOT="$(sudo -n mktemp -d /opt/tabletop-internal-build-XXXXXXXX)"
[[ "$ROOT" =~ ^/opt/tabletop-internal-build-[A-Za-z0-9]+$ ]]
SUFFIX="$(basename "$ROOT" | sed 's/^tabletop-internal-build-//' | tr '[:upper:]' '[:lower:]')"
BUILD_USER="ttb${SUFFIX}"
UNIT="tabletop-isolated-${SUFFIX}.service"
CGROUP="/sys/fs/cgroup/system.slice/$UNIT"
RUNNER_UID="$(id -u)"
RUNNER_GID="$(id -g)"
RUNNER_PID="$$"
BUILD_UID=
BUILD_GID=
CREATED_USER=false
LOG="$(mktemp "$RUNNER_TEMP/tabletop-isolated-log-XXXXXX")"
DENIED="$(mktemp "$RUNNER_TEMP/tabletop-isolated-private-fixture-XXXXXX")"
printf 'synthetic runner-owned fixture\n' > "$DENIED"

fail() { echo "::error::Isolated INTERNAL build prerequisites not satisfied; no custody credential released."; exit 1; }
no_uid_processes() {
  local rc=0
  sudo -n pgrep -u "$BUILD_UID" >/dev/null 2>&1 || rc=$?
  [[ "$rc" == 1 ]]
}
stop_and_prove() {
  local load rc=0
  load="$(sudo -n systemctl show "$UNIT" --property=LoadState --value 2>/dev/null || true)"
  if [[ "$load" != not-found ]]; then
    sudo -n systemctl stop "$UNIT" >/dev/null 2>&1 || return 1
  fi
  sudo -n systemctl is-active --quiet "$UNIT" || rc=$?
  # inactive/not-found; any active or unknown query state fails.
  [[ "$rc" == 3 || "$rc" == 4 ]] || return 1
  if sudo -n test -e "$CGROUP"; then
    sudo -n grep -qx 'populated 0' "$CGROUP/cgroup.events" || return 1
  fi
  no_uid_processes
}
cleanup() {
  rc=$?
  trap - EXIT
  if [[ "$CREATED_USER" == true ]]; then
    if ! stop_and_prove; then
      sudo -n pkill -KILL -u "$BUILD_UID" >/dev/null 2>&1 || true
      rc=1
    fi
    if ! no_uid_processes; then rc=1; fi
    sudo -n userdel "$BUILD_USER" >/dev/null 2>&1 || rc=1
    if getent group "$BUILD_USER" >/dev/null; then sudo -n groupdel "$BUILD_USER" >/dev/null 2>&1 || rc=1; fi
  fi
  sudo -n rm -rf -- "$ROOT" || rc=1
  rm -f -- "$LOG" "$DENIED"
  exit "$rc"
}
trap cleanup EXIT
[[ "$BUILD_USER" =~ ^ttb[a-z0-9]+$ ]]
! getent passwd "$BUILD_USER" >/dev/null
! getent group "$BUILD_USER" >/dev/null
sudo -n chmod 0711 "$ROOT"
sudo -n useradd --system --user-group --no-create-home --shell /usr/sbin/nologin --home-dir "$ROOT/home" "$BUILD_USER"
CREATED_USER=true
BUILD_UID="$(id -u "$BUILD_USER")"
BUILD_GID="$(id -g "$BUILD_USER")"
[[ "$BUILD_UID" != 0 && "$BUILD_UID" != "$RUNNER_UID" && "$(id -G "$BUILD_USER")" == "$BUILD_GID" ]]
for map in /etc/subuid /etc/subgid; do
  if [[ -f "$map" ]]; then ! sudo -n grep -Eq "^($BUILD_USER|$BUILD_UID):" "$map" || fail; fi
done
sudo -n install -d -m 0755 "$ROOT/tools"
sudo -n install -d -m 0700 -o "$BUILD_UID" -g "$BUILD_GID" "$ROOT/work" "$ROOT/home"
# Intentionally world-writable synthetic file, but service must see it mounted read-only.
printf 'synthetic read-only mount check\n' | sudo -n tee "$ROOT/tools/ro-probe" >/dev/null
sudo -n chmod 0666 "$ROOT/tools/ro-probe"
JAVA=
SDK=
GRADLE=
if [[ "$MODE" == --build ]]; then
  JAVA="$(realpath "$JAVA_HOME")"
  SDK="$(realpath "$ANDROID_HOME")"
  GRADLE_BIN="$(realpath "$(command -v gradle)")"
  GRADLE="$(dirname "$(dirname "$GRADLE_BIN")")"
  [[ -x "$JAVA/bin/java" && -d "$SDK/platforms" && -x "$GRADLE/bin/gradle" ]]
  # ProtectHome=yes must never be relaxed to obtain a toolchain.
  [[ "$JAVA" != /home/* && "$JAVA" != /root/* && "$SDK" != /home/* && "$SDK" != /root/* ]]
  sudo -n cp -a -- "$GRADLE" "$ROOT/tools/gradle"
  sudo -n chown -Rh root:root "$ROOT/tools/gradle"
  sudo -n chmod -R go-w "$ROOT/tools/gradle"
  GRADLE="$ROOT/tools/gradle"
  git archive --format=tar "$GITHUB_SHA" | sudo -n -u "$BUILD_USER" /usr/bin/env -i PATH=/usr/bin:/bin /usr/bin/tar -xf - -C "$ROOT/work"
fi
# Root-owned probe and launcher. Source/Gradle are never executed as runner UID.
sudo -n tee "$ROOT/tools/probe.sh" >/dev/null <<'PROBE'
#!/usr/bin/env bash
set -euo pipefail
[[ "$(id -u)" == "$EXPECTED_UID" && "$(id -G)" == "$EXPECTED_GID" ]]
grep -Eq '^NoNewPrivs:[[:space:]]+1$' /proc/self/status
for cap in CapEff CapPrm CapBnd CapAmb; do grep -Eq "^${cap}:[[:space:]]+0+$" /proc/self/status; done
grep -Fq "/system.slice/$EXPECTED_UNIT" /proc/self/cgroup
for name in GITHUB_ENV GITHUB_OUTPUT GH_TOKEN GITHUB_TOKEN FACTORY_PRIVATE_DELIVERY_TOKEN ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD TABLETOP_PLAY_KEYSTORE_BASE64; do
  [[ ! -v "$name" ]]
done
[[ ! -r "$DENIED" && ! -w "$DENIED" ]]
[[ ! -r "/proc/$HOST_PID/environ" && ! -r "/proc/$HOST_PID/status" ]]
if printf x >> "$BUILD_ROOT/tools/ro-probe" 2>/dev/null; then exit 1; fi
for dir in "$BUILD_ROOT/tools" "$JAVA_HOME" "$ANDROID_HOME"; do
  [[ -n "$dir" ]] || continue
  findmnt -no OPTIONS --target "$dir" | grep -Eq '(^|,)ro(,|$)'
done
if unshare --user true >/dev/null 2>&1; then exit 1; fi
/usr/bin/python3 -I - <<'PY_SOCKET'
import socket
try:
    s=socket.socket(socket.AF_UNIX)
except OSError:
    pass
else:
    s.close()
    raise SystemExit("Unix socket isolation was not enforced")
PY_SOCKET
test -w "$HOME"
test -w "$BUILD_ROOT/work"
if [[ "$MODE" == --qualify ]]; then
  mkdir -p "$BUILD_ROOT/work/probe-output"
  printf 'isolated synthetic bytes only\n' > "$BUILD_ROOT/work/probe-output/probe.txt"
  # Deliberately leave a detached child. Outer teardown must prove no UID process.
  /usr/bin/sleep 600 </dev/null >/dev/null 2>&1 &
  exit 0
fi
VERSION="$("$BUILD_ROOT/tools/gradle/bin/gradle" --version)"
grep -qx 'Gradle 9.3.1' <<< "$VERSION"
exec "$BUILD_ROOT/tools/gradle/bin/gradle" :app:testDebugUnitTest :app:lintRelease :app:assembleRelease :app:bundleRelease --no-daemon --no-build-cache --stacktrace
PROBE
sudo -n chmod 0755 "$ROOT/tools/probe.sh"
# No inherited runner env, no sudo, no mutable SDK/JDK or cgroup escape.
# All build stdout is captured (never interpreted as Actions commands).
if ! sudo -n systemd-run --wait --pipe --service-type=exec --unit="$UNIT" --slice=system.slice \
  --working-directory="$ROOT/work" \
  --property="User=$BUILD_USER" --property="Group=$BUILD_USER" \
  --property=NoNewPrivileges=yes --property=CapabilityBoundingSet= --property=AmbientCapabilities= \
  --property=ProtectSystem=strict --property=ProtectHome=yes --property=ProtectProc=invisible \
  --property=ProtectControlGroups=yes --property=ProtectKernelTunables=yes --property=ProtectKernelModules=yes --property=ProtectKernelLogs=yes \
  --property=PrivateTmp=yes --property=PrivateDevices=yes --property=RestrictNamespaces=yes --property=RestrictSUIDSGID=yes --property=LockPersonality=yes \
  --property="RestrictAddressFamilies=AF_INET AF_INET6 AF_NETLINK" \
  --property=KillMode=control-group --property=SendSIGKILL=yes --property=TimeoutStopSec=15s --property=RuntimeMaxSec=35min \
  --property=UMask=0077 --property="ReadWritePaths=$ROOT/work $ROOT/home" \
  /usr/bin/env -i PATH="${JAVA:+$JAVA/bin:}/usr/bin:/bin" HOME="$ROOT/home" USER="$BUILD_USER" LOGNAME="$BUILD_USER" \
  JAVA_HOME="$JAVA" ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK" GRADLE_USER_HOME="$ROOT/home/.gradle" LC_ALL=C \
  BUILD_ROOT="$ROOT" MODE="$MODE" EXPECTED_UID="$BUILD_UID" EXPECTED_GID="$BUILD_GID" EXPECTED_UNIT="$UNIT" \
  DENIED="$DENIED" HOST_PID="$RUNNER_PID" /usr/bin/bash "$ROOT/tools/probe.sh" >"$LOG" 2>&1; then
  # Treat every build/probe line as untrusted text, not a workflow command.
  tail -n 25 "$LOG" | tr -cd '\11\12\15\40-\176' | sed -e 's/::/: :/g' -e 's/##\[/# #[/g' -e 's/^/[isolated build] /'
  fail
fi
# Never expose custody token until the build UID and full cgroup are gone.
stop_and_prove || fail
mkdir -m 0700 "$OUT"
# Root promotes only exact regular, single-link, build-owned flat outputs via
# O_NOFOLLOW directory traversal, after proving all build processes terminated.
sudo -n /usr/bin/python3 -I - "$ROOT/work" "$OUT" "$BUILD_UID" "$RUNNER_UID" "$RUNNER_GID" "$MODE" <<'PY'
import os, re, shutil, stat, sys
work,out=sys.argv[1:3]
builder,runner,group=map(int,sys.argv[3:6])
mode=sys.argv[6]
DIR=os.O_RDONLY|os.O_DIRECTORY|os.O_NOFOLLOW
def checked_dir(parent, path):
    fd=os.dup(parent)
    try:
        for name in path.split("/"):
            nxt=os.open(name,DIR,dir_fd=fd)
            os.close(fd); fd=nxt
            st=os.fstat(fd)
            assert st.st_uid==builder and stat.S_ISDIR(st.st_mode)
        return fd
    except BaseException:
        os.close(fd); raise
root=os.open(work,DIR)
dest=os.open(out,DIR)
assert os.fstat(root).st_uid==builder
d=os.fstat(dest)
assert d.st_uid==runner and not d.st_mode & 0o077
def promote(path, suffix, target):
    fd=checked_dir(root,path)
    try:
        names=[n for n in os.listdir(fd) if n.endswith(suffix)]
        assert len(names)==1 and re.fullmatch(r"[a-zA-Z0-9._-]+",names[0])
        src=os.open(names[0],os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK,dir_fd=fd)
        with os.fdopen(src,"rb") as f:
            s=os.fstat(f.fileno())
            assert stat.S_ISREG(s.st_mode) and s.st_uid==builder and s.st_nlink==1 and 0<s.st_size<=1024**3
            new=os.open(target,os.O_CREAT|os.O_EXCL|os.O_WRONLY|os.O_NOFOLLOW,0o600,dir_fd=dest)
            with os.fdopen(new,"wb") as w:
                shutil.copyfileobj(f,w)
                w.flush(); os.fsync(w.fileno())
                assert w.tell()==s.st_size
                os.fchown(w.fileno(),runner,group)
    finally:
        os.close(fd)
try:
    if mode=="--qualify":
        promote("probe-output",".txt","probe.txt")
    else:
        promote("app/build/outputs/apk/release",".apk","unsigned.apk")
        promote("app/build/outputs/bundle/release",".aab","unsigned.aab")
finally:
    os.close(dest); os.close(root)
PY
# Confirm it is impossible to have left unprivileged work active before return.
stop_and_prove || fail
if [[ "$MODE" == --qualify ]]; then
  [[ "$(cat "$OUT/probe.txt")" == 'isolated synthetic bytes only' ]]
  rm -- "$OUT/probe.txt"
  rmdir -- "$OUT"
  echo "ISOLATED_RUNNER_SYNTHETIC_PASS"
else
  [[ -f "$OUT/unsigned.apk" && -f "$OUT/unsigned.aab" && ! -L "$OUT/unsigned.apk" && ! -L "$OUT/unsigned.aab" ]]
  echo "ISOLATED_BUILD_AND_TEARDOWN_PASS"
fi
