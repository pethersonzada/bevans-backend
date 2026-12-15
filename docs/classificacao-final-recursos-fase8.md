# Classificação final de refs e recursos — Fase 8

Evidência: frontend run 49408403064/job 152076699322, somente leitura. 79 branches backend, 115 frontend, 16 caches backend, 132 frontend, 5 e 24 workflows registrados. Ancestralidade em main/experimental, commits exclusivos e git cherry, equivalência de árvore, PRs abertos/mesclados e referências textuais do código/config ativos. Abandono não inferido de idade. Squash com commits exclusivos é preservado, ainda que PR tenha sido mesclado. A auditoria não remove nada.

## Recursos Android
Os 17 IDs do documento evidencias-apks-historicos-fase8.md foram confirmados no inventário paginado frontend. A auditoria não encontrou referência de runtime ou configuração aos IDs de artifacts ou runs antigos nem download cross-run nos workflows ativos examinados. Runs ativos consultados não eram produtores/consumidores desses binários. O par atual consome somente evidências da execução corrente. Main ainda tem workflow antigo que gera prévia aberta: manter desativado até implantação autorizada da versão corrigida, sem alteração da main nesta fase. Os registros de execução e evidências sanitizadas são preservados. Recomenda-se exclusão dos 17 IDs, mediante autorização e reconfirmação imediatamente antes de executar; cópias previamente baixadas não são revogadas.

## Branches

### pethersonzada/bevans-backend

