package com.gamehub.ordenes.checkout;

import org.springframework.http.HttpStatus;

final class FalloCheckout extends RuntimeException {

    private final HttpStatus estado;
    private final boolean indeterminado;

    FalloCheckout(HttpStatus estado, String mensaje, boolean indeterminado) {
        super(mensaje);
        this.estado = estado;
        this.indeterminado = indeterminado;
    }

    HttpStatus estado() {
        return estado;
    }

    boolean indeterminado() {
        return indeterminado;
    }
}
