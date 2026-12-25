#!/usr/bin/env bash
set -euo pipefail
# Executar somente na VM BeVans, pelo proprietario, apos validar a identidade do servico.
[[ $EUID == 0 && $# == 3 ]] || { echo "Uso: sudo bash setup-vm.sh USUARIO_JAVA CHAVE_PUBLICA_SSH_ARQUIVO CHAVE_PUBLICA_MANIFESTO_PEM"; exit 1; }
runtime=$1; sshkey=$2; manifest=$3
[[ "$runtime" != root && "$runtime" != bevans-publish ]] && id "$runtime" >/dev/null
[[ -f "$sshkey" && -f "$manifest" ]] && ssh-keygen -lf "$sshkey" >/dev/null
openssl pkey -pubin -in "$manifest" -noout
bits=$(openssl rsa -pubin -in "$manifest" -text -noout | sed -n 's/^Public-Key: (\([0-9][0-9]*\) bit)$/\1/p')
[[ "$bits" =~ ^[0-9]+$ && "$bits" -ge 2048 ]]
[[ -x /usr/bin/apksigner && -f /usr/bin/apksigner ]]
for tool in /usr/bin/apksigner "$(readlink -f /usr/bin/apksigner)"; do
  [[ $(stat -Lc '%u' "$tool") == 0 && $((8#$(stat -Lc '%a' "$tool") & 0022)) == 0 ]]
done
/usr/bin/apksigner version >/dev/null
groupadd -f bevans-updates-read
id bevans-publish >/dev/null 2>&1 || useradd -m -s /bin/sh bevans-publish
passwd -l bevans-publish >/dev/null
usermod -aG bevans-updates-read "$runtime"
root=/var/lib/bevans/updates
install -d -o root -g bevans-updates-read -m 0750 /var/lib/bevans "$root" "$root/stable" "$root/experimental"
# O inode do lock nunca deve ser trocado (nem por nova execucao deste script).
if [[ ! -e "$root/read.lock" && ! -L "$root/read.lock" ]]; then
  install -o root -g bevans-updates-read -m 0640 /dev/null "$root/read.lock"
fi
[[ -f "$root/read.lock" && ! -L "$root/read.lock" && $(stat -c "%U:%G:%a:%h" "$root/read.lock") == root:bevans-updates-read:640:1 ]]
install -d -o root -g root -m 0700 /etc/bevans
[[ -e "$root/grants.txt" ]] || printf '# Sem contas autorizadas\n' | install -o root -g bevans-updates-read -m 0640 /dev/stdin "$root/grants.txt"
if [[ -e "$root/manifest-public.pem" ]]; then cmp "$manifest" "$root/manifest-public.pem"; else install -o root -g bevans-updates-read -m 0640 "$manifest" "$root/manifest-public.pem"; fi
[[ -e /etc/bevans/update-publish.json ]] || printf '{"enabled":false,"retentionEnabled":false,"quotaBytes":2147483648,"reserveBytes":5368709120,"baselineVersionCode":null,"retention":{"keepPrevious":2,"maxAgeDays":30,"resumeGraceHours":24,"temporaryAgeHours":24}}\n' > /etc/bevans/update-publish.json
chmod 0600 /etc/bevans/update-publish.json
install -o root -g root -m 0644 "$(dirname "$0")/bevans_retention.py" /usr/local/sbin/bevans_retention.py
install -o root -g root -m 0755 "$(dirname "$0")/publish.py" /usr/local/sbin/bevans-publish-update
# Apenas instala as units; nao habilita, inicia ou recarrega servicos.
install -o root -g root -m 0644 "$(dirname "$0")/bevans-update-retention.service" /etc/systemd/system/bevans-update-retention.service
install -o root -g root -m 0644 "$(dirname "$0")/bevans-update-retention.timer" /etc/systemd/system/bevans-update-retention.timer
home=$(getent passwd bevans-publish | cut -d: -f6)
[[ -n "$home" && -d "$home" && ! -L "$home" && "$(realpath "$home")" == "$home" ]]
# O usuário restrito não pode substituir .ssh renomeando o diretório pai.
chown root:root "$home"; chmod 0755 "$home"
install -d -o root -g root -m 0755 "$home" "$home/.ssh"
read -r keytype keydata _ < "$sshkey"
[[ "$keytype" == ssh-ed25519 && "$keydata" =~ ^[A-Za-z0-9+/=]+$ ]]
tmp=$(mktemp); trap 'rm -f "$tmp"' EXIT
printf 'restrict,command="/usr/bin/sudo -n /usr/local/sbin/bevans-publish-update" %s %s\n' "$keytype" "$keydata" > "$tmp"
if [[ -e "$home/.ssh/authorized_keys" ]]; then cmp "$tmp" "$home/.ssh/authorized_keys"; else install -o root -g root -m 0644 "$tmp" "$home/.ssh/authorized_keys"; fi
printf 'bevans-publish ALL=(root) NOPASSWD: /usr/local/sbin/bevans-publish-update ""\n' > "$tmp"
visudo -cf "$tmp"
install -o root -g root -m 0440 "$tmp" /etc/sudoers.d/bevans-publish
echo "Configuracao preparada; publicacao e API continuam desabilitadas."
