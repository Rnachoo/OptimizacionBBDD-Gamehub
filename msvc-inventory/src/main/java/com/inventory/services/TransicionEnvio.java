package com.inventory.services;

import com.inventory.models.EstadoEnvio;
import com.inventory.models.EventoEnvio;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

// Única tabla de transiciones: la usan el cambio manual y el cambio por código.
// Es una clase pura (sin Mongo ni Spring), por eso se prueba sin mocks.
public final class TransicionEnvio {

    private static final Map<EstadoEnvio, Set<EventoEnvio>> TABLA = new EnumMap<>(EstadoEnvio.class);

    static {
        TABLA.put(EstadoEnvio.PENDIENTE_DESPACHO,
                EnumSet.of(EventoEnvio.RETIRADO, EventoEnvio.CANCELADO));
        TABLA.put(EstadoEnvio.EN_TRANSPORTE,
                EnumSet.of(EventoEnvio.ENTREGADO));
        TABLA.put(EstadoEnvio.ENTREGADO,
                EnumSet.of(EventoEnvio.DEVOLUCION_INICIADA));
        TABLA.put(EstadoEnvio.DEVOLUCION_SOLICITADA,
                EnumSet.of(EventoEnvio.DEVOLUCION_RECIBIDA));
        TABLA.put(EstadoEnvio.EN_REVISION,
                EnumSet.of(EventoEnvio.REINTEGRADO, EventoEnvio.DESCARTADO));
        // Estados finales: no admiten más cambios (una devolución solo se hace una vez por envío)
        TABLA.put(EstadoEnvio.CANCELADO, EnumSet.noneOf(EventoEnvio.class));
        TABLA.put(EstadoEnvio.REINTEGRADO, EnumSet.noneOf(EventoEnvio.class));
        TABLA.put(EstadoEnvio.DESCARTADO, EnumSet.noneOf(EventoEnvio.class));
    }

    private TransicionEnvio() {
    }

    public static boolean transicionPermitida(EstadoEnvio estadoActual, EventoEnvio evento) {
        return estadoActual != null && evento != null && eventosPermitidos(estadoActual).contains(evento);
    }

    // Lo usan GET /envios/{codigo} (transiciones permitidas) y los botones del panel N3
    public static Set<EventoEnvio> eventosPermitidos(EstadoEnvio estadoActual) {
        Set<EventoEnvio> eventos = estadoActual == null ? null : TABLA.get(estadoActual);
        return eventos == null ? Set.of() : Collections.unmodifiableSet(eventos);
    }
}