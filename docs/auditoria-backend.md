# Auditoria do backend BeVans

Base auditada: `12e89b0`. Java 21 e Spring Boot 3.3.0 no `pom.xml`.

## Diagnóstico inicial

- `GeocodingService` consultava Nominatim público, não tinha prazo explícito e ignorava falhas. A injeção em `TurmaService` estava ociosa. O cadastro exige coordenadas válidas e o backend não executava a geocodificação paga do aplicativo.
- A Matrix era opcional e usada apenas com mais de três pontos no porta a porta. O fallback quando desabilitada era Haversine. O provedor já mantinha custos direcionais, deduplicava coordenadas e dividia chamadas em blocos.
- IDA privada liga origem a destino. VOLTA troca os extremos. O snapshot público flexível inclui pontos excepcionais aprovados, ausentes na prévia cadastrada. A prévia de paradas privadas podia reordenar pontos, embora a partida mantivesse a ordem cadastrada. Excursões compartilham a mesma função de ordenação quando a opção é solicitada.
- A partida cria o snapshot na transação de início. Para introduzir custo viário em modalidades novas, é necessário conferir o mesmo conjunto de pontos na partida sem manter locks durante chamadas externas.
