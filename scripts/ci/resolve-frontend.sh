#!/usr/bin/env bash
set -euo pipefail
input="${1:?checkout obrigatório}"
[[ ! -L "$input" ]] || exit 1
root=$(realpath -e "$input")
sha="${2:?SHA obrigatório}"
[[ "$sha" =~ ^[0-9a-f]{40}$ ]] || exit 1
[[ "$(git -C "$root" rev-parse HEAD)" == "$sha" ]] || { echo 'Revisão divergente' >&2; exit 1; }
valid() {
  local dir="$1" file
  [[ -d "$dir" && ! -L "$dir" ]] || return 1
  [[ "$(realpath -e "$dir")" == "$dir" ]] || return 1
  for file in package.json package-lock.json app.config.js scripts/ci/navigation-cross-repository.cjs src/services/motorNavegacao.ts; do
    [[ -f "$dir/$file" && ! -L "$dir/$file" ]] || return 1
    [[ "$(realpath -e "$dir/$file")" == "$dir/$file" ]] || return 1
  done
  node -e 'const fs=require("node:fs"); try { const p=JSON.parse(fs.readFileSync(process.argv[1],"utf8")); const l=JSON.parse(fs.readFileSync(process.argv[2],"utf8")); const d=l.packages?.[""]?.dependencies; if(!p.dependencies?.expo||!p.dependencies?.["react-native"]||![2,3].includes(l.lockfileVersion)||!d||d.expo!==p.dependencies.expo||d["react-native"]!==p.dependencies["react-native"]||!l.packages["node_modules/expo"]?.version||!l.packages["node_modules/react-native"]?.version) process.exit(1); } catch { process.exit(1); }' "$dir/package.json" "$dir/package-lock.json"
}
matches=()
for dir in "$root" "$root/apps/mobile"; do
  if valid "$dir"; then matches+=("$dir"); fi
done
[[ "${#matches[@]}" == 1 ]] || { echo 'Layout ausente ou ambíguo' >&2; exit 1; }
printf '%s\n' "${matches[0]}"
