package com.gamehub.ordenes.api;

import com.gamehub.ordenes.api.dto.ErrorRespuesta;
import io.swagger.v3.oas.annotations.Hidden;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.sql.SQLException;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorRespuesta manejarCuerpoInvalido(MethodArgumentNotValidException ex) {
        String mensaje = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .orElse("Revisa los campos de la solicitud.");
        return new ErrorRespuesta(mensaje);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorRespuesta manejarJsonInvalido() {
        return new ErrorRespuesta("Envía un cuerpo JSON válido.");
    }

    @ExceptionHandler({
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HandlerMethodValidationException.class
    })
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorRespuesta manejarParametroInvalido() {
        return new ErrorRespuesta("Revisa los parámetros requeridos y sus valores.");
    }

    @ExceptionHandler(CannotCreateTransactionException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorRespuesta manejarOracleNoDisponible() {
        return new ErrorRespuesta("No se pudo conectar con Oracle. Revisa la configuración y la disponibilidad de la base.");
    }

    @Hidden
    @ExceptionHandler(OrdenNoEncontradaException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorRespuesta manejarOrdenNoEncontrada(OrdenNoEncontradaException ex) {
        return new ErrorRespuesta(ex.getMessage());
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorRespuesta> manejarErrorOracle(DataAccessException ex) {
        if (ex.getRootCause() instanceof SQLException sql) {
            String mensaje = switch (sql.getErrorCode()) {
                case 1438 -> "Uno de los valores numéricos supera el límite admitido por Oracle.";
                case 2290 -> "El valor indicado incumple una restricción de Oracle.";
                case 20011 -> "No se puede registrar una orden sin ítems.";
                case 20012 -> "Las cantidades de los ítems deben ser mayores a cero.";
                case 20013, 20014 -> "El cambio de estado no cumple las reglas de Oracle.";
                case 20016 -> "Los datos de la orden no cumplen las reglas de Oracle.";
                case 20015 -> "El número de días indicado no es válido para la cancelación.";
                case 20017 -> "El subtotal no coincide con el total de los ítems.";
                case 2291 -> "El usuario o uno de los productos no existe en Oracle.";
                default -> null;
            };
            if (mensaje != null) {
                return ResponseEntity.badRequest().body(new ErrorRespuesta(mensaje));
            }
        }
        return manejarFalloOracle(ex);
    }

    @ExceptionHandler(TransactionSystemException.class)
    public ResponseEntity<ErrorRespuesta> manejarFalloOracle(RuntimeException ex) {
        LOG.error("Falló una operación de órdenes en Oracle", ex);
        return ResponseEntity.internalServerError().body(new ErrorRespuesta("No se pudo completar la operación en Oracle."));
    }
}
