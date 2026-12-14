#!/usr/bin/env bash
set -Eeuo pipefail
export LC_ALL=C
cd "$(dirname "$0")/../.."

# Inventário dos arquivos versionados; não executa SQL nem conecta a banco.
git ls-files -z -- \
    'docs/migrations/*.sql' \
    'scripts/sql/*.sql' \
    'scripts/aplicar-permissoes-pos-migracao.sh' \
    'scripts/test-db-permissions.sh' \
    'src/test/resources/sql/main-1a24bb3-schema.sql' |
    sort -z |
    xargs -0 -r sha256sum
