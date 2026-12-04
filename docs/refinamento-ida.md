# Refinamento experimental da ida privada (#89)

Desligado por padrão: APP_ROUTE_REFINEMENT_OUTBOUND_ENABLED=false.
Limite independente APP_MAPBOX_DIRECTIONS_OUTBOUND_MONTHLY_REQUESTS=150 (não reduz o orçamento da volta).
Não exige migração: contador DIRECTIONS_IDA na tabela consumo_matriz_viaria da migration 026.
Somente ida privada porta a porta, um passageiro por ponto, 2 a 12 pontos intermediários.
Matrix solicita duração e distância na mesma consulta; distância em milímetros, duração em milissegundos.
Até três consultas Directions: zero se a menor distância Matrix indicar economia inferior a 1%; duas se a primeira alternativa passar nos limites reais; três apenas se a primeira falhar nos limites e existir outra candidata. O filtro e a parada antecipada economizam requisições, mas podem deixar de encontrar uma alternativa ainda melhor no Directions. A busca da menor distância é exata na Matrix; segunda opção exata no envelope para até oito pontos intermediários e local acima disso. Não é garantia de ótimo global Directions.
Aceita economia >=3%, atraso <=60 s e aumento de média/máximo a bordo <=120 s, comparados com base. Falha no refinamento mantém base; indisponibilidade da matriz de tempos conserva tratamento anterior.
Origem e destino fixos, ordem manual/preferida e operação iniciada intactas. Volta e demais modalidades não recebem refinamento de ida.
Validação em viagem 127: 45,78 -> 42,12 km, +36 s total, +22 s média a bordo; estimativas, não consumo real.
Habilitar apenas após CI e teste autorizado; rollback desabilitando flag e reiniciando em janela controlada.
