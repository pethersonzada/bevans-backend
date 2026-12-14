# Gateway Mapbox — Etapa 04

Aplicar **032-gateway-mapbox.sql** depois da 031, antes do JAR; aplicar o
script de privilégios da aplicação. O mecanismo de migrations permanece SQL
sequencial. Não executar em produção durante homologação.

## Orçamentos (UTC)

- `APP_MAPBOX_DIRECTIONS_GLOBAL_MONTHLY_REQUESTS=18000` (requisições)
- `APP_MAPBOX_DIRECTIONS_DAILY_REQUESTS=600` (requisições)
- `APP_MAPBOX_MATRIX_MONTHLY_ELEMENTS=90000` (elementos, já existente)
- `APP_MAPBOX_MATRIX_DAILY_ELEMENTS=3000` (elementos)
- Tetos de refinamento IDA/VOLTA existentes continuam adicionais ao global.
- Sem teto individual por viagem. Contadores, cooldown e cotas globais permanecem; não há reset. Aplicar **034-limite-directions-viagem.sql** após 033 se ainda não aplicada.
- A 032 soma os contadores mensais Directions IDA/VOLTA existentes ao total.
  Como não havia histórico diário, atribui conservadoramente o consumo do mês
  ao dia UTC da migração. O consumo diário normaliza no dia seguinte.
- Reserve antes do HTTP em transação atômica; falhas e cancelamentos não
  devolvem a cota. Uma reserva pode ser contabilizada mesmo sem o provedor
  receber a requisição. Falha no contador bloqueia o envio.
- Retry-After (segundos ou data HTTP) em 429 persiste suspensão por produto.
  Matrix e refinamentos preservam seus mecanismos existentes de deduplicação
  em memória e passam pelo mesmo orçamento central no banco.

## Endpoint

POST /viagens/{id}/directions
Authorization: Bearer <Firebase ID token>
Content-Type: application/json

```json
{"revisao":0,"inicio":1,"fim":2,"tentativa":"RAIO"}
```

Índices inclusivos no roteiro oficial (origem índice 0). Cada pedido começa
no GPS recente, aceito pelo servidor e precisão <=35 m. Máximo 24 pontos de destino por
requisição; nenhuma coordenada, token, URL ou perfil de roteamento vem do
cliente. Apenas motorista titular da turma/operação, viagem ativa e revisão
vigente. Revisão antiga retorna 409; índices fora do snapshot retornam TrechoLocal. Estados dos passageiros não bloqueiam o cálculo de geometria. Não suporta excursões nesta primeira versão.

Cada chamada faz **uma** tentativa externa; RAIO restringe o encaixe da
origem; PADRAO é alternativa explícita. Não há retry automático. Intervalo
persistido de 15 s por viagem, inclusive para alternativas e chunks; reserva
transacional curta (5 s), timeout HTTP total de 8 s, até 4 consultas em voo
por processo. A reserva bloqueia duplicatas simultâneas inclusive em outras
instâncias que compartilhem o banco (relógios sincronizados). Não guarda
geometria nem resposta externa em banco ou cache. Não há deduplicação
distribuída para prévias Matrix/refinamento, apenas a proteção dos limites.

Resposta 200 sem cache:
```json
{"estado":"LOCAL","codigo":"OrcamentoGlobal","revisao":0,"consultasDirections":null,"retryAfterSegundos":0,"dados":null}
```
Em VIARIA/Ok, dados contém code/routes/waypoints para o validador já existente
do frontend. Retry-After também é enviado no cabeçalho quando positivo.
LOCAL nunca oferece geometria inventada; cliente deve manter roteiro oficial,
orientação local e geometria anterior somente se válida para a revisão.
OrcamentoGlobal: limite diário/mensal compartilhado, aguardar e tentar novamente com backoff; não marca a viagem como esgotada. Limite/EmCurso: aguardar prazo.
NoRoute/NoSegment: alternativa explícita pode consumir mais uma reserva.
Rejeições de autorização, entrada inválida e revisão antiga não consomem cota.
Não registrar URL externa, token, coordenadas, resposta ou mensagem de exceção.

## Telemetria e ativação

`telemetria_viagem.consultas_directions` recebe o número de reservas de
navegação observadas pelo gateway, na mesma transação que o contador. Mantém
NULL até primeira reserva; não presume que versões antigas não tenham feito
consultas diretas. Planejamento continua no campo separado da etapa 02.
O limite mensal global abrange todos os consumidores **do backend**, não
serviços externos que usem as mesmas credenciais diretamente.

`APP_MAPBOX_NAVIGATION_GATEWAY_ENABLED=false` por padrão.
`APP_MAPBOX_DIRECTIONS_TOKEN` (fallback APP_MAPBOX_MATRIX_TOKEN) é segredo
do servidor. Não habilitar antes de verificar licença, franquia real da conta,
permissões, CI e cliente compatível. Para conta de avaliação sem meio de pagamento (limites publicados de 10 mil para Directions e Matrix), reduzir explicitamente o mensal Directions para 9000 e os limites Matrix de acordo com a conta. A franquia padrão de Directions com meio de pagamento é de 100 mil solicitações/mês; os defaults não são garantia de franquia, e outros consumidores da conta também contam. Consultar https://www.mapbox.com/pricing e https://docs.mapbox.com/accounts/guides/signup/ antes de ativar. Evitar logs HTTP detalhados, tracing de URI e
captura de corpo de resposta. O frontend atual ainda usa Directions direto;
a migração do cliente e desativação da credencial de roteamento direto são
necessárias para garantir teto global fim a fim. Não usar fallback direto
quando o gateway recusar. Nenhum APK, deploy ou chamada real ao provedor
faz parte desta entrega.