| Branch | SHA | Classificação | Exclusivos | Patches não pareados | PRs abertos/mesclados | Pins |
|---|---|---|---:|---:|---|---|
| auditoria-backend-geocodificacao-rotas | 75a74705f54e59a136e6da52ee2f2fc060aa7516 | elegivel_ancestral | 0 | 0 | /79 |  |
| ci/navigation-monorepo-compat | 92917962a0623e0cc74d02580d730cb88d8de417 | PR_aberto | 0 | 0 | 139/ |  |
| corrigindo-consulta-individual-excursoes-20261122 | c7fa5372777416aa0d39c463425c6293e3a631da | squash_ou_merge_confirmado_revisar_commits | 8 | 8 | /67 |  |
| docs/authorization-qa | 6fbb2e8d23012e0b95241d1b1987e7aceb6af8b2 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /78 |  |
| estabilizacao-excursoes-api-20261116 | 2396d3cef02fc4f1d1ee0e9d3592616ba5a8bb42 | squash_ou_merge_confirmado_revisar_commits | 11 | 11 | /62 |  |
| fase2/pr-5-baseline-migrations | 75630eeb71d3fa82dddfa8371783144756570e04 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /125 |  |
| fase2/pr-6-integridade-turma | 3ed693e3d82ac4b4886b11dc0d8572c178474b88 | squash_ou_merge_confirmado_revisar_commits | 4 | 4 | /126 |  |
| fase4/frente1-rotas-publicas-excursoes | e151de35c8e2cc364d8b1ed15ceb610277f541ea | squash_ou_merge_confirmado_revisar_commits | 4 | 3 | /110 |  |
| fase4/frente2-catalogo-cursor | 3593ae68fa57556a007e1c99f7cfccea17161b93 | squash_ou_merge_confirmado_revisar_commits | 8 | 8 | /111 |  |
| fase4/frente3-rotas-privadas | ed85cd63019a38c7dbff7287e6cd52cda279e15d | squash_ou_merge_confirmado_revisar_commits | 8 | 8 | /109 |  |
| feat/directions-excursoes | 70fe29644b085d0d5a6b0940221954acddb45f31 | PR_aberto | 0 | 0 | 141/ |  |
| feat/fase8-distribuicao-privada | 89e06d18e7c2e1c0421495e75b45f5ff37819e9c | elegivel_ancestral | 0 | 0 | /144 |  |
| feat/fase8-execucoes-passageiro | 41b912768b18e9382c829f7397a958a1ee76e5ef | preservar por cautela de recuperação/pin entre repositórios | 0 | 0 | /147 |  |
| feat/fase8-integridade-transferencia | 7e01d109061daaa0011084fbda7d88d9325eaf14 | preservar por cautela de recuperação/pin entre repositórios | 0 | 0 | /148 |  |
| feat/fase8-progresso-excursoes | 3c5f8356b9f37d0aa7bb64b5c2db2ac20ff5da48 | elegivel_ancestral | 0 | 0 | /145 |  |
| feat/fase8-retencao-privada | c845f67ec27f28cd100e408ba6cb366b4ec768e3 | preservar por cautela de recuperação/pin entre repositórios | 0 | 0 | /146 |  |
| feat/filtro-gps-servidor | 98461ffb1d36567e52966f2898377d641525546f | squash_ou_merge_confirmado_revisar_commits | 6 | 6 | /91 |  |
| feat/gateway-mapbox | 661da647bb4d9a14ea5e687901cd50c69ebe2190 | squash_ou_merge_confirmado_revisar_commits | 23 | 23 | /94 |  |
| feat/insercao-logistica-ativa | 44b933d4118048a4fe24ca45bedf2094a64ad6f2 | squash_ou_merge_confirmado_revisar_commits | 6 | 6 | /93 |  |
| feat/navegacao-directions-rapido | 3225f031d09f7ec05df3d411b9a29f489ed51e47 | squash_ou_merge_confirmado_revisar_commits | 4 | 4 | /114 |  |
| feat/notificacoes-operacionais-backend | 0cafe73d8a5bcde94fe532ddfdf5fa192280e5c7 | squash_ou_merge_confirmado_revisar_commits | 24 | 24 | /96 |  |
| feat/paradas-concluidas-servidor | ebc0417767fa7856069288a722fad5104f730103 | exclusivos_ou_abandono_nao_comprovado | 1 | 1 | / |  |
| feat/radar-eta-operacional | 27454446c52d9ce9297352d739fa79ac602813d0 | squash_ou_merge_confirmado_revisar_commits | 17 | 17 | /95 |  |
| feat/reserva-operacional-atualizacao | 4f67d56ee83b8a23b188fc2bc74327d4bda57775 | PR_aberto | 0 | 0 | 140/ |  |
| feat/telemetria-viagem | 9c2db1bc2f312d1b9d0a19029d6803d6de593d6e | squash_ou_merge_confirmado_revisar_commits | 21 | 21 | /92 |  |
| feat/timeout-viagem-abandonada | a2b7c62aeba08412048f8836ceefcb7b7f22e611 | squash_ou_merge_confirmado_revisar_commits | 2 | 2 | /113 |  |
| fix/ci-migracoes-22 | 8a7a8ea72b23f15fa06d8ab3f2118a09af09f3ae | elegivel_ancestral | 0 | 0 | /65 |  |
| fix/directions-limite-seguidores | 1468021ae6151b61196f1e8589d28559db2362a5 | squash_ou_merge_confirmado_revisar_commits | 2 | 2 | /119 |  |
| fix/directions-saturacao | 61f4617e33f6546e1e31b3d7e3b9db91a86684ce | squash_ou_merge_confirmado_revisar_commits | 3 | 3 | /117 |  |
| fix/estabilizacao-backend-demo | 5678e6c7566dcce20f65bab695756d7d94660c13 | PR_aberto | 7 | 7 | 72/ |  |
| fix/fase2-dependencias-maven | c44f96377ca7a3bb3c62813a11fbd6c1b2e902cb | PR_aberto | 0 | 0 | 103/ |  |
| fix/fase2-limite-identidade | 32e8363ad846826fb130aac7c45220ef2053bc16 | squash_ou_merge_confirmado_revisar_commits | 8 | 8 | /102 |  |
| fix/fase2-pr8-gps-excursoes | ffac4efc629217d5d589a4865cd079879b8c392c | squash_ou_merge_confirmado_revisar_commits | 2 | 2 | /127 |  |
| fix/fase2-snapshot-conflitos | b92c715d02608447c9b08798819d1ee0e5119354 | squash_ou_merge_confirmado_revisar_commits | 8 | 8 | /101 |  |
| fix/fase3-fixtures-gitguardian | 17b5fa86af80fe8bcddc9de7e258481be958bea1 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /104 |  |
| fix/fase3-paradas-servidor | 4f51d0c965cf9a51ca4cf02d71502ddab213d5ea | squash_ou_merge_confirmado_revisar_commits | 6 | 6 | /105 |  |
| fix/fase4-notificacoes-publicas | 1ab6ff8c9bdb42a990a838ea917399583ccce216 | PR_aberto | 1 | 1 | 108/ |  |
| fix/fase4-privacidade-radar-publico | 075b0e71bb4294e863ab924cc2cdc2cbe685ed18 | squash_ou_merge_confirmado_revisar_commits | 2 | 2 | /107 |  |
| fix/fase8-spring-boot4-compat | f208bb2b4f6dac89c7ad037c71c05d41312cfa3a | PR_aberto | 0 | 0 | 143/ |  |
| fix/firebase-autorizacao-isolamento | da286766be8d605b9ccbda0917100a35dec70c18 | exclusivos_ou_abandono_nao_comprovado | 16 | 16 | / |  |
| fix/limite-mapbox-100 | b66921665a49de1238e94201dea2a545e120452c | squash_ou_merge_confirmado_revisar_commits | 9 | 9 | /99 |  |
| fix/limpeza-notificacoes | d70830f70812246f5521bee6e45660d85edcadad | exclusivos_ou_abandono_nao_comprovado | 2 | 2 | / |  |
| fix/nav-lease-distribuido-audit | 20c53c885896ce9191f5329ef1f4d535d48c5eda | exclusivos_ou_abandono_nao_comprovado | 4 | 4 | / |  |
| fix/nav-origem-efetiva-cache-audit | d36a56d1511617d3f5cbabd45df290b9d20e7c18 | exclusivos_ou_abandono_nao_comprovado | 1 | 1 | / |  |
| fix/nav-reserva-capacidade-audit | 9c20e6a1ba27807fe1d314dbc82d970be1535627 | exclusivos_ou_abandono_nao_comprovado | 3 | 3 | / |  |
| fix/nav-validacao-cruzada-audit | 7e866e5370356d1ba0c3e531f95a90a974e9b336 | exclusivos_ou_abandono_nao_comprovado | 7 | 7 | / |  |
| fix/nav-validacao-provedor-audit | 9a9cb79fc9baa1c54914c0f131ca8ef39f1879eb | exclusivos_ou_abandono_nao_comprovado | 8 | 8 | / |  |
| fix/orcamento-navegacao | 677d820df5377248209fe39497cd24844db3cbd9 | squash_ou_merge_confirmado_revisar_commits | 4 | 4 | /98 |  |
| fix/pr10-operational-concurrency | b84fe7cdf1de8691c54d245fa0a6a6d68fbc021e | squash_ou_merge_confirmado_revisar_commits | 2 | 2 | /128 |  |
| fix/remove-redis-obsoleto | e4c4c19cb86e6f6a96fbba69a5e0ac5b0dad2cc2 | elegivel_ancestral | 0 | 0 | /74 |  |
| fix/rota-sem-bloqueio-velocidade | 1e4880691783fa351847379128944168ace91c30 | squash_ou_merge_confirmado_revisar_commits | 9 | 9 | /100 |  |
| integracao/fase8-backend | df302caa3ce9a5ba4de3bdc9922658a200566b11 | ativa | 0 | 0 | 150,142/ |  |
| integracao/navegacao-notificacoes | 8093fe4d7513087f01ac5be65e6c0fd1dd373fec | recuperacao_ou_rastreabilidade | 13 | 12 | /134 |  |
| integracao/validacao-geometria-directions | eaeaf11cb3f3e9b4c58ebec34de1d1e28858282e | recuperacao_ou_rastreabilidade | 0 | 0 | /135 |  |
| limpeza/fase8-imports-backend | ddc9bc106a8fb7f386ee299a2e87987ce23cd5fa | elegivel_ancestral | 0 | 0 | /149 |  |
| main | 69ecc7d7acf7f79beaa1e398d31a5d3325171c58 | ativa | 0 | 0 | 143,142,141,140,139,121,108,103,72/ | .github/workflows/backend-tests.yml |
| matriz-permissoes-rotas-privadas | b4d8fea53a387f1195c905c87f541280559464e6 | referenciada | 7 | 7 | /120 | .github/workflows/diagnostico-matriz.yml |
| melhoria/conclusao-transacional-paradas | 430a18af1ec273ead7c57307c6e053824e351edd | elegivel_ancestral | 0 | 0 | /136 |  |
| melhoria/presenca-viagem-ativa | 75fb53e7b77c205eb9c45d2a91fd2f473b89846d | squash_ou_merge_confirmado_revisar_commits | 3 | 3 | /85 |  |
| melhoria/refinamento-volta-privada | dc77e042479f3a7828f21a83853f8517da4c1a91 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /84 |  |
| melhoria/revogacao-presenca-ativa | e30f9a67efed72812a09998527dbf59b8656cfad | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /86 |  |
| melhorias/autenticacao-e-cors | 9e01539471abc3408d12ec9f69122c23d776d353 | elegivel_ancestral | 0 | 0 | /137 |  |
| melhorias/localizacao-notificacao | dffb9f103c124770703e806406a2fab0b5f9f7af | elegivel_ancestral | 0 | 0 | /138 |  |
| operacao/validar-limpeza-notificacoes | 8d6ed932477c2f4e78c9e883b270f2e0547d1ada | exclusivos_ou_abandono_nao_comprovado | 1 | 1 | / |  |
| ordem-operacional-viagens | 6bbc194af3593b3f43ead8570eaeeb546d860fc2 | elegivel_ancestral | 0 | 0 | /80 |  |
| preparando-backend-homologacao-railway-20261123 | 01c8374dd83351579a97c57acb1bf5106582b293 | squash_ou_merge_confirmado_revisar_commits | 8 | 8 | /70 |  |
| prova-matriz-mapeamento | 8c3fcca4b1df268c1c5815bba248073270d4f97d | exclusivos_ou_abandono_nao_comprovado | 7 | 7 | / |  |
| prova-matriz-mapeamentos-120 | e27da1a61d36f993075b8683c4c674bfe12efb86 | PR_aberto | 7 | 7 | 121/ |  |
| prova-matriz-status-200 | 0c62d00daaf4c1a667e1496482d7c05a8b78d6a1 | exclusivos_ou_abandono_nao_comprovado | 7 | 7 | / |  |
| prova-matriz-status-500 | 6f5868e54f31e5a0ab2e3d593cf1fbbdab93d4f5 | exclusivos_ou_abandono_nao_comprovado | 7 | 7 | / |  |
| registrando-evidencias-postgresql-descartavel-20261123 | fd0facdf2b39b833fa5ae9fdf46342053ed7b08c | squash_ou_merge_confirmado_revisar_commits | 6 | 6 | /71 |  |
| revisao/auditoria-tecnica | 88a96f31559ea9e81e32c2719772bf4c66feaf07 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /81 |  |
| revisao/expiracao-idempotencia | 968553de217eac905064733c39e4ab064062311a | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /83 |  |
| revisao/validacao-privacidade | 396e3f56571e1e40594b455af7cd1792aad84cf6 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /82 |  |
| test/mutacao-prazo-seguidor-directions | ca6eefb6e91e9c69ebf859efe0c23c3cd55788c3 | exclusivos_ou_abandono_nao_comprovado | 4 | 4 | / |  |
| tmp/mutacao-single-flight | 2c2b8481d13395c6db2b61f084a465b012eefdb0 | exclusivos_ou_abandono_nao_comprovado | 5 | 5 | / |  |
| validacao/fase8-recuperacao-transporte | 649e592786e2760c655d2dc78b599188b250dde0 | PR_aberto | 1 | 1 | 150/ |  |
| validacao/integracao-20261208 | 40d044891a0bb1a02ceaa11fe22c359c6a6a99f4 | recuperacao_ou_rastreabilidade | 4 | 4 | / |  |
| validacao/integracao-revisao-produto | 9824dd69cf4cfd7110d875267f76288257d18837 | recuperacao_ou_rastreabilidade | 1 | 1 | / |  |

