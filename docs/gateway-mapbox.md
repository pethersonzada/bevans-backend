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
- `APP_MAPBOX_DIRECTIONS_TRIP_REQUESTS=100` (limite base, de 1 a 300).
- `APP_MAPBOX_DIRECTIONS_TRIP_BONUS_REQUESTS=200` (reserva extra automática, de 0 a 300 menos o limite base). A soma não pode exceder 300; configuração inválida bloqueia reservas com `ContadorIndisponivel`. A primeira reserva bônus confirmada gera WARN `directions_bonus` após commit, sem coordenadas ou credenciais. Por padrão 100 reservas normais + 200 bônus = 300; ambas consomem os mesmos orçamentos globais. Sem reset por revisão, dia, mês, reinício ou troca de dispositivo. Aplicar **034-limite-directions-viagem.sql** após 033 antes do novo JAR; mantém contagens anteriores. Se a 034 já foi aplicada, aumentar o limite não exige nova migração. Variável definida no ambiente prevalece sobre o padrão. O cliente novo confia exclusivamente nas reservas confirmadas pelo servidor.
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

Índices inclusivos no roteiro oficial (origem índice 0). Primeira perna começa
no GPS recente, aceito pelo servidor e precisão <=35 m; trechos posteriores
usam o ponto oficial anterior como origem. Máximo 24 pontos de destino por
requisição; nenhuma coordenada, token, URL ou perfil de roteamento vem do
cliente. Apenas motorista titular da turma/operação, viagem ativa e revisão
vigente. Índice anterior ao último ponto resolvido ou revisão antiga retorna
409. Não suporta excursões nesta primeira versão.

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
{"estado":"LOCAL","codigo":"Orcamento","revisao":0,"consultasDirections":null,"retryAfterSegundos":0,"dados":null}
```
Em VIARIA/Ok, dados contém code/routes/waypoints para o validador já existente
do frontend. Retry-After também é enviado no cabeçalho quando positivo.
LOCAL nunca oferece geometria inventada; cliente deve manter roteiro oficial,
orientação local e geometria anterior somente se válida para a revisão.
Orcamento: teto da viagem, não repetir automaticamente. OrcamentoGlobal: limite diário/mensal compartilhado, aguardar e tentar novamente com backoff; não marca a viagem como esgotada. Limite/EmCurso: aguardar prazo.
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
