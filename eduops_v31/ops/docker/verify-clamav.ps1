# Check the pinned review image without mounting host files or persistent volumes.
[CmdletBinding()]
param([switch]$Refresh, [string]$Image='clamav/clamav:1.5.5@sha256:46eb6eaa5c37f92e472b9347090a5bb09f6d2ed57a0fce36af0843ddea98eddd')
$ErrorActionPreference = 'Stop'
$network = if ($Refresh) { 'bridge' } else { 'none' }
$check = @'
set -eu
export TZ=UTC
date -u
clamscan --version
refresh_failed=0
if [ "$REFRESH" = 1 ]; then
    timeout 180 freshclam --stdout || refresh_failed=1
fi
version=$(clamscan --version)
echo "$version"
case "$version" in
    'ClamAV 1.5.5/'*) ;;
    *) exit 2 ;;
esac
db=/var/lib/clamav
daily=$db/daily.cvd
if [ -f "$db/daily.cld" ]; then daily=$db/daily.cld; fi
sigtool --info "$daily" > /tmp/info
grep -E '^(Build time|Version|Signatures|Verification)' /tmp/info
echo 'EduOps.Test:0:*:4544554f50535f46495854555245' >/tmp/eduops.ndb
echo EDUOPS_FIXTURE >/tmp/probe
echo clean >/tmp/clean
status=0
clamscan --no-summary -d "$db" -d /tmp/eduops.ndb /tmp/clean /tmp/probe >/tmp/result || status=$?
cat /tmp/result
test "$status" = 1
grep -Fxq '/tmp/clean: OK' /tmp/result
grep -Eq '^/tmp/probe: EduOps[.]Test([.]UNOFFICIAL)? FOUND$' /tmp/result
if [ "$refresh_failed" != 0 ]; then echo 'Signature update failed' >&2; exit 2; fi
exec clamscan --fail-if-cvd-older-than=7 --no-summary /tmp/clean
'@
$check.Replace("`r",'') + "`n" | docker run --rm -i --pull=never --network $network -e "REFRESH=$([int]$Refresh.IsPresent)" --entrypoint sh $image -s
if ($LASTEXITCODE -ne 0) { throw "ClamAV verification failed (exit $LASTEXITCODE)" }
