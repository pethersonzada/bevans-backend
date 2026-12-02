# Auditoria do backend BeVans

Base auditada: `12e89b0`. Java 21, Spring Boot 3.3.0, PostgreSQL e OR-Tools.

## Diagnóstico

- `GeocodingService` consultava o Nominatim público sem prazo explícito. A injeção em `TurmaService` estava ociosa. A geocodificação Mapbox paga era chamada pelo aplicativo. O backend valida e preserva as coordenadas já cadastradas.
- Com Matrix desativada por padrão, o porta a porta minimizava Haversine. Com Matrix ativa, o otimizador de prévia usava custos de duração direcionais, enquanto o snapshot de partida usava Haversine. A Matrix já agrupava pontos de coordenadas idênticas e dividia consultas em blocos, sem contabilização persistente.
- O planejamento público por data já incluía embarques excepcionais aprovados. Ele montava sua própria lista e calculava em linha reta, assim como a partida. A prévia do catálogo usa somente as paradas cadastradas. A prévia das coletas privadas com paradas definidas podia reordená-las, embora o snapshot mantivesse a sequência cadastrada.
- Na ida privada, origem é a garagem e destino é a instituição. A volta troca os extremos. Rotas públicas e excursões com ida e volta conservam a mesma regra com os respectivos pontos operacionais.

## Geocodificação

`POST /geocoding/search` usa `Authorization: Bearer <Firebase ID token>`. O token pode corresponder a um usuário que ainda está cadastrando o perfil BeVans. A resposta usa `{ "results": [...] }` e `Cache-Control: no-store`. Cada item traz `id`, `nome`, `latitude`, `longitude`, `rua`, `numero`, `bairro`, `cidade`, `tipo` e `precisao`.

```json
{"query":"Rua de Exemplo","mode":"SUGGESTIONS","proximity":{"latitude":-8.2,"longitude":-35.7}}
```

```json
{"query":"Rua de Exemplo, 123","mode":"NUMBER","base":{"rua":"Rua de Exemplo","numero":"123","cidade":"Cidade de Exemplo"}}
```

`SUGGESTIONS` faz autocomplete no Brasil, com viés opcional arredondado a duas casas decimais. Classifica resultado de interesse como `estabelecimento` e os demais como `endereco`. Sugestões têm precisão `aproximada`. `NUMBER` envia apenas rua, número e município ao provedor. A resposta exige coordenadas válidas, correspondência dos três componentes e confiança em edifício. Retorna lista vazia quando o provedor só encontra a rua ou município. Um resultado de endereço representa precisão do dado viário informado pelo provedor. A confirmação do pin residencial segue no fluxo de cadastro.

O serviço valida tamanho, caracteres de controle, número predial, componentes e coordenadas. Aplica 15 pedidos por UID a cada janela de 30 s, quatro envios externos por segundo e quatro simultâneos por processo. Consultas idênticas em voo compartilham a mesma resposta. Erros de entrada dão 400, sem credencial válida do provedor ou falhas 401/403/5xx dão 503, e limites locais ou do provedor dão 429 com `Retry-After`. Conexão tem prazo de 2 s e a requisição, 5 s. Sem chave, o endpoint retorna 503. O serviço usa somente Geoapify, por meio de interface de provedor independente do cadastro.

