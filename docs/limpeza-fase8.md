# Limpeza técnica Fase 8 — backend

Removidos import ByteBuffer obsoleto do serviço de distribuição e as duplicatas de require/fsync_dir do publicador, agora compartilhadas com bevans_retention.py (fsync com O_NOFOLLOW). Atualizadas as descrições contraditórias sobre hash integral por requisição. Preservados fallback SHA-256 para Python 3.10 da VM, certificados, contratos existentes, identificadores, scripts SQL e migrations históricas. CI e testes de publicação/rollback exigidos antes de integrar. Auditoria integral de demais imports, dependências e endpoints ainda pendente.
