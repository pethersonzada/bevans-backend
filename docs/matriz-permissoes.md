# Permissões das rotas privadas

Os status abaixo são os que a suíte MatrizPermissoesPrivadasHttpTest afirma. A suíte roda contra fixtures locais e verifica o corpo para impedir acesso a dados fora do escopo. Uma resposta autorizada pode trazer os dados previstos pelo contrato para aquele papel.

Dono excluída usa a identidade do dono e endereça sua turma excluída. As demais colunas usam a turma do cenário. Recusado corresponde ao status REJEITADO no banco. Na atribuição, o passageiro aprovado usa o próprio ID. Todos os papéis podem fazer uma requisição a cada endpoint da grade, ainda que o servidor a negue. n/a fica reservado a combinações sem cenário aplicável.

Os cenários adicionais cobrem a escolha de outro passageiro sem alterar a atribuição no banco, a tentativa do dono de atribuir a um pendente ou recusado, a leitura de status por motorista com vínculo aprovado e o encerramento do SSE na revalidação após revogar o vínculo.

Os 403 da turma excluída reproduzem as decisões de autorização que já bloqueiam o ator por papel ou titularidade. A expectativa de 404 fica para os casos em que o recurso está indisponível. O diagnóstico do PR #120 separou essas negações das respostas 500 e da leitura de roteiro que ainda retornava 200.

O teste de mapeamentos verifica a presença de cada GET, POST, PUT e DELETE dos controllers de operação, coleta privada, rota e posição de viagem. Testes direcionados verificam o HTTP 404 com mensagem genérica para Directions e para o histórico do antigo dono de uma turma excluída.

## Grade principal

| Endpoint | Anônimo | Dono | Outro motorista | Aprovado | Pendente | Recusado | Aprovado fora | Dono excluída |
|---|---|---|---|---|---|---|---|---|
| GET /turmas/{turma}/coleta/IDA | 401 | 200 | 403 | 200 | 403 | 403 | 403 | 404 |
| PUT /turmas/{turma}/coleta/IDA | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /turmas/{turma}/coleta/IDA/minha-parada | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 404 |
| DELETE /turmas/{turma}/coleta/IDA/minha-parada | 401 | 200 | 403 | 200 | 403 | 403 | 403 | 404 |
| PUT /turmas/{turma}/coleta/IDA/passageiros/{aluno}/parada | 401 | 200 | 403 | 200 | 403 | 403 | 403 | 404 |
| DELETE /turmas/{turma}/coleta/IDA/passageiros/{aluno}/parada | 401 | 200 | 403 | 200 | 403 | 403 | 403 | 404 |
| POST /turmas/{turma}/coleta/IDA/planejamento | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/planejamento/{turma}/IDA/ordem | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/planejamento/{turma}/IDA/ordem | 401 | 204 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem}/ordem | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/ordem | 401 | 204 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem} | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem}/snapshot | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem}/roteiro | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| POST /operacoes/VIAGEM/{viagem}/preparacao | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/paradas/conclusao | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/passageiros/{registro}/estado | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem}/passageiros/{registro}/historico | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem}/alteracoes | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/alteracoes/{alteracao} | 401 | 204 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem}/minha | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 403 |
| GET /operacoes/VIAGEM/{viagem}/minha/posicao | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 403 |
| GET /operacoes/VIAGEM/{viagem}/minha/historico | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 403 |
| PUT /operacoes/VIAGEM/{viagem}/minha/estado | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem}/minha/alteracao | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 403 |
| POST /operacoes/VIAGEM/{viagem}/minha/alteracao | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 403 |
| DELETE /operacoes/VIAGEM/{viagem}/minha/alteracao/{alteracao} | 401 | 403 | 403 | 204 | 403 | 403 | 403 | 403 |
| POST /operacoes/VIAGEM/{viagem}/minha/cancelar-presenca | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 403 |
| PUT /operacoes/VIAGEM/{viagem}/minha/planejar-volta | 401 | 403 | 403 | 204 | 403 | 403 | 403 | 403 |
| POST /rota/confirmar | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 403 |
| GET /rota/minha-confirmacao | 401 | 403 | 403 | 200 | 403 | 403 | 403 | 403 |
| POST /rota/iniciar | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 403 |
| GET /rota/otimizar | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 403 |
| POST /rota/encerrar | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 403 |
| GET /operacoes/VIAGEM/{viagem}/concluir-ida | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| POST /operacoes/VIAGEM/{viagem}/concluir-ida | 401 | 204 | 403 | 403 | 403 | 403 | 403 | 404 |
| POST /operacoes/VIAGEM/{viagem}/concluir-ida-coletiva | 401 | 204 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /viagens/{viagem}/cancelamento | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /rota/status-atual | 401 | 200 | 403 | 200 | 403 | 403 | 403 | 403 |
| GET /rota/localizacao-van | 401 | 410 | 403 | 410 | 403 | 403 | 403 | 403 |
| POST /rota/localizacao-van | 401 | 410 | 403 | 403 | 403 | 403 | 403 | 403 |
| GET /viagens/{viagem}/localizacao | 401 | 200 | 403 | 200 | 403 | 403 | 403 | 404 |
| PUT /viagens/{viagem}/localizacao | 401 | 200 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /viagens/{viagem}/radar | 401 | 200 | 403 | 200 | 403 | 403 | 403 | 404 |
| GET /viagens/{viagem}/localizacao/eventos | 401 | 200 | 403 | 200 | 403 | 403 | 403 | 404 |

