package com.inventory.services;

import com.inventory.models.EstadoEnvio;
import com.inventory.models.EventoEnvio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

public class TransicionEnvioTest {

    @ParameterizedTest(name = "{0} + {1} es una transición válida")
    @CsvSource({
            "PENDIENTE_DESPACHO, RETIRADO",
            "PENDIENTE_DESPACHO, CANCELADO",
            "EN_TRANSPORTE, ENTREGADO"
    })
    @DisplayName("Debe permitir las transiciones de la tabla")
    public void shouldAllowValidTransitions(EstadoEnvio estado, EventoEnvio evento) {
        assertThat(TransicionEnvio.transicionPermitida(estado, evento)).isTrue();
    }

    @ParameterizedTest(name = "{0} + {1} es una transición inválida")
    @CsvSource({
            "PENDIENTE_DESPACHO, ENTREGADO",
            "EN_TRANSPORTE, RETIRADO",
            "EN_TRANSPORTE, CANCELADO",
            "ENTREGADO, RETIRADO",
            "ENTREGADO, ENTREGADO",
            "ENTREGADO, CANCELADO",
            "CANCELADO, RETIRADO",
            "CANCELADO, ENTREGADO",
            "CANCELADO, CANCELADO"
    })
    @DisplayName("Debe rechazar cancelar en tránsito, entregar dos veces y saltarse estados")
    public void shouldRejectInvalidTransitions(EstadoEnvio estado, EventoEnvio evento) {
        assertThat(TransicionEnvio.transicionPermitida(estado, evento)).isFalse();
    }

    @Test
    @DisplayName("La tabla debe tener exactamente 3 transiciones válidas de las 12 combinaciones")
    public void shouldHaveExactlyThreeValidCombinations() {
        int validas = 0;
        for (EstadoEnvio estado : EstadoEnvio.values()) {
            for (EventoEnvio evento : EventoEnvio.values()) {
                if (TransicionEnvio.transicionPermitida(estado, evento)) {
                    validas++;
                }
            }
        }
        assertThat(validas).isEqualTo(3);
    }

    @Test
    @DisplayName("Debe rechazar valores nulos sin lanzar excepción")
    public void shouldRejectNulls() {
        assertThat(TransicionEnvio.transicionPermitida(null, EventoEnvio.RETIRADO)).isFalse();
        assertThat(TransicionEnvio.transicionPermitida(EstadoEnvio.PENDIENTE_DESPACHO, null)).isFalse();
        assertThat(TransicionEnvio.eventosPermitidos(null)).isEmpty();
    }

    @Test
    @DisplayName("Debe listar los eventos permitidos desde cada estado")
    public void shouldListAllowedEvents() {
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.PENDIENTE_DESPACHO))
                .containsExactlyInAnyOrder(EventoEnvio.RETIRADO, EventoEnvio.CANCELADO);
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.EN_TRANSPORTE))
                .containsExactly(EventoEnvio.ENTREGADO);
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.ENTREGADO)).isEmpty();
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.CANCELADO)).isEmpty();
    }

    @Test
    @DisplayName("Cada evento debe llevar a su estado destino y solo RETIRADO y ENTREGADO valen por código")
    public void shouldMapEventsToTargetStates() {
        assertThat(EventoEnvio.RETIRADO.getDestino()).isEqualTo(EstadoEnvio.EN_TRANSPORTE);
        assertThat(EventoEnvio.ENTREGADO.getDestino()).isEqualTo(EstadoEnvio.ENTREGADO);
        assertThat(EventoEnvio.CANCELADO.getDestino()).isEqualTo(EstadoEnvio.CANCELADO);

        assertThat(EventoEnvio.RETIRADO.isPorCodigo()).isTrue();
        assertThat(EventoEnvio.ENTREGADO.isPorCodigo()).isTrue();
        assertThat(EventoEnvio.CANCELADO.isPorCodigo()).isFalse();
    }

    @Test
    @DisplayName("El cambio manual debe encontrar el evento que lleva al estado pedido")
    public void shouldFindEventForTargetState() {
        assertThat(EventoEnvio.paraDestino(EstadoEnvio.EN_TRANSPORTE)).contains(EventoEnvio.RETIRADO);
        assertThat(EventoEnvio.paraDestino(EstadoEnvio.CANCELADO)).contains(EventoEnvio.CANCELADO);
        // Nadie "llega" a PENDIENTE_DESPACHO: es el estado inicial
        assertThat(EventoEnvio.paraDestino(EstadoEnvio.PENDIENTE_DESPACHO)).isEmpty();
    }
}