## Atualização: origem efetiva e cache (contrato aditivo)

O cliente atual pode enviar `origem` (latitude, longitude, accuracy, heading, speed, observadoEm) e `requestId` UUID, além da revisão, índices e tentativa. O servidor valida a origem no território, janela de relógio, plausibilidade frente à telemetria e precisão até 55 m; quando inadequada, tenta a telemetria atual com precisão até 35 m. A resposta VIARIA para cliente não legado inclui `origemEfetiva` (latitude, longitude, precisao, heading) correspondente à origem usada na geração da rota, inclusive em cache. Não confundir com a origem da última solicitação. Os dados são privados e não devem ser incluídos em logs. O contrato legado omite metadados adicionais.

O bucket persistido (migration 037) dispõe de três créditos, com reposição de um a cada 12 s. Cache em memória por instância: TTL 300 s, até 500 entradas; chave espacial de 30 m e setor de 30 graus, com distância adicional máxima de 12 m para reaproveitamento. Essa validação não comprova a rua; o cliente deve verificar aderência da geometria ao fix atual. O single-flight por UUID diferencia a origem efetiva exata. A identidade imutável do pedido rejeita reutilização incompatível de UUID, incluindo mudança de heading, posição ou timestamp. O cliente deve gerar novo UUID quando muda a intenção. A seção de coordenação distribuída descreve a garantia limitada e a janela de replay. O perfil permanece driving. Não altere as cotas para mascarar falhas de recuperação.

## Reserva de capacidade para viagens ativas

`APP_MAPBOX_DIRECTIONS_ACTIVE_RESERVE_PERCENT` (default 10, intervalo 0–100) reserva uma fração inteira dos tetos diário/mensal existentes para navegação ativa. Planejamento Ida/Volta só pode reservar até teto menos reserva; navegação autorizada continua limitada ao teto integral, sem crédito adicional. Configuração 0 mantém a política anterior; configuração inválida bloqueia planejamento. A reserva não garante capacidade por frota: dimensionar os tetos e concorrência com medições de uso, sem aumentar cotas automaticamente. Em `OrcamentoGlobal`, o gateway informa prazo limitado a uma hora ou próxima virada UTC, conforme janela esgotada. Cliente deve aguardar e reavaliar, sem declarar sucesso de orientação.

## Coordenação distribuída (migration 038)

Lease PostgreSQL por viagem de 30 s, liberada por titular; recibo por UUID + fingerprint integral do payload recebido de 5 min. Não guarda geometria, posição em claro ou passageiros. Após autorização e cache local, concorrência de outra instância recebe EmCurso, e replay de intenção já executada em instância sem resposta em memória recebe ReplayIndisponivel (LOCAL, sem nova cobrança); cliente deve gerar novo UUID e fix atual após backoff. O recibo é escrito antes de reservar/enviar. Retenção lógica de 5 min e limpeza limitada por requisição; em inatividade executar purga de expirados sob política aprovada. Fingerprint é dado pseudonimizado, não anonimizado. A mesma origem com outro UUID após conclusão ainda pode consultar; não promete exactly-once do fornecedor em falha entre reserva e HTTP, nem replay de bytes distribuído. APP_MAPBOX_DIRECTIONS_DISTRIBUTED_LEASE_ENABLED=false é rollback de coordenação, não de cotas/autorização. Aplicar 038 e grants apenas em staging autorizado antes de ativar; nenhuma migration produtiva aplicada. Não armazenar resultados Mapbox sem validar termos/licença e proteção de dados.

## Identidade imutável das consultas

A migração 038 inclui também a identidade por viagem e UUID, com fingerprint dos campos recebidos (revisão, janela oficial, tentativa, coordenadas, precisão, heading, speed e timestamp), validade de cinco minutos e limpeza limitada. O gateway registra a identidade depois da autorização e antes de qualquer replay/cache ou reserva; reutilização incompatível recebe `RequestIdConflitante` (LOCAL, sem nova cobrança, Retry-After 15 s). Cliente deve enviar novo UUID para nova intenção. Replay idêntico conserva a identidade; quando a resposta não existe na instância, `ReplayIndisponivel` permite recuperação posterior com novo fix. Não persiste payload bruto nem geometria. O limite temporal não constitui deduplicação indefinida nem garantia de exatamente uma cobrança externa. Com lease desativado, a proteção local continua limitada à memória da instância.

O recibo de tentativa reservada é mantido mesmo quando o provedor responde com falha ou não entrega geometria; isso evita repetir uma consulta potencialmente cobrada com a mesma identidade após reinício. Uma nova intenção com UUID próprio pode prosseguir após o prazo e as quotas. Recusas anteriores à reserva permanecem retentáveis.

### Validação geométrica e fallback

O gateway valida LineString, coordenadas, duração, sequência de waypoints e continuidade das pernas completas (3 m entre passos, 4 m no fim da perna); no fallback sem passos completos, exige waypoints ordenados a até 8 m da geometria. Uma resposta incompatível retorna `RespostaInvalida` sem entrar no cache viário. PADRAO não envia `radiuses` nem `bearings`, mesmo para cliente antigo com heading. Para investigação isolada, o nível DEBUG de `com.bevans.controller.MapboxGatewayController` correlaciona UUID aleatório, revisão, tentativa, código, fonte, origem selecionada, espera e latência monotônica, sem payload, coordenadas ou credenciais.
