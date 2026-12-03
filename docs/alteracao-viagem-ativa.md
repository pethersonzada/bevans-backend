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
Novas paradas entram antes do destino final; motorista pode reordenar o sufixo permitido.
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
