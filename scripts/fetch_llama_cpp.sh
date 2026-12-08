#!/usr/bin/env bash
# Downloads llama.cpp into app/src/main/cpp/llama.cpp so Gradle builds the native engine.
# Usage: scripts/fetch_llama_cpp.sh [tag]
# The tag is VERIFIED with `git ls-remote` first. If it does not exist, the newest release tag (bNNNN) is used,
# and as a last resort the default branch. The resolved ref is written to llama.cpp/RESOLVED_REF.
# llama_jni.cpp needs the "new" API (llama_model_load_from_file / llama_init_from_model / llama_vocab_*), i.e. >= b4600.
set -euo pipefail
WANTED="${1:-b5200}"
REPO=https://github.com/ggml-org/llama.cpp
DEST="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/cpp/llama.cpp"
if [ -f "$DEST/CMakeLists.txt" ]; then echo "llama.cpp already present at $DEST"; exit 0; fi
if git ls-remote --exit-code --tags "$REPO" "refs/tags/$WANTED" >/dev/null 2>&1; then
  REF="$WANTED"
else
  echo "Tag $WANTED not found; looking for the newest release tag." >&2
  REF="$(git ls-remote --tags --refs "$REPO" 'refs/tags/b*' | sed 's#.*refs/tags/##' | sort -V | tail -n1 || true)"
  [ -n "$REF" ] || REF=master
fi
rm -rf "$DEST"
git clone --depth 1 --branch "$REF" "$REPO" "$DEST"
echo "$REF" > "$DEST/RESOLVED_REF"
rm -rf "$DEST/.git"
# Sanity check: the symbols llama_jni.cpp relies on must exist in the fetched headers.
missing=0
for s in llama_model_load_from_file llama_init_from_model llama_model_get_vocab llama_vocab_is_eog llama_model_chat_template; do
  grep -rq "$s" "$DEST/include/llama.h" || { echo "::warning::llama.h ($REF) lacks $s - llama_jni.cpp must be adapted" >&2; missing=1; }
done
[ "$missing" = 0 ] && echo "llama.cpp $REF fetched; API symbols OK." || { echo "API mismatch -> failing so CI can fall back." >&2; exit 2; }