Segundo as páginas oficiais de [preços](https://www.geoapify.com/pricing/), [termos](https://www.geoapify.com/terms-and-conditions/) e [geocodificação](https://apidocs.geoapify.com/docs/geocoding/forward-geocoding/), o plano Free permite uso comercial com atribuição e informa 3.000 créditos por dia. O cache em memória é opcional e limitado a 256 consultas. Habilite após confirmar licença, atribuição e regras de privacidade da instalação. O cabeçalho `X-Geocoding-Attribution` informa Geoapify e OpenStreetMap. O cliente precisa exibir a atribuição de forma visível junto ao resultado, inclusive para dados reutilizados, e respeitar eventual atribuição da fonte aplicável ao resultado. Consultas e chaves ficam fora de logs da aplicação. Os limites locais reiniciam com o processo e não contabilizam outros consumidores da conta.

A versão do aplicativo auditada ainda chama a geocodificação do Mapbox. Migrar suas duas buscas para este endpoint e mostrar a atribuição é necessário para interromper a cobrança dessa versão. A cobertura de números no Brasil deve ser verificada em homologação com endereços autorizados e inspeção visual do pin.

## Planejamento e snapshots

- Porta a porta privado e rota pública flexível usam a mesma montagem dos pontos e política de custo entre prévia operacional otimizada e partida. A prévia do catálogo público só conhece as paradas cadastradas. Na excursão, custo viário exige opção de otimizar na prévia e na partida.
- Na partida, a consulta de pontos fecha antes de despachar a Matrix. Depois, sob lock da turma ou excursão, o serviço confere novamente os pontos e participantes e grava a ordem no snapshot. Mudança entre leitura e gravação produz conflito. As prévias síncronas usam transações de leitura, ainda ocupando conexão durante a chamada externa, sem lock de escrita.
- Paradas privadas definidas, públicas fixas e excursões sem pedido de otimização mantêm a ordem operacional cadastrada. VOLTA usa seus extremos e regras de ordem. Uma linha repetida de custo para o mesmo pin preserva os passageiros distintos. Viagem legada sem snapshot mantém o caminho de recuperação local.
- O planejador registra modalidade, total de pontos, fonte `MATRIX_TEMPO` ou `HAVERSINE_DISTANCIA`, e algoritmo, com nível DEBUG em `com.bevans.service.PlanejamentoLogistico`. Quando o viário está explicitamente ativo, falha de provedor, orçamento ou bloqueio retorna 503. Rota com zero ou um intermediário tem permutação única e dispensa Matrix.
- Mantivemos o destino fixo na volta. A alternativa de terminar no último desembarque muda o significado do ponto `DESTINO`, o recálculo no cliente e a validação de encerramento. Uma evolução deve introduzir política explícita por turma/sentido, gravá-la no snapshot, tratar passageiros ausentes e validar o encerramento sem destino separado no Android e no WebApp. Cobertura existente verifica garagem como destino da volta e imutabilidade do snapshot.

## Matrix e orçamento

O contador PostgreSQL reserva cada bloco antes de enviá-lo, em transação própria. A tabela guarda data UTC do início do mês e os totais globais e por modalidade. Concorrência usa atualização atômica com limite. Erros HTTP, timeout e cancelamento preservam reservas feitas, porque o provedor pode registrar o consumo. As métricas representam elementos reservados; chamadas feitas por outros processos que não usam esta tabela ficam fora do orçamento. O limiar de alerta gera evento agregado quando cruzado.

As respostas são direcionais. A chave canônica agrupa o mesmo conjunto de pins entre pedidos simultâneos, mesmo se vierem em outra ordem, e remapeia os índices na saída. O cache sequencial desativado exige nova Matrix quando a prévia e a partida são chamadas separadamente. Habilite o TTL apenas se a conta autorizar retenção da resposta. Com cache permitido, mudanças de pontos ou expiração exigem nova consulta. Cobrança de consulta compartilhada é atribuída à modalidade que iniciou o envio.

A divisão usa até 25 coordenadas por requisição. O teto é 200 pontos em rota otimizada; há no máximo dois cálculos externos em paralelo por processo, dois blocos em voo por cálculo, e prazo de 12 s para a Matrix. Respostas 429, 401/403 e 5xx iniciam recuo. Veja [documentação da Matrix](https://docs.mapbox.com/api/navigation/matrix/) e [termos do Mapbox](https://www.mapbox.com/legal/tos). Para 13 pontos distintos, a consulta completa reserva 169 elementos. Trinta motoristas, duas consultas diárias e 22 dias equivalem a 223.080 elementos antes de cache, compartilhamento, deduplicação de pontos ou bloqueio por orçamento. A [tabela pública de preços](https://www.mapbox.com/pricing/#matrix-api) indica franquia mensal de 100 mil elementos. Confirme as condições específicas da conta.

## Otimizadores e memória

Held–Karp calcula o menor custo com extremos fixos para até 12 intermediários. Usa tabela plana de custos e predecessores com até 442.368 bytes de buffers por cálculo, cerca de 432 KiB. Uma matriz de 200×200 ocupa cerca de 313 KiB só em valores de custo. O cache Matrix, se habilitado e cheio de matrizes desse tamanho, ocupa aproximadamente 3,7 MiB nesses valores, além de cabeçalhos e chaves. Até dois solvers executam por vez. Acima de 12 intermediários, OR-Tools mantém `PATH_CHEAPEST_ARC` e `GREEDY_DESCENT` com prazo configurável e libera a solução, o modelo e o gerenciador nativos. A alocação nativa e o RSS completo da VM ainda precisam de medição sob carga real.

## Configuração e release futuro

- `APP_GEOAPIFY_API_KEY`: chave somente do servidor, ausente por padrão.
- `APP_GEOCODING_DAILY_REQUESTS`: 2.700 pedidos externos por dia UTC e por processo.
- `APP_GEOCODING_CACHE_SECONDS`: zero por padrão, até 600 segundos.
- `APP_MAPBOX_MATRIX_ENABLED`: `false` por padrão. `APP_MAPBOX_MATRIX_TOKEN`: chave de servidor exigida ao usar custos viários.
- `APP_MAPBOX_MATRIX_MONTHLY_ELEMENTS`: 90.000 elementos por mês por tabela. `APP_MAPBOX_MATRIX_ALERT_PERCENT`: alerta em 80% por padrão.
- `APP_MAPBOX_MATRIX_CACHE_SECONDS`: zero por padrão, até 300 segundos. `APP_ROUTE_SOLVER_TIMEOUT_MS`: 2.000 ms por padrão, entre 100 e 5.000 ms.

Antes de habilitar a Matrix numa instalação futura, confira o inventário de migrações, faça backup e aplique `026-orcamento-matriz.sql` com a role de migração. O número 025 fica reservado ao SQL de notificações já usado na VM e pendente de sincronização em Git. Confirme `SELECT`, `INSERT` e `UPDATE` na nova tabela pela role da aplicação. O [procedimento de permissões](preparacao-producao.md) traz o script e as variáveis. Valide em ambiente isolado antes de qualquer aprovação de release.

```bash
./mvnw clean verify
./mvnw -Ppostgres-validation verify
psql -X -v ON_ERROR_STOP=1 -f docs/migrations/026-orcamento-matriz.sql
./mvnw -DskipTests package
```

O comando `psql` usa a conexão administrativa do banco isolado configurada pelo operador. A migração é aplicada uma vez por banco. O JAR validado fica em `target/`. O [README](../README.md#migrações-e-implantação) descreve a instalação do JAR e smoke tests para uma janela autorizada. Nenhuma alteração no APK, na VM ou no banco de produção foi executada nesta auditoria.

## Arquivos e evidências

- Geocodificação: `GeocodingController`, `GeocodingService`, `ProvedorGeocodificacao`, `GeoapifyGeocodificacao`, configuração de segurança/CORS e propagação de cabeçalhos de erro. Regressões em `GeocodingServiceTest` e `GeocodingHttpTest`.
- Logística e custos: `PlanejamentoLogistico`, `OtimizadorParadas`, `MatrizViariaMapbox`, `OrcamentoMatrizViaria` e migração 026. Regressões em `OtimizadorDirecionalTest`, `MatrizViariaMapboxTest` e `OrcamentoMatrizPostgresIT`.
- Operação: `RotaService`, `ColetaPrivadaService`, `EmbarqueService`, `RoteiroPublicoOperacional`, `ViagemService`, `OperacaoService`, `EventosDeViagem`, `RoteiroExcursaoService` e `ExecucaoExcursaoService`. Testes de integração comparam prévia e snapshot e simulam edição de endereço enquanto a Matrix está em voo.


A suíte Maven padrão executou 432 testes, incluindo unidades, API com Firebase simulado, integração H2 e cenários operacionais. O perfil PostgreSQL descartável executou 156 testes, incluindo upgrade do schema, concorrência do limite, persistência após rollback operacional e casos de prévia e partida. O gerador de evidências passou em 7 testes Python e o script de permissões passou. Os provedores HTTP foram simulados.

Medições no JVM Java 21 do ambiente de teste, após aquecimento de Held–Karp. Custos são unidades sintéticas direcionais, somadas entre matrizes reproduzíveis. Os tempos são médias de uma execução local, sem rede:

- 14 pontos, 12 matrizes, 12 intermediários. Held–Karp somou 19.261 de custo em 1,64 ms por matriz. OR-Tools com `GREEDY_DESCENT` somou 22.881 em 1,03 ms por matriz. O custo caiu 15,8% no conjunto. Para casos menores, enumeração independente confirmou o ótimo nos dois sentidos.
- 26 pontos, seis matrizes, mesmo limite de 200 ms para as duas estratégias nativas. `GREEDY_DESCENT` somou 12.753 em 40,8 ms por matriz. `GUIDED_LOCAL_SEARCH` somou 10.140 em 200,6 ms por matriz. O custo caiu 20,5% ao consumir aproximadamente cinco vezes o tempo de execução medido. Mantivemos `GREEDY_DESCENT` para rotas maiores até medir o custo sob carga real de uma vCPU e com matrizes viárias representativas.
