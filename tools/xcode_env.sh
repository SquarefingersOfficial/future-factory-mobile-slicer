#!/bin/bash
# Source me: `source tools/xcode_env.sh`. Exports DEVELOPER_DIR from the repo-root `xcode_version` file
# (single source of truth, shared with CI). Never uses `xcode-select -s`. Looks in $XCODES_DIRECTORY (CI), then /Applications.
_pk_root="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")/.." && pwd)"
_pk_ver="$(tr -d '[:space:]' < "$_pk_root/xcode_version")"
_pk_app=""
for _pk_dir in "${XCODES_DIRECTORY:-}" /Applications; do
  [ -n "$_pk_dir" ] && [ -d "$_pk_dir" ] || continue
  _pk_app="$(find "$_pk_dir" -maxdepth 1 -name "Xcode*${_pk_ver}*.app" ! -iname '*beta*' 2>/dev/null | sort | tail -n 1)"
  [ -n "$_pk_app" ] && break
done
if [ -z "$_pk_app" ]; then
  echo "xcode_env: no Xcode matching '$_pk_ver' found" >&2
  return 1 2>/dev/null || exit 1
fi
export DEVELOPER_DIR="$_pk_app/Contents/Developer"
unset _pk_root _pk_ver _pk_app _pk_dir
