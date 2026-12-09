#!/bin/sh
# Forced command for the MixLedger backup key: stores whatever arrives on stdin as a NEW file and prints its SHA-256.
# The key cannot read, list, overwrite or delete anything. Size is capped so a compromised sender cannot fill the disk.
set -eu
umask 077
dir="$HOME/mixledger-backups"
name="$(date -u +%Y%m%dT%H%M%SZ).mlb"
[ ! -e "$dir/$name" ] || { echo "name collision" >&2; exit 1; }
head -c 209715200 > "$dir/$name.part"
[ -s "$dir/$name.part" ] || { rm -f "$dir/$name.part"; echo "empty upload rejected" >&2; exit 1; }
mv "$dir/$name.part" "$dir/$name"
sha256sum "$dir/$name" | cut -d' ' -f1
