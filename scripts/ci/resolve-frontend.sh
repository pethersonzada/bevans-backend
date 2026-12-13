#!/usr/bin/env bash
set -euo pipefail
root=$(realpath -e "${1:?checkout obrigatório}")
sha="${2:?SHA obrigatório}"
[[ "$sha" =~ ^[0-9a-f]{40}$ ]] || exit 1
[[ "$(git -C "$root" rev-parse HEAD)" == "$sha" ]] || { echo 'Revisão divergente' >&2; exit 1; }
valid() {
  local dir="$1" file
  [[ -d "$dir" && ! -L "$dir" ]] || return 1
  [[ "$(realpath -e "$dir")" == "$dir" ]] || return 1
  for file in package.json package-lock.json app.config.js scripts/ci/navigation-cross-repository.cjs src/services/motorNavegacao.ts; do
    [[ -f "$dir/$file" && ! -L "$dir/$file" ]] || return 1
    [[ "$(realpath -e "$dir/$file")" == "$dir/"* ]] || return 1
  done
  node -e 'const p=JSON.parse(require("node:fs").readFileSync(process.argv[1],"utf8")); if(!p.dependencies?.expo||!p.dependencies?.["react-native"]) process.exit(1)' "$dir/package.json"
}
matches=()
for dir in "$root" "$root/apps/mobile"; do
  if valid "$dir"; then matches+=("$dir"); fi
done
[[ "${#matches[@]}" == 1 ]] || { echo 'Layout ausente ou ambíguo' >&2; exit 1; }
printf '%s\n' "${matches[0]}"
