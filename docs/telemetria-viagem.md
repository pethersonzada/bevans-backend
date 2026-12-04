# Telemetria de viagem — etapa 02

A migration 028 em docs/migrations/028-telemetria-viagem.sql segue o
mecanismo SQL sequencial existente (o projeto não usa Flyway). Aplicar antes
do JAR, conferir privilégios da role e preservar a tabela em rollback.
Não há backfill fictício de viagens encerradas, coordenadas ou respostas Mapbox.

- O snapshot de partida calcula referência própria GEODESICA_LOCAL_V1:
  soma das distâncias Haversine, duração nominal a 30 km/h e 45 s por parada
  intermediária. Não é distância viária nem ETA validado. O original não muda
  quando a ordem operacional é revisada; a referência revisada representa
  a sequência efetiva completa, não somente seu sufixo.
- A posição anterior permanece na tabela posicao_viagem; a telemetria
  guarda apenas agregados e instante da última leitura contabilizada.
- Conta cada nova amostra aceita pelo filtro uma única vez. Rejeições
  físicas HTTP 422 são contadas como tentativas, incluindo retries rejeitados;
  duplicatas aceitas, erros estruturais, 409 e 429 não incrementam.
- Distância observada é conservadora: somente intervalos contínuos menores
  que 30 s com precisão <=35 m nos dois extremos e deslocamento superior
  ao limiar de jitter (5 a 20 m). Não soma reancoragem nem amostra suspeita.
  Movimento, repouso e tempo sem GPS confiável particionam a duração real;
  lacunas, precisão degradada, movimento ambíguo e períodos antes/depois
  das amostras são desconhecidos, não são classificados como repouso.
- Finalização ou cancelamento grava estado e duração na mesma transação
  e lock da turma, antes da limpeza da posição. Uma falha reverte tudo.
  Viagens legadas ativas são acompanhadas a partir da primeira interação,
  sem previsão retroativa; início desconhecido é sinalizado.
- consultas_directions_planejamento conta reservas realizadas dentro da
  invocação síncrona de planejamento na partida, sem custo adicional.
  Reuso de proposta conta zero novas reservas; prévias anteriores e
  chamadas do aplicativo não são atribuídas. O total consultas_directions
  permanece NULL (desconhecido) até o gateway da etapa 04. Zero significaria
  consumo medido zero; não inferir esse valor.
- Nenhum endpoint público novo, nenhuma mudança de DTO GPS e nenhuma chamada
  adicional a Matrix/Directions. Excursões continuam fora deste escopo.

A distância GPS de uma amostra a cada 5 s não substitui odômetro; intervalos
sem cobertura, curvas e movimento abaixo do limiar subestimam a distância.
A diferença previsto/realizado não comprova economia causal do refinamento.
Comparar viagens equivalentes e qualidade/cobertura antes de tirar conclusões.

Testes H2 e PostgreSQL existentes executam a nova cobertura de GPS, revisão e
cancelamento; o teste UpgradeMainSchemaPostgresIT aplica 028 e valida o
mapeamento Hibernate. Não executar scripts de teste em produção.
