# Runbook de atualizações privadas — somente preparação
## Diagnóstico registrado, reconfirmar antes de ativar
Ubuntu 22.04.5 LTS x86_64, Nginx/HTTPS e Java/PostgreSQL em loopback (8080/5432), sem Docker necessário. Registro anterior: 30 GB livres de 45 GB; RAM limitada (~1 GB). Usuário Java observado: ubuntu, sessão de usuário, sem unit ativa dedicada; bevans-homolog.service desabilitada. Nginx www-data, configuração /etc/nginx/sites-available/bevans-backend, domínio bevans-api.duckdns.org. /var/lib/bevans e updates já preparados root:root 0750; Nginx validado. Nenhuma distribuição ativada. Reconfirmar somente mudanças relevantes e franquia OCI; não reiniciar serviços nesta fase.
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
Retenção candidata: quota durável global 2 GiB, reserva física 5 GiB, até duas anteriores por canal (30 dias, graça mínima 24 h), current/previous e recuperação obrigatórios. Durante validação, staging temporário limitado a uma cota adicional e à reserva; nenhum release é excluído por bundle inválido. Se a quota for um teto físico estrito inclusive staging, esta política necessita alteração antes da ativação. Locks .publish.lock (flock) e read.lock (POSIX lockf/FileChannel) coordenam publicação, limpeza, rollback e leitores. Nunca trocar o inode read.lock; não habilitar X-Accel-Redirect sem novo mecanismo de coordenação. Retenção periódica começa desabilitada; somente na implantação autorizada, conferir configuração, executar sudo /usr/local/sbin/bevans-publish-update --dry-run e revisar journal antes de autorizar retentionEnabled e habilitar timer. Em caso de bloqueio por leitura ativa, repetir posteriormente, sem matar o leitor. Em interrupção com diretório mais novo que current, preservar para diagnóstico e reconciliar ponteiros manualmente após verificar assinatura e highwater. Nunca reduzir highwater. Rollback manual root: sudo /usr/local/sbin/bevans-publish-update --rollback stable (ou experimental). Requer assinatura e arquivos anteriores válidos; não autoriza downgrade Android. Se cliente já instalou versão nova, publicar correção com code maior.
Smoke autenticado, usando origem HTTPS real conferida, token descartável de conta de teste e sem imprimir token: GET /atualizacoes/distribuicao/canais, /stable/versao, /stable/{code}/manifesto, /assinatura, /arm64/autorizacao e /arm64/apk com Range bytes=0-15. Confirmar 401 sem token, 403 sem grant, 206 com grant, 416 para Range inválido, e assinatura/hash do bundle. Não ativar em produção até todos os resultados cumulativos aprovados.

### Retenção: comandos de homologação (não executar na produção agora)
Após CI e autorização, em armazenamento isolado, validar read.lock permanente, permissões root:bevans-updates-read 0640 e Java com grupo suplementar. Executar dry-run; conferir candidatos e capacidade. O timer só deve ser habilitado por ação explícita após retentionEnabled=true e systemctl daemon-reload autorizado. Logs: journalctl -u bevans-update-retention.service; não copiar tokens ou grants. Se publicação retornar erro após a ativação, conferir current/highwater e capacidade antes de retry; não reduzir code nem repetir automaticamente. A API continua aceitando somente current, de modo que retomada após nova ativação exige nova consulta ao manifesto (sem servir versão retirada). Testar concorrência em Ubuntu 22.04 com arquivos sintéticos antes da implantação.

## Reserva aprovada e transferência otimizada
Cota durável 2 GiB, staging agregado até 2 GiB adicionais e reserva física 5 GiB. O publicador serializa staging/limpeza e verifica espaço a cada bloco de escrita e após fsync; contabiliza uploads abandonados. Outros processos no mesmo filesystem podem consumir espaço entre verificações; isolamento de quota/filesystem e alertas são necessários para garantia absoluta contra escritores externos. Não habilitar sem medir. O Nginx deve apenas fazer proxy autenticado para Java, sem alias de APK ou cache. Não conceder grupo de leitura ao Nginx. Manter as flags desabilitadas. Cache de integridade em Java autentica blocos enviados sem reler todo APK em cada Range; teste sintético e homologação física obrigatórios.
