# Navegação e rastreamento

A navegação em movimento recalcula apenas a geometria viária no app. A otimização no backend decide a ordem no planejamento. O snapshot oficial, as confirmações operacionais e a posição corrente continuam em contratos distintos.

- O app compartilha posição diretamente com a execução confirmada, via `PUT /viagens/{id}/localizacao` ou, em excursões, `PUT /execucoes-excursao/{id}/localizacao`. Os mesmos DTOs e verificações de autorização, precisão, ordem temporal, idempotência e limite de escrita se aplicam.
- A atualização usa o mesmo lock pessimista de turma ou excursão que serializa o encerramento. O serviço reaproveita o perfil autenticado e combina a atualização da entidade com o lock. A posição corrente continua com uma linha por execução e os eventos de proximidade continuam na transação da amostra. Consultas devolvem coordenadas apenas durante a vigência do TTL de 30 s.
- Os leitores mantêm polling ou SSE conforme o cliente. O SSE revalida cada canal no ciclo de 10 s, com os limites e prazo já definidos. As consultas e escritas de rede saíram da região de sincronização global para que uma consulta lenta não impeça registrar outro canal.
- A matriz Mapbox deduplica coordenadas e preserva custos direcionais e o perfil `mapbox/driving`. As solicitações para matrizes grandes usam até dois blocos simultâneos por cálculo e um prazo total de 12 s. Um erro cancela blocos pendentes e mantém o erro explícito do provedor. O total de elementos solicitados é o mesmo. No modo geodésico o custo simétrico é calculado uma vez por par. A ordem continua sob OR-Tools e os extremos da viagem continuam fixos.
- A atualização requer publicar uma nova versão da API para aplicar essas otimizações ao servidor. Os endpoints e payloads permanecem compatíveis com o APK e a WebApp atuais. Não há migração nem variável obrigatória adicional.

A latência real do banco e do Nginx, o volume sustentável de SSE e o custo observado do Mapbox dependem da homologação. Nenhum desses valores pode ser deduzido dos testes sintéticos.

Referências: [Mapbox Matrix API](https://docs.mapbox.com/api/navigation/matrix/), [roteiro operacional no frontend](https://github.com/pethersonzada/bevans-frontend/blob/main/docs/navegacao-veicular.md).
