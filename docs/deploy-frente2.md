# Deploy Frente 2 (PostgreSQL na VM Oracle)

Aplicar somente migrations ainda não aplicadas, na ordem abaixo, após backup e validação de schema/role. Usar psql com ON_ERROR_STOP=1 como role de migração; não como role da aplicação. Implantar backend antes do APK novo; manter o endpoint offset /rotas-publicas/catalogo. O cursor usa /rotas-publicas/catalogo/cursor. Em rollback de aplicação, preferir manter os objetos aditivos.

## 034 — docs/migrations/034-limite-directions-viagem.sql

Substitui o CHECK de consultas entre 1 e 12 (032) por consultas >= 1. Preserva reservas; teto controlado no serviço. Script histórico, não editar migrations aplicadas. Antes de restaurar a constraint, verificar que não há consultas acima de 12; não truncar contadores.

```sql
SELECT viagem_id, consultas FROM mapbox_navegacao WHERE consultas > 12;
BEGIN;
ALTER TABLE mapbox_navegacao DROP CONSTRAINT mapbox_navegacao_consultas_check;
ALTER TABLE mapbox_navegacao ADD CONSTRAINT mapbox_navegacao_consultas_check CHECK (consultas BETWEEN 1 AND 12);
COMMIT;
```

Se a verificação encontrar linhas, não executar o rollback de schema; a constraint anterior não é compatível com esses dados. O ADD falha atomicamente se existirem linhas incompatíveis.

## 035 — docs/migrations/035-conclusoes-paradas.sql

Cria conclusoes_paradas, FK operacoes_viagem, chave composta (operacao_id, chave), revisao não negativa. CREATE TABLE histórico sem IF NOT EXISTS; não reaplicar. Preferir conservar a tabela em rollback da aplicação. Rollback físico somente após desativar código dependente e exportar/validar dados; aborta se houver dados.

```sql
BEGIN;
LOCK TABLE conclusoes_paradas IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM conclusoes_paradas) THEN
    RAISE EXCEPTION 'Rollback 035 bloqueado: existem conclusões persistidas';
  END IF;
END $$;
DROP TABLE conclusoes_paradas;
COMMIT;
```

## 036 — docs/migrations/036-catalogo-cursor-indices.sql

Seis índices IF NOT EXISTS, sem alteração de dados, colunas, extensões ou contrato antigo. Reaplicável. CREATE INDEX normal pode bloquear escritas durante criação; usar janela de manutenção e verificar espaço. Rollback físico opcional; manter índices é preferível e compatível com aplicação anterior.

```sql
BEGIN;
DROP INDEX IF EXISTS idx_catalogo_ocupacao_turma;
DROP INDEX IF EXISTS idx_catalogo_dia_rota;
DROP INDEX IF EXISTS idx_catalogo_turno_normalizado_id;
DROP INDEX IF EXISTS idx_catalogo_modo_id;
DROP INDEX IF EXISTS idx_catalogo_categoria_modo_id;
DROP INDEX IF EXISTS idx_catalogo_cidade_normalizada_id;
COMMIT;
```

Executar rollback físico na ordem inversa, somente se necessário. Não remover índices antigos. Validar schema, privilégios, health, catálogo legado paginado e cursor após deploy. Homologação em aparelho real e smoke test de APK de produção são distintos de testes de integração.
