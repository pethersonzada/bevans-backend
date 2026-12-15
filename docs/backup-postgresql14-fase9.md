# Fase 9.2 — backup e prova de restauração PG14

**Não executar nesta sessão na produção.** PostgreSQL 14 está fora do suporte upstream em dezembro de 2026; planejar upgrade separado, após ensaio e backup comprovado. Não trocar a versão real para satisfazer CI.

## Pré-requisitos
- Confirmar versão exata, socket, porta, banco, encoding/locale, extensões, usuário e espaço; manter o destino fora do Git, webroot e diretório de APK. Usar role de backup autorizada via peer local e acesso suficiente a todos os schemas.
- Janela aprovada: impedir alterações DDL/roles durante o dump; contagens usam o mesmo snapshot MVCC do arquivo, mas metadados globais não são atômicos com ele. Contagem de tabelas custa I/O; medir antes na VM de 1 GiB. Planejar destino com 2x tamanho do banco + 5 GiB livres; monitorar durante o dump.
- O script nunca conecta por TCP, não usa passwords por argumento, não sobrescreve destino e não restaura em conexão existente. Arquivo custom, roles sem hashes de senha, inventários, SHA-256 e marca de incompleto. Roles e tablespaces são registrados; não recria paths de tablespaces reais. Guardar credenciais de roles em cofre separado. Dump é dado pessoal: criptografar, manter fora do CI, copiar off-site autorizado; hashes locais detectam corrupção, não autenticam contra adulteração maliciosa de todo o bundle.
- Restore executa SQL de origem confiável em cluster temporário privado (sem TCP, usuário sem root); para dados reais, máquina descartável sem acesso externo, extensão/locale correspondentes. Não usar a VM de produção como destino.

## Diagnóstico Termius — somente leitura
```bash
sudo -u postgres psql -X -d postgres -v ON_ERROR_STOP=1 <<'SQL'
SHOW server_version;
SHOW unix_socket_directories;
SHOW port;
SELECT datname,pg_size_pretty(pg_database_size(datname)) FROM pg_database WHERE datallowconn ORDER BY datname;
SQL
/usr/lib/postgresql/14/bin/pg_dump --version
df -h /var/lib /var/backups
```

## Execução futura, somente após autorização específica
No checkout auditado, sem imprimir dados. Substituir banco e socket pelos valores confirmados.
```bash
set -euo pipefail
read -rp 'Banco de aplicação confirmado: ' DB
read -rp 'Diretório socket Unix confirmado: ' SOCKET
read -rp 'Porta confirmada: ' PORT
sudo install -d -m 0700 -o postgres -g postgres /var/backups/bevans
STAMP=$(date -u +%Y%m%dT%H%M%SZ)
sudo -u postgres python3 scripts/backup/pg14_backup.py backup \
  --socket "$SOCKET" --port "$PORT" --user postgres --database "$DB" \
  --out "/var/backups/bevans/$STAMP"
```
Garantir que postgres pode ler o checkout sem ampliar permissões privadas. Se necessário, colocar cópia auditada do script em diretório legível e root-owned. Transferir bundle criptografado para destino isolado aprovado. O script prova restauração integral de objetos e contagens, não igualdade byte a byte de todos os registros nem recuperação de senha/tablespace/ACL do banco como objeto global. Revisar extensões, sequences/valores, large objects, roles, grants e tabelas críticas; comparar invariantes de negócio. Se divergir, falha fechada.

```bash
# Apenas na máquina isolada, com PostgreSQL 14 e usuário não-root:
read -rp 'Bundle local confiável: ' BUNDLE
read -rp 'Scratch isolado com espaço: ' SCRATCH
python3 scripts/backup/pg14_backup.py restore --bundle "$BUNDLE" --scratch "$SCRATCH"
```
Resultado esperado: status restored, schema_equal true, zero índices inválidos; guardar evidência, tempo de restore, RPO/RTO e hash fora do servidor. A fixture CI é sintética; não certifica backup real.

## Migrations e retomada
No checkout aprovado, executar scripts/ci/inventario_migrations.sh e guardar manifesto com SHA do Git. docs/migrations 001–040 são versionadas; não presumir aplicação ou Flyway. Comparar DDL real/restore com SQL, verificar constraints/índices/colunas e preconditions de cada incremento, conferir ledger operacional, ensaiar somente pendentes em cópia separada. HIBERNATE_DDL_AUTO=validate. Não executar migrations na origem. Não reaplicar scripts sem verificar.
Retenção sugerida: 7 diários, 4 semanais, 3 mensais em mídia criptografada independente; capacidade/RPO ajustados pelo operador; não excluir último restore válido nem único backup pré-migração. Sem exclusão automática. Rollback de binário apenas se compatível com schema; restauração em novo cluster após parar escritores e avaliar dados pós-backup; promoção somente autorizada. Se restore falhar, preservar dump, logs locais e último backup comprovado; não restaurar sobre origem.
