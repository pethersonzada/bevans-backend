#!/usr/bin/env bash
set -euo pipefail
resolver="$(cd "$(dirname "$0")" && pwd)/resolve-frontend.sh"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
count=0
put() {
  local d="$1"
  mkdir -p "$d/scripts/ci" "$d/src/services"
  touch "$d/app.config.js" "$d/scripts/ci/navigation-cross-repository.cjs" "$d/src/services/motorNavegacao.ts"
  printf '%s\n' '{"dependencies":{"expo":"57.0.0","react-native":"0.86.3"}}' > "$d/package.json"
  printf '%s\n' '{"lockfileVersion":3,"packages":{"":{"dependencies":{"expo":"57.0.0","react-native":"0.86.3"}},"node_modules/expo":{"version":"57.0.0"},"node_modules/react-native":{"version":"0.86.3"}}}' > "$d/package-lock.json"
}
fixture() {
  root=$(mktemp -d "$tmp/fixture.XXXXXX")
  for layout in "$@"; do put "$root/$layout"; done
  git -C "$root" init -q
  git -C "$root" add .
  git -C "$root" -c user.name=Fixture -c user.email=fixture@example.invalid commit --allow-empty -qm fixture
  sha=$(git -C "$root" rev-parse HEAD)
}
ok() {
  local output
  output=$(bash "$resolver" "$root" "$sha")
  [[ "$output" == "$1" ]]
  count=$((count+1)); echo "ok $count - layout válido"
}
reject() {
  local label="$1" revision="${2:-$sha}" checkout="${3:-$root}" output
  if output=$(bash "$resolver" "$checkout" "$revision" 2>/dev/null); then echo "not ok - $label"; exit 1; fi
  [[ -z "$output" ]]
  count=$((count+1)); echo "ok $count - $label"
}
fixture ''; ok "$root"
fixture apps/mobile; ok "$root/apps/mobile"
fixture ''; reject 'SHA divergente' 0000000000000000000000000000000000000000
reject 'SHA inválido' main
fixture; reject 'layout ausente'
fixture '' apps/mobile; reject 'layout ambíguo'
for file in app.config.js package-lock.json scripts/ci/navigation-cross-repository.cjs src/services/motorNavegacao.ts; do
  fixture ''; rm "$root/$file"; reject "arquivo ausente $file"
done
for value in '{' '{}' '{"lockfileVersion":3,"packages":{"":{"dependencies":{"expo":"wrong"}}}}'; do
  fixture ''; printf '%s' "$value" > "$root/package-lock.json"; reject 'lockfile inválido'
done
fixture ''; mv "$root/app.config.js" "$root/real.js"; ln -s real.js "$root/app.config.js"; reject 'link de arquivo'
fixture ''; mv "$root/scripts" "$root/real-scripts"; ln -s real-scripts "$root/scripts"; reject 'link intermediário'
fixture apps/mobile; mv "$root/apps/mobile" "$root/apps/real"; ln -s real "$root/apps/mobile"; reject 'link de layout'
fixture ''; ln -s "$root" "$tmp/root-link"; reject 'link no checkout' "$sha" "$tmp/root-link"
echo "$count casos aprovados"
