package com.gamehub.pagos;

import java.sql.SQLException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class PagosErrores {
    private static final Logger LOG = LoggerFactory.getLogger(PagosErrores.class);

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<Map<String, String>> oracle(DataAccessException error) {
        for (Throwable causa = error; causa != null; causa = causa.getCause()) {
            if (causa instanceof SQLException sql && sql.getErrorCode() >= 20030 && sql.getErrorCode() <= 20032) {
                String mensaje = sql.getMessage().lines().findFirst().orElse("Operacion de pago invalida.");
                mensaje = mensaje.replaceFirst("^ORA-\\d{5}:\\s*", "");
                return respuesta(sql.getErrorCode() == 20032 ? HttpStatus.BAD_REQUEST : HttpStatus.CONFLICT, mensaje);
            }
        }
        LOG.error("Oracle no pudo ejecutar una operacion de pagos", error);
        return respuesta(HttpStatus.SERVICE_UNAVAILABLE, "Oracle no pudo procesar la operacion.");
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HandlerMethodValidationException.class,
        HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class})
    ResponseEntity<Map<String, String>> solicitudInvalida() {
        return respuesta(HttpStatus.BAD_REQUEST, "Datos de la solicitud invalidos.");
    }

    private ResponseEntity<Map<String, String>> respuesta(HttpStatus estado, String mensaje) {
        return ResponseEntity.status(estado).body(Map.of("mensaje", mensaje));
    }
}