- POST /rota/confirmar recebe turmaId, usuarioId e status.
- GET /rota/minha-confirmacao recebe turmaId e usuarioId.
- POST /rota/iniciar recebe turmaId no corpo.
- GET /rota/otimizar recebe turmaId e sentido.
- POST /rota/encerrar recebe turmaId e viagemId.
- GET /rota/status-atual recebe turmaId.
- GET /rota/localizacao-van recebe turmaId.
- POST /rota/localizacao-van recebe turmaId, latitude e longitude.

## Viagem encerrada

| Endpoint | Anônimo | Dono | Outro motorista | Aprovado | Pendente | Recusado | Aprovado fora | Dono excluída |
|---|---|---|---|---|---|---|---|---|
| GET /operacoes/VIAGEM/{viagem}/ordem | 401 | 409 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/ordem | 401 | 409 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/paradas/conclusao | 401 | 409 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/passageiros/{registro}/estado | 401 | 409 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/minha/estado | 401 | 403 | 403 | 409 | 403 | 403 | 403 | 404 |
| POST /operacoes/VIAGEM/{viagem}/preparacao | 401 | 409 | 403 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem}/snapshot | 401 | 409 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /viagens/{viagem}/localizacao | 401 | 409 | 403 | 403 | 403 | 403 | 403 | 404 |

## Turma excluída

| Endpoint | Anônimo | Dono | Outro motorista | Aprovado | Pendente | Recusado | Aprovado fora | Dono excluída |
|---|---|---|---|---|---|---|---|---|
| GET /operacoes/VIAGEM/{viagem}/ordem | 401 | 404 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/ordem | 401 | 404 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/paradas/conclusao | 401 | 404 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/passageiros/{registro}/estado | 401 | 404 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /operacoes/VIAGEM/{viagem}/minha/estado | 401 | 404 | 404 | 404 | 404 | 404 | 404 | 404 |
| POST /operacoes/VIAGEM/{viagem}/preparacao | 401 | 404 | 404 | 403 | 403 | 403 | 403 | 404 |
| GET /operacoes/VIAGEM/{viagem}/snapshot | 401 | 404 | 403 | 403 | 403 | 403 | 403 | 404 |
| PUT /viagens/{viagem}/localizacao | 401 | 404 | 404 | 404 | 404 | 404 | 404 | 404 |

## Existência de recursos

Comparação em fixtures de teste para a identidade de outro motorista. A distinção entre 403 e 404 pode revelar que um recurso existe. Severidade baixa. No encerramento, com o motorista usando a própria turma, a falta da viagem dá 404 e a incompatibilidade da viagem com a turma dá 409. Severidade média pelo vínculo entre recursos. Uma revisão de contrato pode uniformizar a resposta quando a identidade não tem visibilidade do recurso.

