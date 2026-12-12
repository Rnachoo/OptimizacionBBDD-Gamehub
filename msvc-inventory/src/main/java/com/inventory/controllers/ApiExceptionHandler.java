package com.inventory.controllers;

import com.inventory.exceptions.InventoryException;
import com.inventory.exceptions.TransicionInvalidaException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleMethodArgumentNotValidException(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new HashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.put(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return ResponseEntity.badRequest().body(errors);
    }

    // Reglas de negocio (stock insuficiente, inventario inexistente, etc.)
    @ExceptionHandler(InventoryException.class)
    public ResponseEntity<Map<String, String>> handleInventoryException(InventoryException ex) {
        String mensaje = ex.getMessage() == null ? "Error de inventario" : ex.getMessage();
        HttpStatus status = mensaje.toLowerCase().contains("no encontrado")
                ? HttpStatus.NOT_FOUND : HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status).body(Map.of("mensaje", mensaje));
    }

    // Transición de envío no permitida o repetida: conflicto con el estado actual, no se toca el stock.
    // Spring elige este handler antes que el de InventoryException porque es más específico
    @ExceptionHandler(TransicionInvalidaException.class)
    public ResponseEntity<Map<String, String>> handleTransicionInvalida(TransicionInvalidaException ex) {
        String mensaje = ex.getMessage() == null ? "Transición de envío no permitida" : ex.getMessage();
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("mensaje", mensaje));
    }

    // Cuerpo mal formado o un valor que no existe (por ejemplo un estado o evento inexistente)
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, String>> handleSolicitudInvalida(Exception ex) {
        return ResponseEntity.badRequest().body(Map.of("mensaje",
                "Solicitud inválida: revisa el formato del cuerpo o de los parámetros (por ejemplo, un estado o evento que no existe)"));
    }
}