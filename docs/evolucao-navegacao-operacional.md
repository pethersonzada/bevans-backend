# Evolução da navegação operacional

Base `e8a41da`. A geocodificação e o orçamento da Matrix seguem o [contrato anterior](auditoria-backend.md).

## Contrato e ordem

- `GET /operacoes/planejamento/{turma}/{sentido}/ordem` retorna a ordem antes da partida. Use `rotaPublicaId` só em publicação flexível.
- `GET /operacoes/VIAGEM/{ref}/ordem` retorna a ordem vigente, status, bloqueio de movimento, chaves estáveis e sugestão original restrita às paradas elegíveis.
- Os mesmos caminhos aceitam PUT com `{ "versao": "...", "chaves": ["ORIGEM", "...", "DESTINO"], "acao": "SALVAR" }`. O servidor responde 204. `PREFERIDA` salva também para uso futuro. Na prévia, `AUTOMATICA` desativa a preferência sem excluí-la e `USAR_PREFERIDA` reativa. A resposta de GET informa se há preferência salva.
- Se o elenco do dia mudar após salvar, a partida exige uma nova revisão. O editor abre com os pontos atuais para confirmar ou voltar ao automático. O rascunho expira com o dia operacional. Rascunhos antigos do mesmo escopo são removidos na próxima edição. A preferência é por turma, sentido e modalidade, com publicação própria para rota pública.
- A sugestão dentro do editor pré-partida é geodésica, identificada no cliente. Aceitar a sugestão fixa a sequência exibida. Partida automática mantém a política anterior, incluindo Matrix quando habilitada. Partidas com rascunho confirmado ou preferência ativa evitam nova Matrix. Novos passageiros ocupam a posição de menor incremento geodésico sem alterar a ordem relativa dos conhecidos presentes.
- O snapshot original fica guardado. A revisão ativa atualiza a ordem efetiva JSON e os índices dos registros na mesma transação e sob o mesmo lock de turma de embarques e desembarques. `GET /operacoes/VIAGEM/{ref}` expõe `ordemRevisao`; as rotas de snapshot e da posição do passageiro mantêm seus demais campos.
- Um token de edição vencido, mudança de elenco no rascunho, parada repetida, extremo alterado ou movimento recente confiável produz 409. A validação inclui a identidade Firebase do motorista dono. O GPS só bloqueia se recebido e recente, com precisão até 35 m e velocidade informada de pelo menos 1,7 m/s. Ausência de fix utilizável não é prova de repouso.
- Edição disponível para porta a porta privado e rota pública flexível. Publicações fixas, privada com paradas definidas e excursões mantêm o fluxo padrão. No ativo, pontos vazios, mistos e estados resolvidos protegem o prefixo. Na VOLTA privada, destinos de embarcados continuam obrigatórios e podem ser reordenados no sufixo. O destino operacional continua obrigatório.

## Ativação futura

Aplicar `docs/migrations/027-ordem-operacional.sql` antes de instalar o JAR e conferir privilégio da role em `ordens_roteiro`. Nenhuma migração da VM, alteração de configuração ou implantação foi executada. Preferências guardam identificadores próprios do BeVans. Nenhum dado Mapbox é armazenado pelo editor. O backend continua usando o contador da 026 e o teto configurado.

A cobertura inclui partida manual com Matrix habilitada sem chamada externa, reordenação da VOLTA, atualização dos índices e do snapshot, passageiro sem permissão, bloqueio em movimento, concorrência e reinserção de novos passageiros. As verificações usam PostgreSQL descartável e fixtures sintéticas.