Recomendação conservadora, condicionada a reconferir HEAD, PRs abertos, referências cruzadas e autorização: 10 branches ancestrais sem commits exclusivos na integração e sem consumidores detectados no mesmo repositório:
- `auditoria-backend-geocodificacao-rotas`
- `feat/fase8-distribuicao-privada`
- `feat/fase8-progresso-excursoes`
- `fix/ci-migracoes-22`
- `fix/remove-redis-obsoleto`
- `limpeza/fase8-imports-backend`
- `melhoria/conclusao-transacional-paradas`
- `melhorias/autenticacao-e-cors`
- `melhorias/localizacao-notificacao`
- `ordem-operacional-viagens`

### Caches
- 12131244911: refs/pull/150/merge — preservar/confirmar.
- 12121943383: refs/pull/142/merge — preservar/confirmar.
- 12130157686: refs/pull/149/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12129052757: refs/pull/148/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12124148830: refs/pull/147/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123908589: refs/pull/146/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122813469: refs/pull/144/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122011230: refs/pull/145/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 11622231982: refs/heads/main — preservar/confirmar.
- 12121406697: refs/pull/143/merge — preservar/confirmar.
- 12121202429: refs/pull/143/merge — preservar/confirmar.
- 12120716370: refs/pull/103/merge — preservar/confirmar.
- 12120314666: refs/pull/103/merge — preservar/confirmar.
- 11621748493: refs/pull/110/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 11466563065: refs/heads/main — preservar/confirmar.
- 11608882824: refs/pull/103/merge — preservar/confirmar.

