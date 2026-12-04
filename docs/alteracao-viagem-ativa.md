# Alterações durante viagem ativa

Primeira versão: viagem privada porta a porta, no mesmo dia da partida. O passageiro
aprovado pode solicitar presença tardia no sentido ativo ou outro endereço cadastrado.
O pedido não altera presença nem roteiro até o motorista aceitar. Pode cancelar enquanto
pendente. Limite de cinco solicitações por pessoa/viagem; a mesma tentativa pendente é idempotente.
A aprovação exige GPS recente e veículo parado, vínculo válido, capacidade, endereço
do titular e ponto pendente. Na ida, embarque já registrado bloqueia alteração; na volta,
pode mudar desembarque enquanto aguardando ou embarcado. O motorista deve confirmar
que um novo passageiro da volta está realmente na van antes de aprovar.

A atualização ocorre sob o lock da turma e na mesma transação: presença diária,
registro operacional e revisão do roteiro. O snapshot original permanece intacto.
Novas paradas entram pelo menor custo marginal local no sufixo permitido;
motorista pode reordenar o sufixo pelo fluxo manual existente.
O outro sentido permanece como estava ao aprovar uma alteração ativa. Durante a ida
privada, o passageiro também pode confirmar ou mudar a volta porta a porta diretamente,
sem aprovação, sem modificar presença de ida nem o roteiro em execução. Pedidos pendentes
são cancelados ao encerrar a viagem. Alteração de paradas fixas,
rotas públicas, excursões e push não fazem parte desta primeira versão. O motorista vê pedidos no painel e no mapa via polling.

Deploy: migration 029, permissões de tabela/sequência para o usuário da aplicação,
novo backend e novo APK de motorista e passageiro. A flag
APP_ALTERACAO_VIAGEM_ATIVA_ENABLED=false é o padrão; só habilitar após os testes
e instalação da versão nova nos aparelhos envolvidos. Testar parado e com viagem de
teste, inclusive recusa, cancelamento, concorrência, GPS ausente, presença tardia,
endereço alterado e recálculo do mapa. Desabilitar a flag interrompe novos pedidos;
não desfaz alterações já aprovadas.

## Revogação de presença
A migration 030 adiciona cancelamento ao pedido e arquivamento ao registro operacional.
O motorista confirma explicitamente que o passageiro não está na van; GPS e as demais
regras de aprovação continuam obrigatórios. A parada pendente sai do roteiro efetivo,
o registro permanece arquivado, o outro sentido é preservado. Uma nova inclusão
reativa o registro. Pedidos antigos continuam sendo alterações de endereço/presença.
Não usar backend anterior após uma revogação: ele não filtra registros arquivados.
Atualizar os aplicativos e aplicar 030 antes de subir o novo JAR.

## Inserção logística local (Etapa 03)

Na aprovação, o serviço `InsercaoLogisticaAtiva` avalia somente intervalos
posteriores ao prefixo protegido. O custo marginal é
C(A,X) + C(X,B) - C(A,B), em metros Haversine. A matriz simétrica é
implícita: calcula apenas as arestas relevantes, sem HTTP nem reotimização
completa, em tempo linear no número de pontos.

A origem, destino, prefixo até a última parada resolvida e a primeira parada
pendente posterior são preservados. Como ainda não existe identificação da
perna ativa enviada pelo motorista, essa primeira parada é a aproximação
conservadora de compromisso. Se o destino já for a próxima parada, não há
posição segura e a aprovação é recusada. Uma mudança de endereço no prefixo
protegido (inclusive na próxima parada) recebe 409 e não altera o roteiro.
A revogação explícita de presença, com confirmação de ausência pelo motorista,
continua podendo retirar a parada solicitada conforme as regras anteriores;
não é uma remoção automática do algoritmo.

Custo ponderado = delta em metros + 0,20 * passageiros afetados *
(delta em metros + 375 m). Os 375 m representam 45 s de parada à velocidade
nominal de 30 km/h. Na ida, penaliza quem já está a bordo e quem embarcaria
antes da inserção; na volta, os desembarques que permanecem depois dela.
Escolhe o menor custo ponderado, depois menor delta e, em empate, a primeira
posição elegível. São parâmetros locais iniciais, não tempo viário medido.

Mudança de endereço no sufixo remove apenas o ponto do solicitante e reinsere
o novo ponto, preservando o registro e a ordem relativa dos demais. Capacidade
é revalidada sob o lock da turma; pedidos concorrentes não excedem o limite.
Roteiro, índices, presença, ordemRevisao e referência revisada da telemetria
(031) ficam na mesma transação. O snapshot original continua imutável.

Nenhuma chamada adicional a Directions ou Matrix no backend. O aplicativo
poderá consumir Directions do orçamento já existente quando precisar de nova
geometria. Não há migration nova, alteração de contrato, dependência nativa ou
necessidade de APK por esta etapa. A flag existente permanece inalterada.
