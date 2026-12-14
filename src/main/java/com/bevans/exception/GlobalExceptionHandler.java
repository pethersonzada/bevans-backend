
package com.bevans.exception;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;

import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log =
            LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private ResponseEntity<Object> resposta(
            HttpStatus status,
            String mensagem,
            WebRequest request
    ) {
        Map<String, Object> body = new LinkedHashMap<>();

        body.put("timestamp", LocalDateTime.now());
        body.put("status", status.value());
        body.put("erro", mensagem);
        body.put("mensagem", mensagem);
        body.put(
                "caminho",
                request.getDescription(false).replace("uri=", "")
        );

        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> acessoNegado(
            AccessDeniedException ex,
            WebRequest request
    ) {
        if(Boolean.TRUE.equals(request.getAttribute(com.bevans.security.AccessPolicy.TURMA_INDISPONIVEL,WebRequest.SCOPE_REQUEST)))
            return resposta(HttpStatus.NOT_FOUND,"Recurso indisponível.",request);
        return resposta(
                HttpStatus.FORBIDDEN,
                "Acesso negado ao recurso.",
                request
        );
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Object> naoAutenticado(
            AuthenticationException ex,
            WebRequest request
    ) {
        return resposta(
                HttpStatus.UNAUTHORIZED,
                "Autenticação obrigatória.",
                request
        );
    }

    @ExceptionHandler({
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            org.springframework.web.method.annotation.HandlerMethodValidationException.class
    })
    public ResponseEntity<Object> requisicaoInvalida(
            Exception ex,
            WebRequest request
    ) {
        return resposta(
                HttpStatus.BAD_REQUEST,
                "Parâmetro ou corpo da requisição inválido.",
                request
        );
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Object> metodoNaoPermitido(
            HttpRequestMethodNotSupportedException ex,
            WebRequest request
    ) {
        return resposta(
                HttpStatus.METHOD_NOT_ALLOWED,
                "Método HTTP não permitido para este endpoint.",
                request
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Object> argumentoInvalido(
            IllegalArgumentException ex,
            WebRequest request
    ) {
        return resposta(
                HttpStatus.BAD_REQUEST,
                "Dados da requisição inválidos. Revise os campos informados.",
                request
        );
    }

    @ExceptionHandler({TurmaComRotaAtivaException.class, CapacidadeException.class, SolicitacaoConflictException.class})
    public ResponseEntity<Object> turmaComRotaAtiva(
            RuntimeException ex,
            WebRequest request
    ) {
        return resposta(
                HttpStatus.CONFLICT,
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(RecursoNaoEncontradoException.class)
    public ResponseEntity<Object> recursoNaoEncontrado(
            RecursoNaoEncontradoException ex,
            WebRequest request
    ) {
        return resposta(
                HttpStatus.NOT_FOUND,
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler(ConflitoException.class)
    public ResponseEntity<Object> conflito(
            ConflitoException ex, WebRequest request) {
        return resposta(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    @ExceptionHandler(EndpointLegadoException.class)
    public ResponseEntity<Object> endpointLegado(
            EndpointLegadoException ex,
            WebRequest request
    ) {
        return resposta(HttpStatus.GONE, ex.getMessage(), request);
    }

    @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
    public ResponseEntity<Object> camposInvalidos(org.springframework.web.bind.MethodArgumentNotValidException ex, WebRequest request) {
        var resultado = resposta(HttpStatus.BAD_REQUEST, "Revise os campos informados.", request);
        Map<String, Object> body = new LinkedHashMap<>();
        if (resultado.getBody() instanceof Map<?, ?> campos) campos.forEach((k,v) -> body.put(String.valueOf(k), v));
        var erros = new LinkedHashMap<String, String>();
        ex.getBindingResult().getFieldErrors().forEach(erro -> erros.putIfAbsent(erro.getField(), "Valor inválido."));
        body.put("campos", erros);
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(body);
    }

    @ExceptionHandler(jakarta.validation.ConstraintViolationException.class)
    public ResponseEntity<Object> restricaoInvalida(jakarta.validation.ConstraintViolationException ex, WebRequest request) {
        return resposta(HttpStatus.BAD_REQUEST, "Parâmetros inválidos. Revise os campos informados.", request);
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<Object> integridade(org.springframework.dao.DataIntegrityViolationException ex, WebRequest request) {
        return resposta(HttpStatus.CONFLICT, "A alteração conflita com dados existentes ou vínculos do recurso.", request);
    }

    @ExceptionHandler({org.springframework.dao.OptimisticLockingFailureException.class,jakarta.persistence.OptimisticLockException.class})
    public ResponseEntity<Object> versaoConcorrente(Exception ex,WebRequest request) {
        var resultado=resposta(HttpStatus.CONFLICT,"Os dados foram alterados por outra operação. Atualize antes de tentar novamente.",request);
        var campos=new LinkedHashMap<Object,Object>((Map<?,?>)resultado.getBody());
        campos.put("codigo","VERSAO_CONCORRENTE");
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body(campos);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> erroInterno(
            Exception ex,
            WebRequest request
    ) {
        String correlacao = java.util.UUID.randomUUID().toString();
        // Registre a origem da falha sem mensagens, causas ou valores da requisição.
        // O Throwable original pode conter tokens, SQL com valores ou dados pessoais.
        String pilha = java.util.Arrays.stream(ex.getStackTrace())
                .limit(24)
                .map(frame -> frame.getClassName() + "." + frame.getMethodName()
                        + ":" + frame.getLineNumber())
                .collect(java.util.stream.Collectors.joining("\n  em "));
        log.error("Erro interno; correlacao={}; tipo={}; pilha=\n  em {}",
                correlacao, ex.getClass().getSimpleName(), pilha);
        ResponseEntity<Object> resposta = resposta(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Erro interno do servidor.",
                request
        );
        return ResponseEntity.status(resposta.getStatusCode())
                .contentType(MediaType.APPLICATION_JSON).header("X-Correlation-Id", correlacao).body(resposta.getBody());
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<Object> statusDeDominio(org.springframework.web.server.ResponseStatusException ex, WebRequest request) {
        var resultado=resposta(HttpStatus.valueOf(ex.getStatusCode().value()), ex.getReason()==null?"Recurso indisponível.":ex.getReason(), request);
        if(ex instanceof ConflitoOperacionalException conflito && resultado.getBody() instanceof Map<?,?> body){
            var campos=new LinkedHashMap<Object,Object>(body);campos.put("codigo",conflito.getCodigo());
            return ResponseEntity.status(resultado.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(campos);
        }
        return ResponseEntity.status(resultado.getStatusCode()).headers(resultado.getHeaders())
                .headers(ex.getHeaders()).contentType(MediaType.APPLICATION_JSON).body(resultado.getBody());
    }
}
