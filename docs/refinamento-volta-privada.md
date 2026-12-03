# Refinamento experimental da volta privada

A Matrix continua produzindo a sequência de referência por tempo direcional. Apenas
na volta privada porta a porta, com 2 a 12 passageiros e extremos fixos, pode-se
avaliar até duas alternativas (movimentação ou troca de pontos). A Matrix limita
as candidatas; o Directions compara a sequência inteira no perfil driving, com
continue_straight=false. A solução é heurística, não uma garantia de ótimo global
do Directions. Cada ponto intermediário representa um passageiro.

A política exige ganho de pelo menos 30 s na duração total ou média de permanência,
não aceita aumento do total nem da média e tolera até 30 s adicionais no último
desembarque. Entre alternativas elegíveis, minimiza total + média. Os tempos não
incluem a duração das paradas. A ordem manual/preferida continua soberana; a
preferência não é aprendida automaticamente. Ida, rotas públicas, excursões,
paradas fixas, navegação em movimento e rotas maiores mantêm o comportamento atual.

Configuração (desativada por padrão):
- APP_ROUTE_REFINEMENT_RETURN_ENABLED=false
- APP_MAPBOX_DIRECTIONS_MONTHLY_REQUESTS=300
- Reutiliza APP_MAPBOX_MATRIX_TOKEN; exige Matrix habilitada.

Até 3 consultas Directions por proposta, prazo de rede compartilhado de 6 s,
até 2 refinamentos simultâneos por processo. Sem retentativas. Falhas, orçamento
esgotado ou concorrência mantêm a sequência Matrix. O contador mensal UTC,
persistente e atômico, usa a tabela da migração 026 já existente: a chave
DIRECTIONS_VOLTA conta requisições, enquanto TOTAL e as modalidades originais
continuam contando elementos Matrix. Não cobre chamadas do aplicativo nem scripts
manuais. Reservas são conservadoras e contabilizadas antes da chamada externa.

A proposta em memória guarda somente a permutação por até 5 minutos, como antes;
não guarda a resposta do Directions. Logs INFO rota_refinamento registram
resultado, quantidade de consultas e ganhos agregados, sem coordenadas, nomes,
tokens ou respostas externas. Não há registro de proveniência por viagem no banco.

Validar a suíte Java e PostgreSQL antes de publicar; ativar em ambiente de teste
e comparar com a mesma origem/destino antes de habilitar em produção. Não requer
nova migration quando a 026 está aplicada, nem novo APK.
