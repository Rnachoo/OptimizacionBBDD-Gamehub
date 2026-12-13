package com.inventory.services;

import com.inventory.models.EstadoEnvio;
import com.inventory.models.EventoEnvio;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

public class TransicionEnvioTest {

    // Todas las transiciones válidas; cualquier otra combinación debe rechazarse
    private static final Map<EstadoEnvio, Set<EventoEnvio>> VALIDAS = Map.of(
            EstadoEnvio.PENDIENTE_DESPACHO, Set.of(EventoEnvio.RETIRADO, EventoEnvio.CANCELADO),
            EstadoEnvio.EN_TRANSPORTE, Set.of(EventoEnvio.ENTREGADO),
            EstadoEnvio.ENTREGADO, Set.of(EventoEnvio.DEVOLUCION_INICIADA),
            EstadoEnvio.DEVOLUCION_SOLICITADA, Set.of(EventoEnvio.DEVOLUCION_RECIBIDA),
            EstadoEnvio.EN_REVISION, Set.of(EventoEnvio.REINTEGRADO, EventoEnvio.DESCARTADO));

    @ParameterizedTest(name = "{0} + {1} es una transición válida")
    @CsvSource({
            "PENDIENTE_DESPACHO, RETIRADO",
            "PENDIENTE_DESPACHO, CANCELADO",
            "EN_TRANSPORTE, ENTREGADO",
            "ENTREGADO, DEVOLUCION_INICIADA",
            "DEVOLUCION_SOLICITADA, DEVOLUCION_RECIBIDA",
            "EN_REVISION, REINTEGRADO",
            "EN_REVISION, DESCARTADO"
    })
    @DisplayName("Debe permitir las transiciones de la tabla")
    public void shouldAllowValidTransitions(EstadoEnvio estado, EventoEnvio evento) {
        assertThat(TransicionEnvio.transicionPermitida(estado, evento)).isTrue();
    }

    @ParameterizedTest(name = "{0} + {1} es una transición inválida")
    @CsvSource({
            // Despacho y entrega
            "PENDIENTE_DESPACHO, ENTREGADO",
            "EN_TRANSPORTE, CANCELADO",
            "EN_TRANSPORTE, RETIRADO",
            "ENTREGADO, ENTREGADO",
            "ENTREGADO, CANCELADO",
            "CANCELADO, RETIRADO",
            // Devoluciones
            "PENDIENTE_DESPACHO, DEVOLUCION_INICIADA",
            "EN_TRANSPORTE, DEVOLUCION_INICIADA",
            "CANCELADO, DEVOLUCION_INICIADA",
            "ENTREGADO, DEVOLUCION_RECIBIDA",
            "ENTREGADO, REINTEGRADO",
            "DEVOLUCION_SOLICITADA, REINTEGRADO",
            "DEVOLUCION_SOLICITADA, DESCARTADO",
            "DEVOLUCION_SOLICITADA, DEVOLUCION_INICIADA",
            "EN_REVISION, DEVOLUCION_RECIBIDA",
            "REINTEGRADO, DEVOLUCION_INICIADA",
            "DESCARTADO, DEVOLUCION_INICIADA",
            "REINTEGRADO, DESCARTADO",
            "DESCARTADO, REINTEGRADO"
    })
    @DisplayName("Debe rechazar saltarse estados, repetir eventos y devolver dos veces un envío")
    public void shouldRejectInvalidTransitions(EstadoEnvio estado, EventoEnvio evento) {
        assertThat(TransicionEnvio.transicionPermitida(estado, evento)).isFalse();
    }

    @Test
    @DisplayName("Debe permitir solo las 7 transiciones de la tabla entre todas las combinaciones")
    public void shouldAllowExactlyTheTableCombinations() {
        int validas = 0;
        for (EstadoEnvio estado : EstadoEnvio.values()) {
            for (EventoEnvio evento : EventoEnvio.values()) {
                boolean esperada = VALIDAS.getOrDefault(estado, Set.of()).contains(evento);
                assertThat(TransicionEnvio.transicionPermitida(estado, evento))
                        .as(estado + " + " + evento)
                        .isEqualTo(esperada);
                if (esperada) {
                    validas++;
                }
            }
        }
        assertThat(validas).isEqualTo(7);
    }

