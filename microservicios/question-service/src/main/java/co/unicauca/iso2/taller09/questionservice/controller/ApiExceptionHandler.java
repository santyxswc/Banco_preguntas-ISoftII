package co.unicauca.iso2.taller09.questionservice.controller;

import co.unicauca.iso2.taller09.questionservice.domain.QuestionException;
import co.unicauca.iso2.taller09.common.logging.LogSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.LinkedHashMap;
import java.util.Map;

/** Traduce los errores de negocio a respuestas JSON con el código HTTP correcto. */
@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    public static final String MENSAJE_SOLICITUD_INVALIDA =
            "Solicitud inválida: revise el formato del cuerpo y de los parámetros";

    @ExceptionHandler(QuestionException.class)
    public ResponseEntity<Map<String, Object>> handle(QuestionException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", e.httpStatus());
        body.put("message", e.getMessage());
        if (!e.errors().isEmpty()) {
            body.put("errors", e.errors());
        }
        return ResponseEntity.status(e.httpStatus()).body(body);
    }

    /**
     * Errores de parseo del cuerpo o de los parámetros. El detalle de la excepción nombra clases
     * y campos internos, así que se deja en el log y al cliente se le da un mensaje genérico.
     */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String, Object>> badRequest(Exception e) {
        log.warn("Solicitud inválida ({}): {}", e.getClass().getSimpleName(), LogSanitizer.clean(e.getMessage()));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("status", 400, "message", MENSAJE_SOLICITUD_INVALIDA));
    }
}
