package com.inventory.models;

import java.util.Arrays;
import java.util.Optional;

// Un evento es lo que "pasa" con el envío; cada uno lleva a un estado destino.
// porCodigo = true: lo puede disparar el escaneo simulado del transportista.
// porCodigo = false: es una decisión humana (cancelar, o reintegrar/descartar tras inspeccionar)
public enum EventoEnvio {
    RETIRADO(EstadoEnvio.EN_TRANSPORTE, true),
    ENTREGADO(EstadoEnvio.ENTREGADO, true),
    CANCELADO(EstadoEnvio.CANCELADO, false),
    DEVOLUCION_INICIADA(EstadoEnvio.DEVOLUCION_SOLICITADA, true),
    DEVOLUCION_RECIBIDA(EstadoEnvio.EN_REVISION, true),
    REINTEGRADO(EstadoEnvio.REINTEGRADO, false),
    DESCARTADO(EstadoEnvio.DESCARTADO, false);

    private final EstadoEnvio destino;
    private final boolean porCodigo;

    EventoEnvio(EstadoEnvio destino, boolean porCodigo) {
        this.destino = destino;
        this.porCodigo = porCodigo;
    }

    public EstadoEnvio getDestino() {
        return destino;
    }

    public boolean isPorCodigo() {
        return porCodigo;
    }

    // Para el cambio manual: el usuario envía el estado al que quiere llegar
    public static Optional<EventoEnvio> paraDestino(EstadoEnvio estado) {
        return Arrays.stream(values()).filter(e -> e.destino == estado).findFirst();
    }
}