### Workflows
- 416130187: .github/workflows/backend-tests.yml, active, vigente. Preservar registros dos runs.
- 443184490: .github/workflows/diagnostico-matriz.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 444940491: .github/workflows/disparo-validacao-notificacoes.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 444772772: .github/workflows/navigation-cross-repository.yml, active, vigente. Preservar registros dos runs.
- 449917189: .github/workflows/validacao-revisao-produto.yml, active, historico_preservar_runs. Preservar registros dos runs.

### pethersonzada/bevans-frontend

| Branch | SHA | Classificação | Exclusivos | Patches não pareados | PRs abertos/mesclados | Pins |
|---|---|---|---:|---:|---|---|
| audit/fase2-inventario | ab5c954bde00bba5d5ef87cb4eeffbdb2877a9f0 | exclusivos_ou_abandono_nao_comprovado | 1 | 1 | / |  |
| auditoria-frontend-geocodificacao-navegacao | 48f6a17e617e19daeabe4a96af05f2c4f2b5d1b2 | elegivel_ancestral | 0 | 0 | /64 |  |
| auditoria/fase8-historico-apks | 4f301554ca31c689857fba4493e6fccd935c4d85 | elegivel_ancestral | 0 | 0 | /172 |  |
| auditoria/fase8-validacao-cumulativa | 8d41e68a1be0025854700a24bf0ced8795808b5f | elegivel_ancestral | 0 | 0 | /174 |  |
| bancada-gps-degradado | bc3654ed4b8ddf980ee57fc0644d20f489234f7d | referenciada | 2 | 2 | /123 | apps/mobile/scripts/auditar-operacao-gps.cjs, apps/mobile/scripts/medir-gps-degradado.cjs, apps/mobile/tests/gps-degradado.cjs |
| bancada-gps-rota-privada | 9beb6e0a6f3e94e83ddc634920a0676c0a97e680 | squash_ou_merge_confirmado_revisar_commits | 4 | 4 | /115 |  |
| correcao/controle-e-origem | a166cb1d2543b86b1cfac51a9ae3d3e431e7b62e | elegivel_ancestral | 0 | 0 | / |  |
| correcao/encerrar-viagem-ativa-home | 6a4b40fd9cad44131f902ff15124910e4d2782e9 | PR_aberto | 1 | 1 | 48/ |  |
| correcao/layout-rotacao | bccd6b150cc51dcb5286cdb188581d270a2c31a4 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /78 |  |
| directions-origem-requestid-cooldown-12s | e6f0204094fb98686d6996a4b87688328791dcdc | squash_ou_merge_confirmado_revisar_commits | 2 | 2 | /116 |  |
| docs/account-switch-qa | c76600b3bf36dc9856162ae42e8c5b3735f9f245 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /63 |  |
| docs/mobile-network-qa | 90193bf874ee4530be9f59f4ae356882ddf7e36f | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /62 |  |
| estabilizacao-rotas-mobile-20261116 | 3241cdb70c55a2376c8cc28574d4f04404bcc5a9 | squash_ou_merge_confirmado_revisar_commits | 31 | 31 | /47 |  |
| experiment/nav-sdk-android-audit | 38b880e174884e03eb5fa1ed0da2b0b6e652ce43 | PR_aberto | 7 | 7 | 129/ |  |
| fase4/frente2-catalogo | 98ce703ab4c086706e8aa2ce162647ca10f918b7 | squash_ou_merge_confirmado_revisar_commits | 8 | 8 | /112 |  |
| feat/atualizacoes-seguras | e693794023cb9bdff85884e36a98b67ede767de2 | referenciada | 0 | 0 | /160 | packages/tests/release-policy.test.mjs |
| feat/fase4-busca-publica | 3b7e16de75963e1bb29d4ba07846f03a2fa404ca | exclusivos_ou_abandono_nao_comprovado | 2 | 2 | / |  |
| feat/fase5-2-progressao-operacional | 6c4e5dfd2af82ddc72f182a68d354d5a571902c9 | elegivel_ancestral | 0 | 0 | /155 |  |
| feat/fase5-janelas-navegacao | 5ae7122cd05bdc54cd5ef3c26d00d9dfee88fd15 | elegivel_ancestral | 0 | 0 | /154 |  |
| feat/fase7-historico-favoritos | 97681e9de5323bbe79f6d40eae93196644edea7a | elegivel_ancestral | 0 | 0 | /161 |  |
| feat/fase7-rotas-coleta | 3eb5f5e3a6c4c254e12535c0e00c0b1b8c1e4396 | elegivel_ancestral | 0 | 0 | /158 |  |
| feat/fase7-turmas-passageiros-enderecos | 432f25a69c7cf2b5a5c986df8bc95c714d4630e7 | elegivel_ancestral | 0 | 0 | /157 |  |
| feat/fase7-viagens-presenca | fb4a409a5a85290b77df8cc9d27fd727e75975db | elegivel_ancestral | 0 | 0 | /159 |  |
| feat/fase8-alteracao-ativa | f8a0fcaa15294506fe630a1b9e9c6c234afa0b52 | elegivel_ancestral | 0 | 0 | /164 |  |
| feat/fase8-atualizacao-privada | 00c88fbc02ff4ac743081ca65b95e96ba102fd83 | elegivel_ancestral | 0 | 0 | /167 |  |
| feat/fase8-excursoes-compartilhadas | e213f898111e7d4f6aad3797dd6e925c9bac1ab9 | elegivel_ancestral | 0 | 0 | /163 |  |
| feat/fase8-fechamento-operacional | 490a48a762eff6adf3e5181c42a5d0dd7156b203 | elegivel_ancestral | 0 | 0 | /165 |  |
| feat/fase8-notificacoes-compartilhadas | ce4e10b74d4881bd10c5a3797031db830fa9bb1d | elegivel_ancestral | 0 | 0 | /162 |  |
| feat/fase8-operacao-passageiro | a4404980a84724ea77900cbe5d05db6c9e13b1bb | referenciada | 0 | 0 | /169 | .github/workflows/audit-phase8-readonly.yml |
| feat/fase8-paridade-vinculo | 106fd2b526bfa9ef897498dd67c93d61a4746763 | elegivel_ancestral | 0 | 0 | /171 |  |
| feat/gateway-directions-web | 958e271e5e31df0cf14e4eecfa99fc2f633a11d5 | referenciada | 0 | 0 | /153 | .github/workflows/navigation-shared-ci.yml |
| feat/gateway-excursoes | 1e2a9656dca81cf0264f94e0c6247dfd8d74c956 | elegivel_ancestral | 0 | 0 | /166 |  |
| feat/imp006-servicos-compartilhados | af93720bea2c2490151ef8af7a90c35eb58fd067 | elegivel_ancestral | 0 | 0 | /156 |  |
| feat/navegacao-3d-gateway-trajeto | 0ae03a7879eb70cc884b5f595e5e342db235dfc7 | squash_ou_merge_confirmado_revisar_commits | 17 | 17 | /87 |  |
| feat/nucleo-navegacao-compartilhado | fcdbac5372cc4cff4d37c20c0c69742c65dc0750 | referenciada | 0 | 0 | /152 | .github/workflows/navigation-shared-ci.yml |
| feat/paradas-concluidas-servidor | a5cf0350f98af7be37a58d07f0dd13f21691f812 | exclusivos_ou_abandono_nao_comprovado | 1 | 1 | / |  |
| feat/radar-sse-notificacoes-onboarding | 765acb92eaf5fc50ce806a247d2df38d41ff0783 | squash_ou_merge_confirmado_revisar_commits | 20 | 20 | /88 |  |
| filtro-gps-privado | 890879088281b638bc783e74c26a8e390c1f99dc | squash_ou_merge_confirmado_revisar_commits | 2 | 2 | /119 |  |
| fix/auditoria-preview-campo | d1d544f6bcdd940e3a7a695b983a8cf8259aedd2 | squash_ou_merge_confirmado_revisar_commits | 10 | 10 | /98 |  |
| fix/auditoria-revisao-cache | 2b6cf84aac5b1ec65cd24d2523f3e48e43754f38 | squash_ou_merge_confirmado_revisar_commits | 2 | 2 | /105 |  |
| fix/auditoria-trechos-longos | fe0019c87c5e58fb795b6d607582b56c82123a3f | squash_ou_merge_confirmado_revisar_commits | 6 | 6 | /104 |  |
| fix/cabecalho-entrar-turma | 7c68039f274c9319d34e4fd696decd2d78d9cba3 | elegivel_ancestral | 0 | 0 | /72 |  |
| fix/camera-ancora-fisica-persistente | cc2df0ea1c8744c9d6297f91f8087829bea4a54b | squash_ou_merge_confirmado_revisar_commits | 6 | 6 | /96 |  |
| fix/controle-viagem-visual | 89964ef21794d8b3ce1330fd46a27854b7d28e60 | elegivel_ancestral | 0 | 0 | /67 |  |
| fix/enquadramento-visao-geral | 49628a7b7b257146c4097f8ba041c8ec471b5d7f | squash_ou_merge_confirmado_revisar_commits | 4 | 4 | /90 |  |
| fix/fase2-pr7-recursos-indisponiveis | dcfe7e405f9ff8ccb705bf2019c6e05d15868c80 | squash_ou_merge_confirmado_revisar_commits | 8 | 8 | /121 |  |
| fix/fase2-snapshot-atomico | 58bbc58ff526ffba08564a0cbc75edcebf96c5e7 | squash_ou_merge_confirmado_revisar_commits | 5 | 5 | /106 |  |
| fix/fase3-dependencias-npm | 12ddc5d60a46a6d45002af57381d641de42a0648 | squash_ou_merge_confirmado_revisar_commits | 12 | 12 | /107 |  |
| fix/fase3-gps-android | bcb2627897b2f3546489f5ac6193d3dcbbf7a0e1 | squash_ou_merge_confirmado_revisar_commits | 28 | 28 | /110 |  |
| fix/fase3-gps-segundo-plano | 4a1cf67e99f88d1d47b5b2cf4e2f0675a859d9a2 | exclusivos_ou_abandono_nao_comprovado | 3 | 3 | / |  |
| fix/fase3-paradas-servidor | 9a5c7fc099da695938ac2dd4f323c7e53e89aa1c | squash_ou_merge_confirmado_revisar_commits | 5 | 5 | /108 |  |
| fix/fase8-ci-cumulativo | 8ee2bc0d32c0e9cd6572e621d046d23bdce21e67 | elegivel_ancestral | 0 | 0 | /168 |  |
| fix/fase8-previas-sem-apk-publico | 51582286256130bf4e13333ea93dad021d3de6df | elegivel_ancestral | 0 | 0 | /173 |  |
| fix/gps-camera-visao-proxima | 39a1a02884ecade816edb855093b7ce981320651 | squash_ou_merge_confirmado_revisar_commits | 6 | 6 | /91 |  |
| fix/home-passageiro-radar | c4a927eb58e0f8cc4a856eea67ac66c2e8f9a1cd | elegivel_ancestral | 0 | 0 | /69 |  |
| fix/lembretes-horario-direto | 2d5a59aac0dd375e802fe68ccc064b810f751bd4 | squash_ou_merge_confirmado_revisar_commits | 3 | 3 | /99 |  |
| fix/lembretes-seletor-horario | 9f00eb267145d37fa3f5b4148da53bc394a16a6d | squash_ou_merge_confirmado_revisar_commits | 4 | 4 | /97 |  |
| fix/nav-bearing-conservador-audit | c9889b3c32a3155e9798b83965f652163e7d50cd | exclusivos_ou_abandono_nao_comprovado | 8 | 8 | / |  |
| fix/nav-consistencia-gps-audit | 5bbe24b56055258b02d3551609748c4d381e1836 | PR_aberto | 8 | 8 | 131/ |  |
| fix/nav-episodio-recuperacao-integrada | 692452ecd37e42bfa3bedc8ed4663dff594ea0bf | PR_aberto | 6 | 6 | 130/ |  |
| fix/nav-janela-replay-audit | 923cb924b7c049d134136292e9b5c4ec089b2b7b | PR_aberto | 10 | 10 | 132/ |  |
| fix/nav-recuperacao-transito-lento-audit | 9f9ed1f41f9da8632d789ac9246ca49eea493a33 | exclusivos_ou_abandono_nao_comprovado | 7 | 7 | / |  |
| fix/nav-resposta-sem-fix-audit | adc869499a8f2f2f071ecdb77e18791fff52c2bd | exclusivos_ou_abandono_nao_comprovado | 10 | 10 | / |  |
| fix/nav-retentativas-identidade-audit | 8a25a0d67a60f7c1d0009a207993f0b2cbe03804 | squash_ou_merge_confirmado_revisar_commits | 12 | 12 | /137 |  |
| fix/nav-retentativas-origem-audit | f0ba4419287bcff06ca24f89f1cf17e3cf36ffb8 | exclusivos_ou_abandono_nao_comprovado | 4 | 4 | / |  |
| fix/nav-soak-historico-audit | c9f01373c13e7a1f7d2198389a4039ec9e19a63a | PR_aberto | 13 | 13 | 133/ |  |
| fix/nav-watchdog-orientacao-audit | 1776185eb955568c7fdd8feed66b13d19f5e99b0 | exclusivos_ou_abandono_nao_comprovado | 3 | 3 | / |  |
| fix/navegacao-gps-controle-inline | 04579b1ff39f97e5e0a63e769d599e452619b82f | elegivel_ancestral | 0 | 0 | /66 |  |
| fix/navegacao-ida-volta-modalidades-20261116 | 578976040522ffd365ae784810bca979f6c973f6 | exclusivos_ou_abandono_nao_comprovado | 2 | 2 | / |  |
| fix/orcamento-navegacao | 892087136fd0901102722ae95d1f2c156e4adb56 | squash_ou_merge_confirmado_revisar_commits | 9 | 9 | /102 |  |
| fix/polimento-camera-lembretes-home | 730ce7650dbab766397a1921eb7809f75cbae4bd | squash_ou_merge_confirmado_revisar_commits | 10 | 10 | /89 |  |
| fix/pr9-firebase-auth-resilience | cf826a37596a1e83c42200dd1502e25a2e47f3fc | squash_ou_merge_confirmado_revisar_commits | 3 | 3 | /122 |  |
| fix/presenca-ativa-botao-direto | 44fcec54854dca79b45ef623b79c971017d53b73 | PR_aberto | 1 | 1 | 80/ |  |
| fix/presenca-hoje-visual | 966aa6f8e7b9af9d9a569e94013d00837708a694 | elegivel_ancestral | 0 | 0 | /70 |  |
| fix/preview-diagnostico-gradle | f50b8fb8558bc4901fceafb0cf5e89ad20c1c636 | squash_ou_merge_confirmado_revisar_commits | 3 | 3 | /101 |  |
| fix/radar-zoom-tela-cheia | cf3fc6fcde050994bac642d7c150473dc774a4e3 | elegivel_ancestral | 0 | 0 | /71 |  |
| fix/recalcular-trajeto-flutuante | 90bc42d4b418028fbe5f4b9a766f3d493c013be8 | squash_ou_merge_confirmado_revisar_commits | 4 | 4 | /100 |  |
| fix/recuperacao-navegacao-campo | 5cb0370762449a3b4d6c751da13760bc3e6593ea | preservar por cautela de recuperação/pin entre repositórios | 0 | 0 | /125 |  |
| fix/recuperacao-navegacao-respostas-obsoletas | 4c0902229300b9453a4473b7928836792f5dec47 | exclusivos_ou_abandono_nao_comprovado | 1 | 1 | / |  |
| fix/remover-atalho-ordem-mapa | 86a129baa590b9739b008174780d5e3eb5543041 | elegivel_ancestral | 0 | 0 | /68 |  |
| fix/rota-sem-bloqueio-velocidade | 5e91f09a9497ab77ad6ec4c80d7bf57983b0c302 | squash_ou_merge_confirmado_revisar_commits | 4 | 4 | /103 |  |
| integracao/monorepo-frontend | 701aa6cc8c9dc58d561ddcd6ad60a7bdaf6cf975 | ativa | 0 | 0 | 175,151/ |  |
| integracao/navegacao-completa | 50a456c994654fffd58b78c314b16459bbd5d4ca | recuperacao_ou_rastreabilidade | 25 | 24 | /138 | .github/workflows/android-preview.yml |
| limpeza-metadados-imagens | 72a832a5c945bf4f04b4f58cc688c2047abc8efa | squash_ou_merge_confirmado_revisar_commits | 3 | 3 | /113 |  |
| limpeza/fase8-monorepo | 8ba926e32748acd365e33ee75ca2ec02a1c6ae6e | elegivel_ancestral | 0 | 0 | /170 |  |
| main | f2c9d002bfa05d1e08924a89c67c11fc8f1152da | ativa | 0 | 0 | 151,150,149,147,144,133,132,131,130,129,80,48/ |  |
| melhoria/aderencia-visual-trajeto | 1a0590b304bd8fad83feebadfde55d90abba870a | referenciada | 0 | 0 | /139 | .github/workflows/android-preview.yml |
| melhoria/navegacao-paisagem | 4c8b5f1b86252f3d57aa1cef1f66b72bbc550feb | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /75 |  |
| melhoria/paisagem-motorista | dee6b3903008a2669b77157fc394079c2611c423 | squash_ou_merge_confirmado_revisar_commits | 3 | 3 | /76 |  |
| melhoria/presenca-viagem-ativa | 3f9f76680089cb1cff71903cc702271f2e8e3fc7 | squash_ou_merge_confirmado_revisar_commits | 2 | 2 | /77 |  |
| melhoria/revogacao-presenca-ativa | 8fa204789990050c76f7ab9f61c9d27db7d9c559 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /79 |  |
| melhorias/alteracoes-presenca | 0fc051ae1d3530dd0d4ece12bc89150350726006 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /148 |  |
| melhorias/apk-arm64 | afb6a09316a43a04e6631d93afa962d4dfa86ebe | PR_aberto | 3 | 1 | 144/ | .github/workflows/android-preview.yml |
| melhorias/enderecos-favoritos | ce8fc124d201a02e8e116d968ce95b5d4ff8e61f | PR_aberto | 1 | 1 | 150/ |  |
| melhorias/frescor-recursos-remotos | 16829ff76520c915a0cd73f403931b58728432f3 | elegivel_ancestral | 0 | 0 | /142 |  |
| melhorias/guia-voz | 13d21856478c9fc294dce45896bb70d8e7e7ef3a | PR_aberto | 2 | 2 | 147/ |  |
| melhorias/historico-viagens-turma | 54f6e788c109d3593b71641407b3bab05bbb228e | PR_aberto | 2 | 1 | 149/ |  |
| melhorias/home-motorista-presencas | 8b0230efe1ba2f20b36d84351f02707e17b2ed81 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /145 |  |
| melhorias/localizacao-notificacao | 4ab0e44e68842ecbf8e7fb9cd0510be8e8e7b628 | elegivel_ancestral | 0 | 0 | /141 |  |
| melhorias/paginacao-central-mobile | f342545dbc80785638d88cddd965a6d086ea2bf4 | elegivel_ancestral | 0 | 0 | /140 |  |
| melhorias/presenca-frescor-passageiro | ba98573e4ba522368397f8b4e3937b388a0703c2 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /146 |  |
| melhorias/reconciliacao-presenca | a282ab4e3fe3e695a5484aae9c2b87d761074c96 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /143 |  |
| movimento-visual-continuo | 4211583bdade6ab1659f865437481b82dfd461a8 | squash_ou_merge_confirmado_revisar_commits | 6 | 6 | /117 |  |
| mutacao-caBX-imagens | 9b099bfdf9b9c05afbedaea3c8241c95e1211de2 | exclusivos_ou_abandono_nao_comprovado | 4 | 4 | / |  |
| operacao/gerar-apk-5bdcf69 | 5d4d9024335ec78e83c77062d488b2c388eec7ab | exclusivos_ou_abandono_nao_comprovado | 1 | 1 | / |  |
| operacao/validar-apk-pip-73294f0 | e22e95f3095409d0be25ebe90efef042ceea640c | exclusivos_ou_abandono_nao_comprovado | 1 | 1 | / |  |
| ordem-operacional-navegacao | 384767639160824bd6b59a3f3cf23894565c8e0e | elegivel_ancestral | 0 | 0 | /65 |  |
| projecao-visual-gps-degradado | 02db25842ae474c13f854bd65b289a448046b7db | squash_ou_merge_confirmado_revisar_commits | 3 | 3 | /124 |  |
| recalculo-imediato-rota-privada | 6a424c7c8e0fe7e9c8e3fa6c92cff2a403a0b973 | squash_ou_merge_confirmado_revisar_commits | 4 | 4 | /120 |  |
| revisao-backups | 0e6c188af763b0920c6da05342cb0ab76ed5aa42 | preservar por cautela de recuperação/pin entre repositórios | 0 | 0 | / |  |
| revisao-portfolio | 3b967f712cc65eb64c18da64ae1e6d459c19c874 | referenciada | 1 | 1 | / | apps/web/vercel.json |
| revisao/auditoria-tecnica | 19a7ffe39ebd67c0229f3c161dabb84df0e95bc0 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /73 |  |
| revisao/testes-gps-persistencia | b6262d7eea86559ec1248cecf7ee26f0c1fb7908 | squash_ou_merge_confirmado_revisar_commits | 1 | 0 | /74 |  |
| rumo-visual-estavel | 22b2acf62755ef13f8835ff69d69c396d9b9646c | squash_ou_merge_confirmado_revisar_commits | 3 | 3 | /118 |  |
| validacao/fase8-paridade-recursos | 0eb3deaf7070d1e6ce54f83c3138639e0e1069dc | PR_aberto | 1 | 1 | 175/ |  |

