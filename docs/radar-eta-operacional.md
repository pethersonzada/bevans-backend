# Radar e ETA individual — Etapa 07

## Transporte

GET /viagens/{id}/localizacao/eventos (Bearer Firebase, Accept: text/event-stream).
O evento continua chamado localizacao e mantém os campos de PosicaoDTO.
GET /viagens/{id}/radar retorna o mesmo snapshot para fallback REST. Ambas
as respostas são no-store. Não enviar token em query string.

Abertura: snapshot autenticado. Novas amostras físicas aceitas publicam o
evento Gps já existente; revisões, embarques e desembarques publicam Radar.
O listener SSE roda AFTER_COMMIT, sem alterar os listeners transacionais
de proximidade/notificações. Rollback e duplicata de GPS não emitem.
Encerramento/cancelamento emite FINALIZADA sem coordenadas/ETA e fecha.

Eventos enfileiram leitura autenticada fora da transação de escrita, por
canal e viagem. Até quatro workers, fila de 256, no máximo 200 conexões
e duas por principal. Atualizações simultâneas podem ser coalescidas no
snapshot mais recente; não é um log de eventos durável. Canal lento/erro
ou fila saturada encerra a conexão. Reconectar obtém novo snapshot.
Heartbeat a cada 15 s (comentário SSE), consulta somente autorização e
estado da viagem, não posição/ETA. Expiração local verificada a cada 1 s;
aos 30 s do fix envia uma vez DESATUALIZADA sem localização nem ETA.
A revalidação negada envia SEM_AUTORIZACAO sem dados e fecha. Token tem
validade verificada na conexão e limite de sessão de 5 min; alterações
de vínculo são rechecadas em cada evento e heartbeat, não há nova chamada
Firebase para revogação do token a cada heartbeat.

SSE de excursões mantém comportamento legado de revalidação por snapshot
no heartbeat de 15 s, sem ETA. Eventos Spring são locais ao processo;
deploy atual de instância única. Para múltiplas instâncias, usar barramento
compartilhado antes de depender de entrega imediata entre réplicas.
Não há histórico de eventos, coordenadas novas persistidas ou Mapbox.

## Previsão

O campo eta é null quando GPS ausente/expirado, próprio registro ausente,
revogado, finalizado ou sem roteiro seguro. A posição continua submetida
à autorização existente da viagem (motorista titular ou vínculo aprovado).
Cada passageiro recebe só seu ETA agregado; motorista recebe eta:null.
O servidor lê roteiro e estados sob snapshot transacional consistente.
Nenhum nome, ID de outro passageiro, lista de paradas ou coordenadas de
destinos é retornado.

Campos:
- paradasAntes: número de paradas pendentes distintas antes do alvo.
- distanciaRestanteMetros: soma geodésica do GPS às paradas pendentes
  e ao alvo (aproximação local, não quilometragem viária).
- etaMinSegundos, etaMaxSegundos: intervalo estimado, não garantia.
- confianca: MEDIA ou BAIXA, nunca ALTA sem informação viária validada.
- ordemRevisao, atualizadoEm: revisão e instante da leitura.
- alvo: EMBARQUE (aguardando na ida/rota pública), DESTINO (a bordo
  na ida/rota pública) ou DESEMBARQUE (volta privada).
- expiraEm (fora de eta): observadoEm + 30 s; cliente deve descartar
  posição e ETA ao expirar, receber null/SEM_AUTORIZACAO/FINALIZADA
  ou trocar conta/viagem. Não extrapolar após desconexão.

Velocidade da primeira perna usa mistura de velocidade observada (70%)
e nominal 30 km/h (30%), limitada entre 3 e 18 m/s. Pernas seguintes
usam faixa nominal e margem de desvio geodésico. Cada parada anterior
adiciona 25–75 s; parada/velocidade desconhecida amplia a margem. GPS
degradado ou antigo reduz confiança. Não inventa tempo de trânsito,
geometria viária ou alta precisão. Pontos sem atendimento não geram
dwell. Paradas fora de ordem já resolvidas impedem previsão regressiva.

## Operação

Não há migration adicional. As migrations 031/032 continuam necessárias
para o backend atual. Não altera frontend, APK nem habilita gateway.
O cliente da Etapa 08 deverá consumir SSE com fallback REST, respeitar
expiraEm, limpar previsão em revogação e usar a revisão para invalidar
estado antigo. Testes simulam GPS, eventos, rollback e PostgreSQL; sem
envios externos ao Mapbox.
