package com.bevans.security;

import com.bevans.controller.ColetaPrivadaController;
import com.bevans.controller.OperacaoController;
import com.bevans.controller.PosicaoViagemController;
import com.bevans.controller.RotaController;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MatrizMapeamentosPrivadosTest {
    private static final List<Class<?>> CONTROLLERS = List.of(
            OperacaoController.class, ColetaPrivadaController.class, RotaController.class, PosicaoViagemController.class);
    private static final Set<RequestMethod> VERBOS = Set.of(
            RequestMethod.GET, RequestMethod.POST, RequestMethod.PUT, RequestMethod.DELETE);

    @Test
    void todosOsMapeamentosPrivadosPossuemLinhaNaMatriz() {
        var cobertura = Arrays.stream(MatrizPermissoesPrivadas.Acao.values())
                .filter(acao -> acao != MatrizPermissoesPrivadas.Acao.ROTEIRO)
                .map(acao -> chave(acao.metodo, acao.rota))
                .collect(Collectors.toSet());
        var faltantes = new TreeSet<String>();
        for (var controller : CONTROLLERS) {
            var prefixos = caminhos(AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class));
            for (var metodo : controller.getDeclaredMethods()) {
                var mapping = AnnotatedElementUtils.findMergedAnnotation(metodo, RequestMapping.class);
                if (mapping == null) continue;
                for (var verbo : mapping.method()) {
                    if (!VERBOS.contains(verbo)) continue;
                    for (var prefixo : prefixos) {
                        for (var caminho : caminhos(mapping)) {
                            var rota = chave(verbo.name(), prefixo + "/" + caminho);
                            if (!cobertura.contains(rota)) faltantes.add(rota);
                        }
                    }
                }
            }
        }
        try {
            assertTrue(faltantes.isEmpty(), () -> "Mapeamentos sem cobertura na matriz: " + faltantes);
        } catch (AssertionError erro) {
            System.out.println("::error title=Mutação de mapeamento::" + erro.getMessage());
            throw erro;
        }
    }

    private static String[] caminhos(RequestMapping mapping) {
        if (mapping == null || mapping.path().length == 0) return new String[]{""};
        return mapping.path();
    }

    private static String chave(String metodo, String caminho) {
        // A matriz cobre o tipo VIAGEM e usa o sentido IDA como representante do segmento variável.
        var rota = caminho.replace("/{tipo}/", "/VIAGEM/").replace("{sentido}", "IDA")
                .replaceAll("\\{[^/{}]+}", "{id}").replaceAll("/+", "/").replaceFirst("/$", "");
        return metodo + " " + rota;
    }
}
