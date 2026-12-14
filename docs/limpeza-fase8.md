# Limpeza técnica Fase 8 — backend

Removidos import ByteBuffer obsoleto do serviço de distribuição e as duplicatas de require/fsync_dir do publicador, agora compartilhadas com bevans_retention.py (fsync com O_NOFOLLOW). Atualizadas as descrições contraditórias sobre hash integral por requisição. Preservados fallback SHA-256 para Python 3.10 da VM, certificados, contratos existentes, identificadores, scripts SQL e migrations históricas. CI e testes de publicação/rollback exigidos antes de integrar. Auditoria integral de demais imports, dependências e endpoints ainda pendente.

## Revisão de imports e dependências
Auditoria 49402922535 (frontend, backend fixado em baeba92): 540 arquivos rastreados, 529 fontes/textos examinados, sem duplicatas exatas nem referências ao nome anterior; candidatos Java conferidos no arquivo integral, removendo somente imports sem outra ocorrência do símbolo. Maven dependency:analyze-only reportou starters Spring, driver PostgreSQL, H2 e spring-dotenv como aparentemente não usados; preservados por uso indireto, auto-configuração, runtime e testes. Nenhuma remoção de dependência baseada apenas em análise de bytecode. Não alterar contratos, migrations, certificados ou identificadores.

Imports removidos:
- `src/main/java/com/bevans/model/InscricaoExcursao.java` (InscricaoExcursaoRequest)
- `src/main/java/com/bevans/security/AccessPolicy.java` (Endereco)
- `src/main/java/com/bevans/security/SecurityConfig.java` (HttpStatus)
- `src/main/java/com/bevans/service/IntegridadeApk.java` (Arrays)
- `src/main/java/com/bevans/service/TelemetriaViagemService.java` (PosicaoRequest)
- `src/main/java/com/bevans/service/UsuarioService.java` (FirebaseAuth)
- `src/test/java/com/bevans/security/RotaPermissoesExtrasHttpTest.java` (Usuario)
- `src/test/java/com/bevans/security/TurmaAutorizacaoHttpTest.java` (anyString)
