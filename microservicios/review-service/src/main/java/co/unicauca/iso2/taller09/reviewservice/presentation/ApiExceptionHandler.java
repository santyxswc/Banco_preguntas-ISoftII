package co.unicauca.iso2.taller09.reviewservice.presentation;

import co.unicauca.iso2.taller09.common.logging.LogSanitizer;
import co.unicauca.iso2.taller09.reviewservice.domain.exception.ReviewException;
import co.unicauca.iso2.taller09.reviewservice.presentation.dto.ErrorResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Traduce los errores de negocio y de formato a respuestas JSON con el código HTTP correcto. */
@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    public static final String MENSAJE_SOLICITUD_INVALIDA =
            "Solicitud inválida: revise el formato del cuerpo y de los parámetros";

    @ExceptionHandler(ReviewException.class)
    public ResponseEntity<ErrorResponse> handleReview(ReviewException e) {
        HttpStatus status = switch (e.getType()) {
            case VALIDATION -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case CONFLICT -> HttpStatus.CONFLICT;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(ErrorResponse.of(e.getType().name(), e.getMessage()));
    }

    /**
     * Errores de parseo del cuerpo o de los parámetros. El detalle de la excepción nombra clases
     * y campos internos, así que se deja en el log y al cliente se le da un mensaje genérico.
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception e) {
        log.warn("Solicitud inválida ({}): {}", e.getClass().getSimpleName(), LogSanitizer.clean(e.getMessage()));
        return ResponseEntity.badRequest().body(ErrorResponse.of("VALIDATION", MENSAJE_SOLICITUD_INVALIDA));
    }
}
