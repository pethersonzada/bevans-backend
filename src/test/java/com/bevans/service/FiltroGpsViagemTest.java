package com.bevans.service;

import com.bevans.dto.PosicaoRequest;
import com.bevans.model.PosicaoViagem;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class FiltroGpsViagemTest {
    private static final Instant INICIO = Instant.parse("2026-12-04T12:00:00Z");
    private final FiltroGpsViagem filtro = new FiltroGpsViagem();
    private final PosicaoViagem ancora = new PosicaoViagem();

    private PosicaoRequest fix(String id, double lat, long segundos, double precisao, Double velocidade) {
        return new PosicaoRequest(id, lat, -35.1, INICIO.plusSeconds(segundos), precisao, velocidade);
    }
    private void aceitar(long viagem, PosicaoViagem p, PosicaoRequest d, long recebido) {
        var validada = new RegrasGps.Validada(d, INICIO.plusSeconds(recebido), true);
        filtro.exigirAceitavel(viagem,p,validada);
        p.atualizar(viagem,d,validada.recebida());
    }
    private void rejeitar(int status, long viagem, PosicaoViagem p, PosicaoRequest d, long recebido) {
        assertEquals(status, assertThrows(ResponseStatusException.class, () ->
                aceitar(viagem,p,d,recebido)).getStatusCode().value());
    }
    private void iniciar() { aceitar(1,ancora,fix("a",-8.1,0,8,10.0),0); }

    @Test void movimentoNormalEIncertezaDePrecisao() {
        iniciar();
        aceitar(1,ancora,fix("b",-8.099,5,10,null),5);
        aceitar(1,ancora,fix("c",-8.098,10,65,22.0),10);
        assertEquals("c",ancora.getAmostraId());
    }
    @Test void rejeitaSaltoMesmoComVelocidadeDeclaradaBaixaOuAusente() {
        iniciar();
        rejeitar(422,1,ancora,fix("salto",-8.0,5,5,0.0),5);
        rejeitar(422,1,ancora,fix("salto2",-8.0001,10,5,null),10);
        assertEquals("a",ancora.getAmostraId());
        aceitar(1,ancora,fix("retorno",-8.099,15,8,10.0),15);
        assertEquals("retorno",ancora.getAmostraId());
    }
    @Test void rejeitaPrecisaoRuimEVelocidadeImpossivelAteNaPrimeiraLeitura() {
        rejeitar(422,1,ancora,fix("ruim",-8.1,0,65.01,null),0);
        rejeitar(422,1,ancora,fix("rapida",-8.1,5,5,50.01),5);
        assertNull(ancora.getObservadoEm());
        aceitar(1,ancora,fix("boa",-8.1,10,35,50.0),10);
        rejeitar(422,1,ancora,fix("ruim2",-8.1,15,5000,0.0),15);
        assertEquals("boa",ancora.getAmostraId());
    }
    @Test void recuperaAposLacunaComDuasAmostrasDistintasSemPromoverRetry() {
        iniciar();
        var primeiro = fix("novo",-8.0,31,5,null);
        rejeitar(422,1,ancora,primeiro,31);
        rejeitar(422,1,ancora,primeiro,36);
        rejeitar(409,1,ancora,fix("novo",-8.01,31,5,null),36);
        rejeitar(409,1,ancora,fix("atrasada",-8.0,30,5,null),36);
        rejeitar(429,1,ancora,fix("cedo",-8.0,32,5,null),32);
        aceitar(1,ancora,fix("confirmada",-8.0001,36,5,null),36);
        assertEquals("confirmada",ancora.getAmostraId());
    }
    @Test void recuperacaoReiniciaQuandoCandidatoExpiraOuNaoECoerente() {
        iniciar();
        rejeitar(422,1,ancora,fix("b",-8.0,31,5,null),31);
        rejeitar(422,1,ancora,fix("c",-7.9,36,5,null),36);
        rejeitar(422,1,ancora,fix("d",-7.9,66,5,null),66);
        aceitar(1,ancora,fix("e",-7.9001,71,5,null),71);
    }
    @Test void precisaoDegradadaNaoConfirmaReancoragem() {
        iniciar();
        rejeitar(422,1,ancora,fix("b",-8.0,31,5,null),31);
        rejeitar(422,1,ancora,fix("c",-8.0,36,36,null),36);
        rejeitar(422,1,ancora,fix("d",-8.0,41,5,null),41);
        aceitar(1,ancora,fix("e",-8.0,46,5,null),46);
    }
    @Test void candidatosIsoladosPorViagemEReinicioNaoPromoveSozinho() {
        iniciar();
        var outra = new PosicaoViagem();
        aceitar(2,outra,fix("a",-8.1,0,5,null),0);
        rejeitar(422,1,ancora,fix("b",-8.0,31,5,null),31);
        rejeitar(422,2,outra,fix("c",-8.0,36,5,null),36);
        var novoFiltro = new FiltroGpsViagem();
        assertEquals(422,assertThrows(ResponseStatusException.class, () ->
                novoFiltro.exigirAceitavel(1L,ancora,new RegrasGps.Validada(
                        fix("d",-8.0,36,5,null),INICIO.plusSeconds(36),true))).getStatusCode().value());
        aceitar(1,ancora,fix("e",-8.0,36,5,null),36);
        assertEquals("a",outra.getAmostraId());
    }
    @Test void distanciaHaversineTrataAntimeridianoECoordenadasIguais() {
        assertEquals(0,FiltroGpsViagem.distanciaMetros(-8,-35,-8,-35),0.001);
        assertEquals(222.39,FiltroGpsViagem.distanciaMetros(0,179.999,0,-179.999),0.1);
    }
}
