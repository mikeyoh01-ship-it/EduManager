#!/bin/sh
set -eu
umask 077
cd /drill
export RESTIC_REPOSITORY=/drill/repo RESTIC_PASSWORD_FILE=/drill/restic-pass
case "$1" in
backup)
test -s source/raft.snap
test "$(find source/files/course-evidence -type f | wc -l)" -eq 1
sha256sum source/raft.snap source/files/course-evidence/* >manifest
restic init -q
restic backup -q source
restic check --read-data
    ;;
restore)
test ! -e restored
restic restore latest --target /drill/restored
cd restored
sha256sum -c ../manifest
    ;;
*) exit 2 ;;
esac
