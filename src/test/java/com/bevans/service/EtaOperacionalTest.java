package com.bevans.service;

import com.bevans.dto.PosicaoDTO;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EtaOperacionalTest {
    final Instant agora=Instant.parse("2026-12-04T12:00:00Z");
    final EtaOperacional.Ponto antes=new EtaOperacional.Ponto(-8.001,-35);
    final EtaOperacional.Ponto alvo=new EtaOperacional.Ponto(-8.002,-35);
    PosicaoDTO fix(String estado,Instant observado,double precisao,Double velocidade){
        return new PosicaoDTO(1L,estado,-8.0,-35.0,observado,agora,precisao,velocidade,10);
    }
    @Test void somaPernasEParadasDistintasECarregaRevisao(){
        var direto=EtaOperacional.calcular(fix("ATUALIZADA",agora,5,10.0),List.of(),alvo,"EMBARQUE",3,agora);
        var comParada=EtaOperacional.calcular(fix("ATUALIZADA",agora,5,10.0),List.of(antes),alvo,"DESEMBARQUE",4,agora);
        assertEquals(0,direto.paradasAntes());assertEquals(1,comParada.paradasAntes());
        assertEquals(222,comParada.distanciaRestanteMetros());
        assertTrue(comParada.etaMaxSegundos()>direto.etaMaxSegundos());
        assertTrue(comParada.etaMinSegundos()>direto.etaMinSegundos());
        assertEquals("DESEMBARQUE",comParada.alvo());assertEquals(4,comParada.ordemRevisao());
        assertEquals(agora,comParada.atualizadoEm());
    }
    @Test void velocidadeRealModulaPrimeiraPernaSemEtaInfinitoParado(){
        var lento=EtaOperacional.calcular(fix("ATUALIZADA",agora,5,3.0),List.of(),alvo,"EMBARQUE",0,agora);
        var rapido=EtaOperacional.calcular(fix("ATUALIZADA",agora,5,15.0),List.of(),alvo,"EMBARQUE",0,agora);
        var parado=EtaOperacional.calcular(fix("ATUALIZADA",agora,5,0.0),List.of(),alvo,"EMBARQUE",0,agora);
        assertTrue(lento.etaMinSegundos()>rapido.etaMinSegundos());
        assertTrue(lento.etaMaxSegundos()>rapido.etaMaxSegundos());
        assertEquals("MEDIA",rapido.confianca());assertEquals("BAIXA",parado.confianca());
        assertTrue(parado.etaMaxSegundos()>parado.etaMinSegundos());
        assertTrue(parado.etaMaxSegundos()<1000);
    }
    @Test void gpsExpiradoOuSemPrecisaoNaoProduzPrevisao(){
        assertNull(EtaOperacional.calcular(fix("DESATUALIZADA",agora,5,10.0),List.of(),alvo,"EMBARQUE",0,agora));
        assertNull(EtaOperacional.calcular(fix("ATUALIZADA",agora.minusSeconds(30),5,10.0),List.of(),alvo,"EMBARQUE",0,agora));
        assertNull(EtaOperacional.calcular(fix("ATUALIZADA",agora,66,10.0),List.of(),alvo,"EMBARQUE",0,agora));
        var degradado=EtaOperacional.calcular(fix("ATUALIZADA",agora.minusSeconds(20),40,null),List.of(),alvo,"EMBARQUE",0,agora);
        assertEquals("BAIXA",degradado.confianca());
        assertTrue(degradado.etaMaxSegundos()>=degradado.etaMinSegundos());
    }
}
