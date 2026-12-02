package com.bevans.security;

import com.bevans.repository.ConviteExcursaoRepository;
import com.bevans.repository.CredencialInscricaoExcursaoRepository;
import com.bevans.service.TokensExcursao;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.util.function.Function;

/** Resolve apenas escopos existentes: um cabeçalho arbitrário não cria orçamento próprio. */
@Component
public class EscopoLimiteConvite implements Function<HttpServletRequest, LimiteConvitesFilter.Escopo> {
    private final ConviteExcursaoRepository convites;
    private final CredencialInscricaoExcursaoRepository credenciais;
    private final Clock clock;
    public EscopoLimiteConvite(ConviteExcursaoRepository convites, CredencialInscricaoExcursaoRepository credenciais, Clock clock) {
        this.convites=convites; this.credenciais=credenciais; this.clock=clock;
    }
    private String hash(HttpServletRequest r,String nome) {
        var valores=r.getHeaders(nome);
        if (valores==null||!valores.hasMoreElements()) return null;
        String token=valores.nextElement();
        if (valores.hasMoreElements()) return null;
        try { return TokensExcursao.hash(token); } catch (IllegalArgumentException ex) { return null; }
    }
    @Override public LimiteConvitesFilter.Escopo apply(HttpServletRequest r) {
        var agora=clock.instant();
        String inscricao=hash(r,"X-Inscricao");
        if (inscricao!=null) {
            var id=credenciais.escopoVigente(inscricao,agora);
            if (id.isPresent()) return new LimiteConvitesFilter.Escopo(id.get(),inscricao);
        }
        String convite=hash(r,"X-Convite");
        if (convite!=null) {
            var id=convites.escopoVigente(convite,agora);
            if (id.isPresent()) return new LimiteConvitesFilter.Escopo(id.get(),convite);
        }
        return null;
    }
}
