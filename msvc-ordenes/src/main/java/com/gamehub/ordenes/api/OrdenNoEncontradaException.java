package com.gamehub.ordenes.api;

final class OrdenNoEncontradaException extends RuntimeException {

    OrdenNoEncontradaException(long id) {
        super("No se encontró la orden " + id + ".");
    }
}
