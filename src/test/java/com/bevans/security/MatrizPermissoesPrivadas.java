package com.bevans.security;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class MatrizPermissoesPrivadas {
    private static final String COLETA = "/turmas/{turma}/coleta/IDA";
    private static final String OPERACAO = "/operacoes/VIAGEM/{viagem}";
    private static final String VIAGEM = "/viagens/{viagem}";
    private static final int NA = 0;

    enum Papel {
        ANONIMO, DONO, OUTRO_MOTORISTA, APROVADO, PENDENTE, RECUSADO, APROVADO_FORA, DONO_EXCLUIDA
    }

    enum Cenario {
        COLETA, SEM_VIAGEM, IDA, VOLTA
    }

    enum Situacao {
        NORMAL, ENCERRADA, EXCLUIDA, ID_AUSENTE
    }

    enum Acao {
        LER_COLETA("GET", COLETA, Cenario.COLETA, 200, 200, 404, 404),
        SALVAR_COLETA("PUT", COLETA, Cenario.COLETA, 200, 403, 404, 404),
        ESCOLHER("PUT", COLETA + "/minha-parada", Cenario.COLETA, 403, 200, 404, 404),
        REMOVER_ESCOLHA("DELETE", COLETA + "/minha-parada", Cenario.COLETA, 200, 200, 404, 404),
        ATRIBUIR("PUT", COLETA + "/passageiros/{aluno}/parada", Cenario.COLETA, 200, 200, 404, 404),
        REMOVER_ATRIBUICAO("DELETE", COLETA + "/passageiros/{aluno}/parada", Cenario.COLETA, 200, 200, 404, 404),
        PLANEJAR_COLETA("POST", COLETA + "/planejamento", Cenario.COLETA, 200, 403, 404, 404),
        LER_PREVIA("GET", "/operacoes/planejamento/{turma}/IDA/ordem", Cenario.SEM_VIAGEM, 200, 403, 404, 404),
        SALVAR_PREVIA("PUT", "/operacoes/planejamento/{turma}/IDA/ordem", Cenario.SEM_VIAGEM, 204, 403, 404, 404),
        LER_ORDEM("GET", OPERACAO + "/ordem", Cenario.IDA, 200, 403, 404, 404),
        SALVAR_ORDEM("PUT", OPERACAO + "/ordem", Cenario.IDA, 204, 403, 404, 404),
        PAINEL("GET", OPERACAO, Cenario.IDA, 200, 403, 404, 404),
        SNAPSHOT("GET", OPERACAO + "/snapshot", Cenario.IDA, 200, 403, 404, 404),
        ROTEIRO("GET", OPERACAO + "/roteiro", Cenario.IDA, 200, 403, 404, 404),
        PREPARAR("POST", OPERACAO + "/preparacao", Cenario.IDA, 200, 403, 404, 404),
        CONCLUIR_PARADA("PUT", OPERACAO + "/paradas/conclusao", Cenario.IDA, 200, 403, 404, 404),
        ALTERAR_ESTADO("PUT", OPERACAO + "/passageiros/{registro}/estado", Cenario.IDA, 200, 403, 404, 404),
        HISTORICO("GET", OPERACAO + "/passageiros/{registro}/historico", Cenario.IDA, 200, 403, 404, 404),
        ALTERACOES("GET", OPERACAO + "/alteracoes", Cenario.IDA, 200, 403, 404, 404),
        DECIDIR_ALTERACAO("PUT", OPERACAO + "/alteracoes/{alteracao}", Cenario.IDA, 204, 403, 404, 404),
        MEU_REGISTRO("GET", OPERACAO + "/minha", Cenario.IDA, 403, 200, 404, 404),
        MINHA_POSICAO("GET", OPERACAO + "/minha/posicao", Cenario.IDA, 403, 200, 404, 404),
        MEU_HISTORICO("GET", OPERACAO + "/minha/historico", Cenario.IDA, 403, 200, 404, 404),
        MEU_ESTADO("PUT", OPERACAO + "/minha/estado", Cenario.IDA, 403, 200, 404, 404),
        MINHA_ALTERACAO("GET", OPERACAO + "/minha/alteracao", Cenario.IDA, 403, 200, 404, 404),
        SOLICITAR_ALTERACAO("POST", OPERACAO + "/minha/alteracao", Cenario.IDA, 403, 200, 404, 404),
        CANCELAR_ALTERACAO("DELETE", OPERACAO + "/minha/alteracao/{alteracao}", Cenario.IDA, 403, 204, 404, 404),
        CANCELAR_PRESENCA("POST", OPERACAO + "/minha/cancelar-presenca", Cenario.IDA, 403, 200, 404, 404),
        PLANEJAR_VOLTA("PUT", OPERACAO + "/minha/planejar-volta", Cenario.IDA, 403, 204, 404, 404),
        CONFIRMAR_PRESENCA("POST", "/rota/confirmar", Cenario.SEM_VIAGEM, 403, 200, 403, 403, "turmaId, usuarioId e status"),
        MINHA_CONFIRMACAO("GET", "/rota/minha-confirmacao", Cenario.SEM_VIAGEM, 403, 200, 403, 403, "turmaId e usuarioId"),
        INICIAR("POST", "/rota/iniciar", Cenario.SEM_VIAGEM, 200, 403, 404, 403, "turmaId no corpo"),
        OTIMIZAR("GET", "/rota/otimizar", Cenario.SEM_VIAGEM, 200, 403, 404, 403, "turmaId e sentido"),
        ENCERRAR("POST", "/rota/encerrar", Cenario.VOLTA, 200, 403, 404, 403, "turmaId e viagemId"),
        CONSULTAR_FIM_IDA("GET", OPERACAO + "/concluir-ida", Cenario.IDA, 200, 403, 404, 404),
        CONCLUIR_IDA("POST", OPERACAO + "/concluir-ida", Cenario.IDA, 204, 403, 404, 404),
        CONCLUIR_IDA_COLETIVA("POST", OPERACAO + "/concluir-ida-coletiva", Cenario.IDA, 204, 403, 404, 404),
        CANCELAR_VIAGEM("PUT", VIAGEM + "/cancelamento", Cenario.IDA, 200, 403, 404, 404),
        STATUS_ATUAL("GET", "/rota/status-atual", Cenario.IDA, 200, 200, 404, 403, "turmaId"),
        LER_LEGADO("GET", "/rota/localizacao-van", Cenario.IDA, 410, 410, 404, 403, "turmaId"),
        ENVIAR_LEGADO("POST", "/rota/localizacao-van", Cenario.IDA, 410, 403, 404, 403, "turmaId, latitude e longitude"),
        LER_GPS("GET", VIAGEM + "/localizacao", Cenario.IDA, 200, 200, 404, 404),
        ENVIAR_GPS("PUT", VIAGEM + "/localizacao", Cenario.IDA, 200, 403, 404, 404),
        RADAR("GET", VIAGEM + "/radar", Cenario.IDA, 200, 200, 404, 404),
        EVENTOS_GPS("GET", VIAGEM + "/localizacao/eventos", Cenario.IDA, 200, 200, 404, 404);

        final String metodo;
        final String rota;
        final Cenario cenario;
        final int dono;
        final int aprovado;
        final int excluida;
        final int ausente;
        final String entrada;

        Acao(String metodo, String rota, Cenario cenario, int dono, int aprovado, int excluida, int ausente) {
            this(metodo, rota, cenario, dono, aprovado, excluida, ausente, "");
        }

        Acao(String metodo, String rota, Cenario cenario, int dono, int aprovado, int excluida, int ausente, String entrada) {
            this.metodo = metodo;
            this.rota = rota;
            this.cenario = cenario;
            this.dono = dono;
            this.aprovado = aprovado;
            this.excluida = excluida;
            this.ausente = ausente;
            this.entrada = entrada;
        }

        String titulo() {
            return metodo + " " + rota;
        }
    }

    record Celula(Acao acao, Papel papel, Situacao situacao) {
        int status() {
            if (papel == Papel.ANONIMO) return 401;
            if (situacao == Situacao.ID_AUSENTE) return acao.ausente;
            if (situacao == Situacao.EXCLUIDA || papel == Papel.DONO_EXCLUIDA) return turmaExcluida();
            if (situacao == Situacao.ENCERRADA) return encerrada();
            return switch (papel) {
                case DONO -> acao.dono;
                case APROVADO -> acao.aprovado;
                default -> 403;
            };
        }

        private int turmaExcluida() {
            if (papel == Papel.DONO || papel == Papel.DONO_EXCLUIDA) {
                return switch (acao) {
                    case MEU_REGISTRO, MINHA_POSICAO, MEU_HISTORICO, MINHA_ALTERACAO, SOLICITAR_ALTERACAO,
                         CANCELAR_ALTERACAO, CANCELAR_PRESENCA, PLANEJAR_VOLTA -> 403;
                    default -> acao.excluida;
                };
            }
            return switch (acao) {
                case LER_ORDEM, SALVAR_ORDEM, CONCLUIR_PARADA, ALTERAR_ESTADO, SNAPSHOT -> 403;
                case PREPARAR -> papel == Papel.OUTRO_MOTORISTA ? acao.excluida : 403;
                default -> acao.excluida;
            };
        }

        private int encerrada() {
            return switch (acao) {
                case LER_ORDEM, SALVAR_ORDEM, CONCLUIR_PARADA, ALTERAR_ESTADO, PREPARAR, SNAPSHOT, ENVIAR_GPS ->
                        papel == Papel.DONO ? 409 : 403;
                case MEU_ESTADO -> papel == Papel.APROVADO ? 409 : 403;
                default -> NA;
            };
        }

        @Override public String toString() {
            return acao.titulo() + " / " + papel + " / " + situacao;
        }
    }

    private static final List<Acao> CICLO = List.of(Acao.LER_ORDEM, Acao.SALVAR_ORDEM, Acao.CONCLUIR_PARADA,
            Acao.ALTERAR_ESTADO, Acao.MEU_ESTADO, Acao.PREPARAR, Acao.SNAPSHOT, Acao.ENVIAR_GPS);

    static Stream<Celula> grade() {
        return Stream.concat(celulas(Arrays.asList(Acao.values()), Situacao.NORMAL),
                Stream.concat(celulas(CICLO, Situacao.ENCERRADA), celulas(CICLO, Situacao.EXCLUIDA)));
    }

    private static Stream<Celula> celulas(List<Acao> acoes, Situacao situacao) {
        return acoes.stream().flatMap(acao -> Arrays.stream(Papel.values()).map(papel -> new Celula(acao, papel, situacao)));
    }

    static Stream<Celula> idsAusentes() {
        return Arrays.stream(Acao.values()).map(acao -> new Celula(acao, Papel.OUTRO_MOTORISTA, Situacao.ID_AUSENTE));
    }

    private static String imprimirStatus(Celula celula) {
        return celula.status() == NA ? "n/a" : Integer.toString(celula.status());
    }

    private static String linhas(List<Acao> acoes, Situacao situacao) {
        return acoes.stream().map(acao -> "| " + acao.titulo() + " | " +
                Arrays.stream(Papel.values()).map(papel -> imprimirStatus(new Celula(acao, papel, situacao)))
                        .collect(Collectors.joining(" | ")) + " |").collect(Collectors.joining("\n"));
    }

    static String documento() {
        var cabecalho = "| Endpoint | Anônimo | Dono | Outro motorista | Aprovado | Pendente | Recusado | Aprovado fora | Dono excluída |\n"
                + "|---|---|---|---|---|---|---|---|---|";
        var oraculo = idsAusentes().map(celula -> {
            int alheio = new Celula(celula.acao, Papel.OUTRO_MOTORISTA, Situacao.NORMAL).status();
            return "| " + celula.acao.titulo() + " | " + celula.status() + " | " + alheio + " | "
                    + (celula.status() == alheio ? "Uniforme" : "Baixa") + " |";
        }).collect(Collectors.joining("\n"));
        var parametros = Arrays.stream(Acao.values()).filter(acao -> !acao.entrada.isEmpty())
                .map(acao -> "- " + acao.titulo() + " recebe " + acao.entrada + ".").collect(Collectors.joining("\n"));
        return """
                # Permissões das rotas privadas

                Os status abaixo são os que a suíte MatrizPermissoesPrivadasHttpTest afirma. A suíte roda contra fixtures locais e verifica o corpo para impedir acesso a dados fora do escopo. Uma resposta autorizada pode trazer os dados previstos pelo contrato para aquele papel.

                Dono excluída usa a identidade do dono e endereça sua turma excluída. As demais colunas usam a turma do cenário. Recusado corresponde ao status REJEITADO no banco. Na atribuição, o passageiro aprovado usa o próprio ID. Todos os papéis podem fazer uma requisição a cada endpoint da grade, ainda que o servidor a negue. n/a fica reservado a combinações sem cenário aplicável.

                Os cenários adicionais cobrem a escolha de outro passageiro sem alterar a atribuição no banco, a tentativa do dono de atribuir a um pendente ou recusado, a leitura de status por motorista com vínculo aprovado e o encerramento do SSE na revalidação após revogar o vínculo.

                Os 403 da turma excluída reproduzem as decisões de autorização que já bloqueiam o ator por papel ou titularidade. A expectativa de 404 fica para os casos em que o recurso está indisponível. O diagnóstico do PR #120 separou essas negações das respostas 500 e da leitura de roteiro que ainda retornava 200.

                O teste de mapeamentos verifica a presença de cada GET, POST, PUT e DELETE dos controllers de operação, coleta privada, rota e posição de viagem. Testes direcionados verificam o HTTP 404 com mensagem genérica para Directions e para o histórico do antigo dono de uma turma excluída.

                ## Grade principal

                %s
                %s

                %s

                ## Viagem encerrada

                %s
                %s

                ## Turma excluída

                %s
                %s

                ## Existência de recursos

                Comparação em fixtures de teste para a identidade de outro motorista. A distinção entre 403 e 404 pode revelar que um recurso existe. Severidade baixa. No encerramento, com o motorista usando a própria turma, a falta da viagem dá 404 e a incompatibilidade da viagem com a turma dá 409. Severidade média pelo vínculo entre recursos. Uma revisão de contrato pode uniformizar a resposta quando a identidade não tem visibilidade do recurso.

                | Endpoint | ID ausente | Recurso alheio | Classificação |
                |---|---|---|---|
                %s
                | POST /rota/encerrar com a turma do próprio motorista | 404 | 409 | Média |

                Para atualizar o documento, execute a classe MatrizPermissoesPrivadas em modo fonte com Java 21 e redirecione a saída para este arquivo. A suíte verifica que as tabelas correspondem às expectativas executadas.
                """.formatted(cabecalho, linhas(Arrays.asList(Acao.values()), Situacao.NORMAL), parametros,
                cabecalho, linhas(CICLO, Situacao.ENCERRADA), cabecalho, linhas(CICLO, Situacao.EXCLUIDA), oraculo);
    }

    public static void main(String[] args) {
        System.out.print(documento());
    }
}