    @Test
    @DisplayName("Los estados finales no deben admitir ningún evento")
    public void shouldHaveNoEventsFromFinalStates() {
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.CANCELADO)).isEmpty();
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.REINTEGRADO)).isEmpty();
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.DESCARTADO)).isEmpty();
    }

    @Test
    @DisplayName("Debe rechazar valores nulos sin lanzar excepción")
    public void shouldRejectNulls() {
        assertThat(TransicionEnvio.transicionPermitida(null, EventoEnvio.RETIRADO)).isFalse();
        assertThat(TransicionEnvio.transicionPermitida(EstadoEnvio.PENDIENTE_DESPACHO, null)).isFalse();
        assertThat(TransicionEnvio.eventosPermitidos(null)).isEmpty();
    }

    @Test
    @DisplayName("Debe listar los eventos permitidos desde cada estado con salida")
    public void shouldListAllowedEvents() {
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.PENDIENTE_DESPACHO))
                .containsExactlyInAnyOrder(EventoEnvio.RETIRADO, EventoEnvio.CANCELADO);
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.EN_TRANSPORTE))
                .containsExactly(EventoEnvio.ENTREGADO);
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.ENTREGADO))
                .containsExactly(EventoEnvio.DEVOLUCION_INICIADA);
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.DEVOLUCION_SOLICITADA))
                .containsExactly(EventoEnvio.DEVOLUCION_RECIBIDA);
        assertThat(TransicionEnvio.eventosPermitidos(EstadoEnvio.EN_REVISION))
                .containsExactlyInAnyOrder(EventoEnvio.REINTEGRADO, EventoEnvio.DESCARTADO);
    }

    @Test
    @DisplayName("Cada evento debe llevar a su estado destino")
    public void shouldMapEventsToTargetStates() {
        assertThat(EventoEnvio.RETIRADO.getDestino()).isEqualTo(EstadoEnvio.EN_TRANSPORTE);
        assertThat(EventoEnvio.ENTREGADO.getDestino()).isEqualTo(EstadoEnvio.ENTREGADO);
        assertThat(EventoEnvio.CANCELADO.getDestino()).isEqualTo(EstadoEnvio.CANCELADO);
        assertThat(EventoEnvio.DEVOLUCION_INICIADA.getDestino()).isEqualTo(EstadoEnvio.DEVOLUCION_SOLICITADA);
        assertThat(EventoEnvio.DEVOLUCION_RECIBIDA.getDestino()).isEqualTo(EstadoEnvio.EN_REVISION);
        assertThat(EventoEnvio.REINTEGRADO.getDestino()).isEqualTo(EstadoEnvio.REINTEGRADO);
        assertThat(EventoEnvio.DESCARTADO.getDestino()).isEqualTo(EstadoEnvio.DESCARTADO);
    }

    @Test
    @DisplayName("Solo el escaneo del transportista puede disparar eventos por código; reintegrar, descartar y cancelar son manuales")
    public void shouldAllowOnlyScanEventsByCode() {
        assertThat(Arrays.stream(EventoEnvio.values()).filter(EventoEnvio::isPorCodigo))
                .containsExactlyInAnyOrder(EventoEnvio.RETIRADO, EventoEnvio.ENTREGADO,
                        EventoEnvio.DEVOLUCION_INICIADA, EventoEnvio.DEVOLUCION_RECIBIDA);
        assertThat(EventoEnvio.CANCELADO.isPorCodigo()).isFalse();
        assertThat(EventoEnvio.REINTEGRADO.isPorCodigo()).isFalse();
        assertThat(EventoEnvio.DESCARTADO.isPorCodigo()).isFalse();
    }

    @Test
    @DisplayName("El cambio manual debe encontrar un único evento por estado destino")
    public void shouldFindOneEventPerTargetState() {
        for (EventoEnvio evento : EventoEnvio.values()) {
            assertThat(EventoEnvio.paraDestino(evento.getDestino())).contains(evento);
        }
        // Nadie "llega" a PENDIENTE_DESPACHO: es el estado inicial
        assertThat(EventoEnvio.paraDestino(EstadoEnvio.PENDIENTE_DESPACHO)).isEmpty();
    }
}