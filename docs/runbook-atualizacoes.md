# Runbook de atualizações privadas — somente preparação
## Diagnóstico registrado, reconfirmar antes de ativar
Ubuntu 22.04.5 LTS x86_64, Nginx/HTTPS e Java/PostgreSQL em loopback (8080/5432), sem Docker necessário. Registro anterior: 30 GB livres de 45 GB; RAM limitada (~1 GB). A cota OCI e o usuário/unit atual do Java não foram verificados nesta etapa. Não assumir nomes de serviços.
```sh
cat /etc/os-release; uname -m
df -h /var/lib; df -i /var/lib; free -h
sudo ss -lntp
ps -eo user,pid,comm | grep -E 'java|nginx|postgres'
systemctl list-units --type=service --state=running
sudo nginx -t
sudo nginx -T 2>/dev/null | grep -E 'server_name|proxy_pass|listen|ssl_certificate '
```
Conferir na console OCI a franquia de saída, alertas e consumo. Não divulgar a saída de configuração completa. Estimar bytes ARM64/universal x downloads, mais retomadas.
## Preparação (não executada)
Gerar chave SSH Ed25519 dedicada no ambiente do proprietário, armazenar a privada apenas no ambiente protegido do Actions, e conferir fingerprint da chave host por canal independente. Não usar ssh-keyscan como fonte única de confiança. Obter o PEM público RSA do manifesto já utilizado, sem copiar chave privada à VM.
No checkout aprovado do backend, executar:
```sh
sudo bash scripts/updates/setup-vm.sh "$USUARIO_REAL_JAVA" "$ARQUIVO_PUBLICO_SSH" "$PEM_PUBLICO_MANIFESTO"
sudoedit /etc/bevans/update-publish.json
sudoedit /var/lib/bevans/updates/grants.txt
```
Config inicia disabled e baselineVersionCode null. Preencher maior versionCode de todas as distribuições existentes, confirmar quota inicial 2 GiB e reserva 5 GiB, manter disabled até autorização. grants.txt usa linhas "stable UID" e "experimental UID"; revogar removendo linha, preservar dono root/grupo bevans-updates-read e modo 0640. Não publicar UIDs.
Adicionar ao ambiente do serviço Java existente (sem mudar credenciais): APP_UPDATES_DISTRIBUTION_ENABLED=false, APP_UPDATES_DISTRIBUTION_ROOT=/var/lib/bevans/updates. Reinício autorizado na Fase 9 necessário para grupo/flag. Nunca executar Java como root. Nginx mantém proxy autenticado para Spring; não criar alias público. Streaming escolhido até verificar configuração e limites reais do proxy. Não permitir cache compartilhado ou logs de Authorization. Nginx X-Accel-Redirect pode ser avaliado após medir I/O; exigiria localização internal e limites de streams no proxy, não basta configurar alias.
## Publicação autorizada (Fase 9)
O comando SSH fixo recebe tar com seis arquivos, valida assinatura RSA, hashes, variantes, quota e highwater, serializa via flock, grava versão imutável e troca current atomicamente. Chave SSH não dá shell nem aceita argumentos. Habilitar config apenas após validar as gates e conferir baseline; backend continua desabilitado até smoke autorizado. Testar primeiro em cópia isolada com arquivos sintéticos.
Não apagar diretórios automaticamente. Atual e anterior por canal são protegidos; ao atingir quota, publicação é recusada. Após confirmar ausência de transferências, proprietário pode definir retenção adicional; nunca reduzir highwater. Rollback manual root: sudo /usr/local/sbin/bevans-publish-update --rollback stable (ou experimental). Requer assinatura e arquivos anteriores válidos; não autoriza downgrade Android. Se cliente já instalou versão nova, publicar correção com code maior.
Smoke autenticado, usando origem HTTPS real conferida, token descartável de conta de teste e sem imprimir token: GET /atualizacoes/distribuicao/canais, /stable/versao, /stable/{code}/manifesto, /assinatura, /arm64/autorizacao e /arm64/apk com Range bytes=0-15. Confirmar 401 sem token, 403 sem grant, 206 com grant, 416 para Range inválido, e assinatura/hash do bundle. Não ativar em produção até todos os resultados cumulativos aprovados.
