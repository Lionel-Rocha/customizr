package top.customizr.system.controllers;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Leva pra tela o motivo escrito nos erros do proprio sistema ("Tem uma parede no caminho", "Esse nome já está em
 * uso"). O padrao do Spring mandava so "Bad Request". Outros erros seguem no padrao, sem detalhes internos.
 */
@RestControllerAdvice
public class ErrorMessages {

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handle(ResponseStatusException ex, HttpServletRequest request) {
        int code = ex.getStatusCode().value();
        HttpStatus known = HttpStatus.resolve(code);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", code);
        body.put("error", known == null ? "Error" : known.getReasonPhrase());
        if (ex.getReason() != null && code < 500) body.put("message", ex.getReason());
        body.put("path", request.getRequestURI());
        return ResponseEntity.status(ex.getStatusCode()).headers(ex.getHeaders())
                .contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
