package com.bevans.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limites de visitantes públicos por origem e tipo de operação.
 * Só aceita X-Real-IP quando o remetente é um proxy explicitamente confiável.
 */
public class LimiteConvitesFilter extends OncePerRequestFilter {
    private static final int LIMITE_PADRAO = 60;
    private static final int LIMITE_CONSULTA = 120;
    private static final int LIMITE_GLOBAL = 600;
    private static final int MAX_CHAVES = 5000;

    private final Clock clock;
    private final Set<String> proxiesConfiaveis;
    private final Map<String, Integer> contagens = new HashMap<>();
    private Instant inicio;
    public record Escopo(Long excursaoId,String hash) {}
    private final java.util.function.Function<HttpServletRequest,Escopo> resolver;
    private static final int LIMITE_EMERGENCIA = 6000;
    private static final int LIMITE_ORIGEM_BRUTA = 600;

    public LimiteConvitesFilter(Clock clock) {
        this(clock, Set.of());
    }

    public LimiteConvitesFilter(Clock clock, Set<String> proxies) {
        this(clock,proxies,null);
    }
    public LimiteConvitesFilter(Clock clock,Set<String> proxies,java.util.function.Function<HttpServletRequest,Escopo> resolver) {
        this.resolver=resolver==null?r->null:resolver;
        this.clock = Objects.requireNonNull(clock);
        var ips = new HashSet<String>();
        for (String proxy : proxies) {
            String ip = literalIp(proxy);
            if (ip == null) {
                throw new IllegalArgumentException("IP de proxy confiável inválido.");
            }
            ips.add(ip);
        }
        this.proxiesConfiaveis = Set.copyOf(ips);
        this.inicio = clock.instant();
    }

    /** Converte apenas endereços literais, sem DNS, listas ou nomes de host. */
    private static String literalIp(String valor) {
        if (valor == null || valor.length() > 45 || !valor.equals(valor.trim())) {
            return null;
        }
        if (valor.matches("(?:0|[1-9][0-9]{0,2})(?:\\.(?:0|[1-9][0-9]{0,2})){3}")) {
            for (String parte : valor.split("\\.")) {
                if (Integer.parseInt(parte) > 255) return null;
            }
            return valor;
        }
        if (valor.indexOf(':') < 0 || !valor.matches("[0-9a-fA-F:]+")) {
            return null;
        }
        try {
            InetAddress endereco = InetAddress.getByName(valor);
            return endereco instanceof Inet6Address ? endereco.getHostAddress() : null;
        } catch (UnknownHostException ex) {
            return null;
        }
    }

    private String origem(HttpServletRequest request) {
        String remotoBruto = Objects.toString(request.getRemoteAddr(), "unknown");
        String remoto = literalIp(remotoBruto);
        if (remoto == null) return remotoBruto;
        if (!proxiesConfiaveis.contains(remoto)) return remoto;

        Enumeration<String> cabecalhos = request.getHeaders("X-Real-IP");
        if (!cabecalhos.hasMoreElements()) return remoto;
        String primeiro = cabecalhos.nextElement();
        if (cabecalhos.hasMoreElements()) return remoto;

        String real = literalIp(primeiro);
        return real == null ? remoto : real;
    }

    static String classeIdentidade(HttpServletRequest request) {
        if(!"POST".equals(request.getMethod()))return null;
        String uri=request.getRequestURI().substring(request.getContextPath().length());
        if(uri.equals("/auth/login"))return "AUTH_LOGIN";
        if(uri.equals("/usuarios/cadastrar"))return "AUTH_CADASTRO";
        if(uri.matches("/turmas/entrar/[^/]+"))return "TURMA_CONVITE";
        if(uri.equals("/responsaveis/vinculos"))return "RESPONSAVEL_CONVITE";
        return null;
    }

    private String classe(HttpServletRequest request) {
        String identidade=classeIdentidade(request);
        if(identidade!=null)return identidade;
        String uri = request.getRequestURI().substring(request.getContextPath().length());
        // Leituras operacionais não disputam a quota de escrita/convites.
        if ("GET".equals(request.getMethod())
                && (uri.equals("/publico/excursoes/inscricao")
                    || uri.startsWith("/publico/excursoes/inscricao/")
                    || uri.startsWith("/publico/excursoes/operacao/"))) {
            return "CONSULTA";
        }
        if ("GET".equals(request.getMethod())) return "CONVITE";
        return "PADRAO";
    }

    private void renovarJanela() {
        if (!clock.instant().isBefore(inicio.plusSeconds(60))) {
            contagens.clear();
            inicio = clock.instant();
        }
    }
    private boolean abaixo(String chave,int limite) { return contagens.getOrDefault(chave,0)<limite; }
    private boolean consumir(Map<String,Integer> limites) {
        if (limites.entrySet().stream().anyMatch(e->!abaixo(e.getKey(),e.getValue()))) return false;
        long novas=limites.keySet().stream().filter(c->!contagens.containsKey(c)).count();
        if(contagens.size()+novas>MAX_CHAVES)return false;
        limites.keySet().forEach(c->contagens.merge(c,1,Integer::sum));
        return true;
    }
    // Proteção antes das consultas ao banco. A quota de emergência é compartilhada apenas dentro da classe.
    private synchronized boolean admitir(String ip,String classe) {
        renovarJanela();
        return consumir(Map.of("E|"+classe,LIMITE_EMERGENCIA,"B|"+classe+"|"+ip,LIMITE_ORIGEM_BRUTA));
    }
    private synchronized boolean permitir(String ip,String classe,Escopo escopo) {
        renovarJanela();
        int limite=switch(classe){
            case "CONSULTA" -> LIMITE_CONSULTA;
            case "AUTH_CADASTRO" -> 30;
            default -> LIMITE_PADRAO;
        };
        String grupo=classe+"|"+(escopo==null?"SEM_ESCOPO":escopo.excursaoId());
        Map<String,Integer> limites=new HashMap<>();
        limites.put("G|"+grupo,LIMITE_GLOBAL);
        limites.put("O|"+grupo+"|"+ip,limite);
        if(escopo!=null)limites.put("C|"+classe+"|"+escopo.hash(),limite);
        return consumir(limites);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "OPTIONS".equals(request.getMethod()) || (classeIdentidade(request)==null &&
                !request.getRequestURI().startsWith(request.getContextPath()+"/publico/excursoes/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
            HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        String ip=origem(request), tipo=classe(request);
        boolean admitido=admitir(ip,tipo);
        Escopo escopo=null;
        if(admitido&&classeIdentidade(request)==null){
            try{escopo=resolver.apply(request);}
            catch(org.springframework.dao.DataAccessException ex){
                HttpErrorWriter.write(request,response,503,"Consulta temporariamente indisponível.");return;
            }
        }
        if (!admitido || !permitir(ip,tipo,escopo)) {
            response.setHeader("Retry-After", "60");
            HttpErrorWriter.write(request, response, 429,
                    "Limite temporário de solicitações. Tente novamente mais tarde.");
            return;
        }
        chain.doFilter(request, response);
    }
}