Recomendação conservadora, condicionada a reconferir HEAD, PRs abertos, referências cruzadas e autorização: 32 branches ancestrais sem commits exclusivos na integração e sem consumidores detectados no mesmo repositório:
- `auditoria-frontend-geocodificacao-navegacao`
- `auditoria/fase8-historico-apks`
- `auditoria/fase8-validacao-cumulativa`
- `correcao/controle-e-origem`
- `feat/fase5-2-progressao-operacional`
- `feat/fase5-janelas-navegacao`
- `feat/fase7-historico-favoritos`
- `feat/fase7-rotas-coleta`
- `feat/fase7-turmas-passageiros-enderecos`
- `feat/fase7-viagens-presenca`
- `feat/fase8-alteracao-ativa`
- `feat/fase8-atualizacao-privada`
- `feat/fase8-excursoes-compartilhadas`
- `feat/fase8-fechamento-operacional`
- `feat/fase8-notificacoes-compartilhadas`
- `feat/fase8-paridade-vinculo`
- `feat/gateway-excursoes`
- `feat/imp006-servicos-compartilhados`
- `fix/cabecalho-entrar-turma`
- `fix/controle-viagem-visual`
- `fix/fase8-ci-cumulativo`
- `fix/fase8-previas-sem-apk-publico`
- `fix/home-passageiro-radar`
- `fix/navegacao-gps-controle-inline`
- `fix/presenca-hoje-visual`
- `fix/radar-zoom-tela-cheia`
- `fix/remover-atalho-ordem-mapa`
- `limpeza/fase8-monorepo`
- `melhorias/frescor-recursos-remotos`
- `melhorias/localizacao-notificacao`
- `melhorias/paginacao-central-mobile`
- `ordem-operacional-navegacao`