| Endpoint | ID ausente | Recurso alheio | Classificação |
|---|---|---|---|
| GET /turmas/{turma}/coleta/IDA | 404 | 403 | Baixa |
| PUT /turmas/{turma}/coleta/IDA | 404 | 403 | Baixa |
| PUT /turmas/{turma}/coleta/IDA/minha-parada | 404 | 403 | Baixa |
| DELETE /turmas/{turma}/coleta/IDA/minha-parada | 404 | 403 | Baixa |
| PUT /turmas/{turma}/coleta/IDA/passageiros/{aluno}/parada | 404 | 403 | Baixa |
| DELETE /turmas/{turma}/coleta/IDA/passageiros/{aluno}/parada | 404 | 403 | Baixa |
| POST /turmas/{turma}/coleta/IDA/planejamento | 404 | 403 | Baixa |
| GET /operacoes/planejamento/{turma}/IDA/ordem | 404 | 403 | Baixa |
| PUT /operacoes/planejamento/{turma}/IDA/ordem | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem}/ordem | 404 | 403 | Baixa |
| PUT /operacoes/VIAGEM/{viagem}/ordem | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem} | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem}/snapshot | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem}/roteiro | 404 | 403 | Baixa |
| POST /operacoes/VIAGEM/{viagem}/preparacao | 404 | 403 | Baixa |
| PUT /operacoes/VIAGEM/{viagem}/paradas/conclusao | 404 | 403 | Baixa |
| PUT /operacoes/VIAGEM/{viagem}/passageiros/{registro}/estado | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem}/passageiros/{registro}/historico | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem}/alteracoes | 404 | 403 | Baixa |
| PUT /operacoes/VIAGEM/{viagem}/alteracoes/{alteracao} | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem}/minha | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem}/minha/posicao | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem}/minha/historico | 404 | 403 | Baixa |
| PUT /operacoes/VIAGEM/{viagem}/minha/estado | 404 | 403 | Baixa |
| GET /operacoes/VIAGEM/{viagem}/minha/alteracao | 404 | 403 | Baixa |
| POST /operacoes/VIAGEM/{viagem}/minha/alteracao | 404 | 403 | Baixa |
| DELETE /operacoes/VIAGEM/{viagem}/minha/alteracao/{alteracao} | 404 | 403 | Baixa |
| POST /operacoes/VIAGEM/{viagem}/minha/cancelar-presenca | 404 | 403 | Baixa |
| PUT /operacoes/VIAGEM/{viagem}/minha/planejar-volta | 404 | 403 | Baixa |
| POST /rota/confirmar | 403 | 403 | Uniforme |
| GET /rota/minha-confirmacao | 403 | 403 | Uniforme |
| POST /rota/iniciar | 403 | 403 | Uniforme |
| GET /rota/otimizar | 403 | 403 | Uniforme |
| POST /rota/encerrar | 403 | 403 | Uniforme |
| GET /operacoes/VIAGEM/{viagem}/concluir-ida | 404 | 403 | Baixa |
| POST /operacoes/VIAGEM/{viagem}/concluir-ida | 404 | 403 | Baixa |
| POST /operacoes/VIAGEM/{viagem}/concluir-ida-coletiva | 404 | 403 | Baixa |
| PUT /viagens/{viagem}/cancelamento | 404 | 403 | Baixa |
| GET /rota/status-atual | 403 | 403 | Uniforme |
| GET /rota/localizacao-van | 403 | 403 | Uniforme |
| POST /rota/localizacao-van | 403 | 403 | Uniforme |
| GET /viagens/{viagem}/localizacao | 404 | 403 | Baixa |
| PUT /viagens/{viagem}/localizacao | 404 | 403 | Baixa |
| GET /viagens/{viagem}/radar | 404 | 403 | Baixa |
| GET /viagens/{viagem}/localizacao/eventos | 404 | 403 | Baixa |
| POST /rota/encerrar com a turma do próprio motorista | 404 | 409 | Média |

Para atualizar o documento, execute a classe MatrizPermissoesPrivadas em modo fonte com Java 21 e redirecione a saída para este arquivo. A suíte verifica que as tabelas correspondem às expectativas executadas.
