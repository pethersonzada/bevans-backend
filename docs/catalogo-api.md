# Catálogo urbano — backend #34

GET /rotas-publicas/catalogo exige sessão Firebase com perfil cadastrado. Não
exige pertencer à rota. Retorna somente publicações ativas com turma não excluída
e capacidade configurada. Turmas privadas não são convertidas nem listadas.

Filtros opcionais combináveis: q (nome/destino/campus/região), cidade (cidade de
operação urbana, igualdade), destino/campus/regiao (trecho), turno (igualdade),
categoria ESCOLAR/UNIVERSITARIA/OUTROS, dia MONDAY..SUNDAY e somenteComVagas.
Cidade não é interpretada como viagem intermunicipal. Busca usa a mesma função
lower/translate em campo e parâmetro, ignorando maiúsculas e acentos latinos
incluídos no alfabeto documentado no código; não exige extensão PostgreSQL.
% e _ digitados são literais, não curingas arbitrários.

pagina começa em 0, tamanho padrão 20 e máximo 50; página máxima 10000. Ordem
estável por ID ascendente. Resposta: itens, total, pagina, tamanho, totalPaginas;
sem correspondência retorna itens vazio. Filtros textuais limitados a 160 chars.

Cada resumo expõe ID, nome, nome público do motorista, cidade de operação,
categoria/modalidade, destino, campus/região, turno, dias/horários e vagas.
Não há perfil de usuário completo, telefone, convite privado, coordenadas de
passageiro, pontos de embarque residenciais, listas nominais ou GPS.

Ocupação conta vínculos APROVADO não excluídos; pendentes não consomem vaga.
Consulta agregada por lote evita uma contagem por item; limite de página e
batch de dias limitam carregamentos. REPEATABLE_READ mantém filtro de vagas e
resumo no mesmo snapshot. Índices incrementais: 004-catalogo-indices.sql.

Validação: cinco cenários de filtros/acentos/página/capacidade/privacidade em H2
e os mesmos em PostgreSQL real isolado, além de verificações no fluxo HTTP real.
Migrações anteriores continuam sendo executadas no perfil PostgreSQL.
Nenhum arquivo ou fluxo de frontend é implementado por este contrato.

## Cursor (Fase 4)

GET /rotas-publicas/catalogo/cursor é aditivo. Aceita os filtros anteriores,
mais origem (trecho do nome da origem publicada), modo FIXA/FLEXIVEL e data ISO
YYYY-MM-DD, interpretada pelo dia da semana do serviço. Data não representa
uma reserva daquele dia: disponibilidade continua sendo capacidade da turma.
Quando dia e data são fornecidos, devem corresponder. Cursor omitido inicia;
cursor positivo é o último ID recebido, exclusivo. Resposta:
{ "itens": [...], "proximoCursor": 123 } (null quando terminou).
Ordenação ascendente por ID; tamanho 1..50 (padrão 20). Não executa COUNT total.
Mudanças de filtros exigem reiniciar cursor. Inserções/remoções entre consultas
não são snapshot global, mas remover item anterior não desloca a página seguinte.
A projeção acrescenta apenas origem publicada, sem coordenadas ou dados de titular.
O endpoint offset e seu DTO não mudam.

Consulta por projeção escalar e lotes de ocupação, dias e favoritos:
quatro consultas por página autenticada não vazia. Migração 036 adiciona
índices para filtros exatos, dia e capacidade. Busca textual por trecho
continua usando LIKE literal normalizado; b-tree não indexa infixo arbitrário.
UpgradeMainSchemaPostgresIT executa EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) em 5.000 rotas sintéticas, após as migrações, para quatro consultas SQL equivalentes à projeção (cursor; cidade/categoria/modo; texto/turno/dia/vagas; favoritos). Os planos são publicados no log CATALOGO_EXPLAIN, sem desabilitar sequential scan. Não são benchmark da produção nem captura do SQL exato gerado pelo Hibernate.
