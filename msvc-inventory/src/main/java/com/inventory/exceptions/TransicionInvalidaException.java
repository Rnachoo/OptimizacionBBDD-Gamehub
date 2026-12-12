package com.inventory.exceptions;

// Transición de estado no permitida o envío que cambió mientras se procesaba.
// Hereda de InventoryException; en el tramo 3 se le asigna el HTTP 409 en ApiExceptionHandler.
public class TransicionInvalidaException extends InventoryException {
    public TransicionInvalidaException(String message) {
        super(message);
    }
}