#!/usr/bin/env bash
set -euo pipefail
# Executar somente na VM BeVans, pelo proprietario, apos validar a identidade do servico.
[[ $EUID == 0 && $# == 3 ]] || { echo "Uso: sudo bash setup-vm.sh USUARIO_JAVA CHAVE_PUBLICA_SSH_ARQUIVO CHAVE_PUBLICA_MANIFESTO_PEM"; exit 1; }
runtime=$1; sshkey=$2; manifest=$3
[[ "$runtime" != root && "$runtime" != bevans-publish ]] && id "$runtime" >/dev/null
[[ -f "$sshkey" && -f "$manifest" ]] && ssh-keygen -lf "$sshkey" >/dev/null
openssl pkey -pubin -in "$manifest" -noout
groupadd -f bevans-updates-read
id bevans-publish >/dev/null 2>&1 || useradd -m -s /bin/sh bevans-publish
passwd -l bevans-publish >/dev/null
usermod -aG bevans-updates-read "$runtime"
root=/var/lib/bevans/updates
install -d -o root -g bevans-updates-read -m 0750 "$root" "$root/stable" "$root/experimental"
install -d -o root -g root -m 0700 /etc/bevans
[[ -e "$root/grants.txt" ]] || printf '# Sem contas autorizadas\n' | install -o root -g bevans-updates-read -m 0640 /dev/stdin "$root/grants.txt"
if [[ -e "$root/manifest-public.pem" ]]; then cmp "$manifest" "$root/manifest-public.pem"; else install -o root -g bevans-updates-read -m 0640 "$manifest" "$root/manifest-public.pem"; fi
[[ -e /etc/bevans/update-publish.json ]] || printf '{"enabled":false,"quotaBytes":2147483648,"reserveBytes":5368709120,"baselineVersionCode":null}\n' > /etc/bevans/update-publish.json
chmod 0600 /etc/bevans/update-publish.json
install -o root -g root -m 0755 "$(dirname "$0")/publish.py" /usr/local/sbin/bevans-publish-update
home=$(getent passwd bevans-publish | cut -d: -f6)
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
