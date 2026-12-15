#!/usr/bin/env bash
# Stage the immutable broker only. Never modify the live Auth0 server blindly.
set -Eeuo pipefail
umask 077
[[ $EUID == 0 && $# == 1 && $1 =~ ^[0-9a-f]{40}$ ]] || {
    echo "Usage: root bootstrap.sh EXPECTED_REVIEWED_COMMIT" >&2; exit 2; }
src=$(cd "$(dirname "$0")/../.." && pwd -P)
[[ $(git -C "$src" rev-parse HEAD) == "$1" ]]
[[ -z $(git -C "$src" status --porcelain --untracked-files=all) ]]
mcp=/opt/bevans-infra-mcp/server.py
[[ -f "$mcp" && ! -L "$mcp" && $(stat -c '%u' "$mcp") == 0 ]] || {
    echo "MCP source identity requires review; no changes made" >&2; exit 1; }
systemctl is-active --quiet bevans-infra-mcp.service
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s "$src/scripts/infra-mcp" -p 'test_*.py'
for path in /opt/bevans-infra-admin /var/lib/bevans-infra-admin /etc/bevans-infra-admin; do
    [[ ! -L "$path" ]]
    if [[ -e "$path" ]]; then
        [[ -d "$path" && $(stat -c '%u' "$path") == 0 ]]
        [[ $((8#$(stat -c %a "$path") & 0022)) == 0 ]]
    fi
done
# Do not replace a running broker. Upgrades require reviewed installer.
[[ $(systemctl is-active bevans-infra-admin.socket || :) != active ]] || {
    echo "Existing active broker; leave unchanged" >&2; exit 1; }
groupadd -f bevans-infra-admin
if ! id bevans-infra-restore >/dev/null 2>&1; then
    useradd --system --no-create-home --shell /usr/sbin/nologin bevans-infra-restore
fi
install -d -o root -g root -m 0755 /opt/bevans-infra-admin
install -d -o root -g root -m 0711 /var/lib/bevans-infra-admin
install -d -o root -g root -m 0700 /var/lib/bevans-infra-admin/{staging,jobs,backups}
install -d -o root -g root -m 0711 /var/lib/bevans-infra-admin/work
install -d -o root -g root -m 0700 /etc/bevans-infra-admin
for name in admin_broker.py admin_adapter.py; do
    install -o root -g root -m 0644 "$src/scripts/infra-mcp/$name" "/opt/bevans-infra-admin/$name"
done
install -o root -g root -m 0644 "$src/scripts/backup/pg14_backup.py" /opt/bevans-infra-admin/pg14_backup.py
install -o root -g root -m 0644 "$src/docs/migrations/039-reserva-atualizacao.sql" /opt/bevans-infra-admin/039-reserva-atualizacao.sql
if ! /usr/bin/python3 -I /opt/bevans-infra-admin/admin_broker.py --initialize-policy; then
    echo "DATABASE_POLICY_UNVERIFIED; backup/migration remain blocked"
fi
for name in bevans-infra-admin.socket bevans-infra-admin@.service; do
    path="/etc/systemd/system/$name"
    if [[ -e "$path" || -L "$path" ]]; then
        [[ ! -L "$path" ]] && cmp "$src/scripts/infra-mcp/$name" "$path"
    else
        install -o root -g root -m 0644 "$src/scripts/infra-mcp/$name" "$path"
    fi
done
systemd-analyze verify /etc/systemd/system/bevans-infra-admin.socket \
    /etc/systemd/system/bevans-infra-admin@.service
install -d -o root -g root -m 0700 /var/lib/bevans-infra-admin/original
hash=$(sha256sum "$mcp" | cut -d' ' -f1)
copy="/var/lib/bevans-infra-admin/original/server.$hash.py"
if [[ ! -e "$copy" ]]; then install -o root -g root -m 0600 "$mcp" "$copy"; fi
# Print only structural facts. Never print source literals, environment or credentials.
python3 - "$mcp" <<'PY'
import ast,hashlib,json,sys
from pathlib import Path
p=Path(sys.argv[1]); data=p.read_bytes(); tree=ast.parse(data)
functions=[{"name":n.name,"line":n.lineno,
            "args":[a.arg for a in n.args.args]}
           for n in ast.walk(tree) if isinstance(n,(ast.FunctionDef,ast.AsyncFunctionDef))]
methods=[{"line":n.lineno,"value":n.value} for n in ast.walk(tree)
         if isinstance(n,ast.Constant) and isinstance(n.value,str)
         and n.value in ("tools/list","tools/call","service_status","ping","write_probe")]
print(json.dumps({"source_sha256":hashlib.sha256(data).hexdigest(),
                  "functions":functions,"mcp_markers":methods},ensure_ascii=False))
PY
printf '%s\n' "$1" > /etc/bevans-infra-admin/revision
chmod 0600 /etc/bevans-infra-admin/revision
echo "BEVANS_ADMIN_STAGED; existing MCP unchanged; socket not started"
