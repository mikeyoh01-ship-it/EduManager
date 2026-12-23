# Disposable integration test. No host mounts, published ports or real alert recipients.
[CmdletBinding()]
param([string]$Image='clamav/clamav:1.5.5@sha256:46eb6eaa5c37f92e472b9347090a5bb09f6d2ed57a0fce36af0843ddea98eddd')
$ErrorActionPreference = 'Stop'
$check = @'
set -eu
cat >/etc/clamav/clamd.conf <<'CONF'
User clamav
LocalSocket /tmp/clamd.sock
TCPSocket 3310
TCPAddr 127.0.0.1
Foreground yes
SelfCheck 3600
ConcurrentDatabaseReload no
CONF
clamd >/tmp/daemon.log 2>&1 &
pid=$!
version() {
    printf 'nVERSION\n' | nc -w 3 127.0.0.1 3310 2>/dev/null | cut -d/ -f2
}
wait_version() {
    for attempt in $(seq 1 120); do
        kill -0 "$pid" || { tail /tmp/daemon.log; exit 1; }
        if [ "$(version)" = "$1" ]; then echo "clamd daily=$1"; return; fi
        sleep 2
    done
    tail /tmp/daemon.log
    exit 1
}
before=$(clamscan --version | cut -d/ -f2)
test "$before" -gt 0
wait_version "$before"
timeout 240 freshclam --stdout
after=$(clamscan --version | cut -d/ -f2)
test "$after" -gt "$before" || { echo 'No newer database to test reload' >&2; exit 1; }
wait_version "$after"
cat >/tmp/notify.sh <<'HOOK'
#!/bin/sh
echo ClamAVUpdateFailed | nc -w 2 127.0.0.1 9099
HOOK
chmod 755 /tmp/notify.sh
timeout 60 nc -l -s 127.0.0.1 -p 9099 >/tmp/received &
receiver=$!
sleep 1
kill -0 "$receiver"
cat >/tmp/failure.conf <<'CONF'
DatabaseOwner clamav
PrivateMirror http://127.0.0.1:1
MaxAttempts 1
OnErrorExecute /tmp/notify.sh
CONF
status=0
timeout 45 freshclam --config-file=/tmp/failure.conf --stdout --update-db=daily || status=$?
echo "Failure simulation status=$status"
test "$status" -ne 0
test "$status" -lt 124
wait "$receiver"
grep -Fx ClamAVUpdateFailed /tmp/received
wait_version "$after"
echo clean >/tmp/clean
clamdscan /tmp/clean
exit 0
'@
$check.Replace("`r",'') + "`n" | docker run --rm -i --pull=never --network bridge --entrypoint sh $image -s
if ($LASTEXITCODE -ne 0) { throw "ClamAV reload verification failed (exit $LASTEXITCODE)" }