### Caches
- 12063110668: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12131171444: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12131236342: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12131236082: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12131236070: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12131194879: refs/pull/151/merge — preservar/confirmar.
- 12131193654: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12131190521: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12131188227: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12131188102: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116467643: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116698436: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12130033665: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12120162725: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12130033680: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12130034276: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129927003: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116725161: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12120106509: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116725876: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129927077: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116731134: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116725176: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12070954760: refs/pull/151/merge — preservar/confirmar.
- 12129929439: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12130240461: refs/pull/174/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12130239683: refs/pull/174/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12130239411: refs/pull/174/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12130181280: refs/pull/174/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12130180215: refs/pull/174/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12130177329: refs/pull/174/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12130174833: refs/pull/174/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12130174710: refs/pull/174/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12129973795: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129972955: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129972899: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129897577: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129895431: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129895346: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 11935426207: refs/heads/main — preservar/confirmar.
- 12129510343: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129510408: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129511854: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129566374: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129566383: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129567083: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129244736: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129244663: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129248505: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129320658: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129320655: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12129321455: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123824786: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123824727: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123827129: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123932675: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123932682: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123933526: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123457285: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123457191: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123459512: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123528591: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123528582: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123529409: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12123609447: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123608640: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123608623: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123551618: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123550223: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123550169: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123072500: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123072411: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123074642: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123169534: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123169503: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12123170727: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12120103782: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12120103891: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12120110493: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12120162145: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12120162173: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12120163987: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12122658469: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122658878: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122659384: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122636222: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122636115: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122639098: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122258564: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122258461: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122261053: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122334291: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122334314: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12122335321: refs/pull/167/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12116725729: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116728898: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116725823: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116734814: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116698087: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116697484: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116697476: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116700876: refs/heads/integracao/monorepo-frontend — preservar/confirmar.
- 12116371080: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12116367987: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12116367624: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12116367241: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12116367236: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12116264443: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12116258979: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12116257404: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12116257435: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115857110: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115857036: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115856966: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115863022: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115856612: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115859588: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115856622: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115867262: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115572352: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115873285: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115873289: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115873248: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12115874390: refs/pull/160/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12075539040: refs/pull/154/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 12073196147: refs/pull/153/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 11920718677: refs/pull/139/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 11609938058: refs/heads/main — preservar/confirmar.
- 11609862796: refs/pull/110/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 11608919088: refs/heads/main — preservar/confirmar.
- 11608866455: refs/pull/107/merge — deixar expirar naturalmente; exclusão manual somente se autorizada e necessário espaço.
- 11466716156: refs/heads/main — preservar/confirmar.

