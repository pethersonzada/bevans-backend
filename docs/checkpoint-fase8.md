# Checkpoint Fase 8 — 14/12/2026

Estado: EM EXECUÇÃO. Não autoriza Fase 9, deploy, migrations, credenciais, APK real ou merge em main.

## Escopo recuperado
Monorepo Android/Web e núcleo compartilhado; notificações, catálogo/filtros/favoritos, solicitações, operações de viagem, excursões (inscrição, ida/volta, embarque/desembarque, rastreamento e histórico), assistentes, tokens, navegação, paridade, segurança Maven, distribuição privada, retenção e limpeza auditada. Homologação física e implantação são etapas separadas. Não repetir trabalho integrado sem evidência de regressão.

## Revisões e evidências
- Backend main preservada: 69ecc7d7acf7f79beaa1e398d31a5d3325171c58.
- Backend código cumulativo validado: dfa17bdebfed158525dfe111cf726c40281928c5, PR #142 draft. #143 continua draft contra main, #145 e #144 integrados experimentalmente.
- Backend CI [49376271520](https://github.com/pethersonzada/bevans-backend/actions/runs/49376271520) success (inclui OSV candidato); [49376271738](https://github.com/pethersonzada/bevans-backend/actions/runs/49376271738) success. Não presume aprovação de novas revisões.
- Frontend main preservada: f2c9d002bfa05d1e08924a89c67c11fc8f1152da. #151 draft, integração 6209d6e702ae4c8679a2038127217883d736ac47 após merge experimental #166; candidato 1e2a9656dca81cf0264f94e0c6247dfd8d74c956 com 9 checks success. Revalidação pós-merge ainda em andamento na consulta.
- #167 anterior 973818c80f30aeec1eacca15fd6ff19c8bd3bf27: 13 checks success, incluindo Kotlin/installer, contratos, reserva e dry-run. Reconciliado por merge sem force push em 00c88fbc02ff4ac743081ca65b95e96ba102fd83; preservados os dois diffs de documentação. PR draft e mesclável. Novos workflows [49377708995](https://github.com/pethersonzada/bevans-frontend/actions/runs/49377708995), [49377709003](https://github.com/pethersonzada/bevans-frontend/actions/runs/49377709003), [49377708896](https://github.com/pethersonzada/bevans-frontend/actions/runs/49377708896) em andamento na consulta; [49377708939](https://github.com/pethersonzada/bevans-frontend/actions/runs/49377708939) success.
- Commits anteriores de progresso e transporte: 2121ad5a54c7e962e11fe98f562b41e63d7e9267 e 6a848d7c45acc1cb8e7b88bf0a3303b91f427ea6 (referências do relatório anterior).

## Achados e decisões
- Distribuição atual: Java autentica e autoriza explicitamente stable/experimental, verifica manifesto e tamanho; faz hash integral do APK a cada requisição e transfere via FileChannel com buffer limitado. Não há X-Accel-Redirect. Range atualmente só autoriza versão current. Nginx offload exige proteção contra corrida entre autorização, abertura e remoção, limites próprios e validação de Range/revogação; não habilitar antes dos testes.
- Publicador: flock exclusivo .publish.lock, tar validado, quota/reserva e ponteiros current/previous/highwater. Não há retenção automática; não existe lock coordenado com leitor Java. Não excluir versões antes de resolver proteção de downloads e recuperação.
- VM existente: distribuição não ativada. Não repetir diagnóstico integral. Sem mudança remota. Capacidade OCI ainda exige confirmação de franquia real.
- Auditoria remota: ambos repositórios públicos; releases REST vazias; 74 branches backend, 107 frontend; 170 artifacts backend e 273 frontend na consulta paginada. 17 previews Android (13 universal + 4 arm64), 1 laboratório nav-sdk potencialmente contém APK, não expirados. Nomes e tamanhos não comprovam assinatura ou conteúdo. Não apagar sem inventário e aprovação; exclusão não revoga cópias baixadas. Endpoint tags indisponível via conector; inventário histórico de APKs, caches, tags e forks ainda pendente.

## Pendências
- Concluir CI pós #166 e #167 reconciliado. Integrar #167 exclusivamente ao experimental após aprovação integral; revalidar cumulativo contra backend experimental atualizado.
- Auditar fonte real de progressão, histórico e operações individuais do passageiro; descrição #166 (guia manual) diverge de registro posterior (progressão/recálculo). Auditar assistentes, filtros, componentes e design tokens.
- Retenção configurável, dry-run, locking leitor/publicador, temporários, quota e reserva, testes de falha/concorrrência; depois avaliar Nginx offload, runbooks e segurança ponta a ponta.
- Limpeza técnica dos dois repositórios, referências legadas e workflows; inventário remoto separado, nenhuma exclusão irreversível.
- Homologação física, configuração VM, bootstrap, publicação privada e migrations: dependem de aprovação, nunca nesta etapa.

## Próxima ação exata
Consultar checks do PR #167 no HEAD 00c88fbc02ff4ac743081ca65b95e96ba102fd83 e CI pós #166. Em paralelo, implementar retenção em branch própria a partir do candidato backend aprovado, com testes sintéticos e proteção explícita dos leitores. O ambiente de execução local não resolve github.com; leitura/escrita via conector GitHub funciona, testes completos via CI.