### Workflows
- 452656962: .github/workflows/android-arm64-experimental.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 435815956: .github/workflows/android-preview.yml, active, vigente. Preservar registros dos runs.
- 452663698: .github/workflows/android-release-pair.yml, active, vigente. Preservar registros dos runs.
- 452850279: .github/workflows/assistente-publico.yml, active, vigente. Preservar registros dos runs.
- 454270241: .github/workflows/audit-phase8-readonly.yml, active, vigente. Preservar registros dos runs.
- 441576028: .github/workflows/auditoria-fase2.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 444939358: .github/workflows/disparo-apk-5bdcf69.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 445432920: .github/workflows/disparo-apk-candidato-pip.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 454268935: .github/workflows/excursion-passenger-contract.yml, active, vigente. Preservar registros dos runs.
- 454278528: .github/workflows/fase8-auditoria-codigo.yml, active, vigente. Preservar registros dos runs.
- 454307546: .github/workflows/fase8-recursos-remotos.yml, active, candidato ativo. Preservar registros dos runs.
- 419689672: .github/workflows/frontend.yml, active, vigente. Preservar registros dos runs.
- 452654279: .github/workflows/monorepo-import.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 444752538: .github/workflows/nav-sdk-lab.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 452656959: .github/workflows/navigation-contract-integration.yml, active, vigente. Preservar registros dos runs.
- 452893287: .github/workflows/navigation-shared-ci.yml, active, vigente. Preservar registros dos runs.
- 441604932: .github/workflows/preparar-gps-fase3.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 441584850: .github/workflows/preparar-lock-fase3.yml, active, historico_preservar_runs. Preservar registros dos runs.
- 452656961: .github/workflows/shared-contracts.yml, active, vigente. Preservar registros dos runs.
- 453763128: .github/workflows/update-native-validation.yml, active, vigente. Preservar registros dos runs.
- 453694376: .github/workflows/update-release-dry-run.yml, active, vigente. Preservar registros dos runs.
- 453899942: .github/workflows/update-reservation-contract.yml, active, vigente. Preservar registros dos runs.
- 452656960: .github/workflows/web-browser.yml, active, vigente. Preservar registros dos runs.
- 452656958: .github/workflows/web-quality.yml, active, vigente. Preservar registros dos runs.

Não recomendar exclusão de registros de workflow. Os 81 branches com squash/merge confirmado mas commits exclusivos são preservados para rastreabilidade; os 28 com trabalho exclusivo ou abandono não comprovado permanecem preservados. Para branches ancestrais, commits continuam acessíveis pela integração; antes de exclusão, reconfirmar cruzamento de referências, inclusive documentação, e nenhum novo PR. Nenhum recurso foi excluído.


## Conferência cruzada após integração
Workflows principais das mains e integrações finais examinados novamente por nome e SHA dos candidatos ancestrais. Frontend referencia os SHAs 7e01d109061daaa0011084fbda7d88d9325eaf14 e 41b912768b18e9382c829f7397a958a1ee76e5ef; branches feat/fase8-integridade-transferencia e feat/fase8-execucoes-passageiro já estão fora da lista proposta. Não detectados pins cruzados adicionais nos workflows examinados. Backend workflows/resolver não referenciam candidatos frontend por nome/SHA. Não equivale à prova de inexistência de consumidores externos ou futuras referências; a lista conservadora de 42 branches permanece proposta, não autorização. O workflow fase8-recursos-remotos.yml foi integrado pelo #175 e agora é vigente. Não incluir automaticamente branches de validação recém-mescladas na lista.
