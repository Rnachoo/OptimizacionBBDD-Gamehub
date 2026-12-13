package com.gamehub.ordenes.checkout;

import com.gamehub.ordenes.api.ApiExceptionHandler;
import com.gamehub.ordenes.api.CheckoutController;
import com.gamehub.ordenes.api.dto.OrdenDtos.OrdenResumen;
import com.gamehub.ordenes.checkout.ServiciosCheckout.Reserva;
import com.gamehub.ordenes.oracle.OrdenesOracle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CheckoutTest {

    private static final String RUTA = "/api/v1/checkout";
    private static final String COMPRA = """
            {"userId":42,"medioPago":"DEBITO","simularRechazoPago":%s,"items":[
                {"productId":1,"cantidad":2,"precioUnitario":900.00},
                {"productId":2,"cantidad":1,"precioUnitario":1000.50}
            ]}
            """;
    private static final Reserva RATON = new Reserva(1, 2, "mongo-1");
    private static final Reserva NOTEBOOK = new Reserva(2, 1, "mongo-2");

    private final OrdenesOracle ordenes = mock(OrdenesOracle.class);
    private final ServiciosCheckout servicios = mock(ServiciosCheckout.class);
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.standaloneSetup(new CheckoutController(new CheckoutService(ordenes, servicios)))
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }

    @Test
    void completaLaCompraYDevuelveElCodigoDeSeguimiento() throws Exception {
        simularCompraHastaPago();
        when(servicios.confirmar(RATON, 101)).thenReturn("GH-101");
        when(servicios.confirmar(NOTEBOOK, 101)).thenReturn("GH-101");

        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON).content(COMPRA.formatted(false)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultado").value("EXITOSO"))
                .andExpect(jsonPath("$.orderId").value(101))
                .andExpect(jsonPath("$.pagoId").value(90))
                .andExpect(jsonPath("$.codigoSeguimiento").value("GH-101"))
                .andExpect(jsonPath("$.pasos.length()").value(8))
                .andExpect(jsonPath("$.pasos[0].motor").value("MONGODB"))
                .andExpect(jsonPath("$.pasos[7].paso").value("PAGAR_ORDEN"));

        var pasos = inOrder(servicios, ordenes);
        pasos.verify(servicios).reservar(1, 2);
        pasos.verify(servicios).reservar(2, 1);
        pasos.verify(ordenes).registrar(any());
        pasos.verify(servicios).registrarPago(eq(101L), argThat(importe -> importe.compareTo(new BigDecimal("2800.50")) == 0), eq("DEBITO"));
        pasos.verify(servicios).aprobarPago(90);
        pasos.verify(servicios).confirmar(RATON, 101);
        pasos.verify(servicios).confirmar(NOTEBOOK, 101);
        pasos.verify(ordenes).cambiarEstado(101, "PAGADA");
        verify(servicios, never()).rechazarPago(anyLong());
    }

    @Test
    void liberaLaPrimeraReservaSiElSegundoProductoNoTieneStock() throws Exception {
        when(servicios.reservar(1, 2)).thenReturn(RATON);
        when(servicios.reservar(2, 1)).thenThrow(conflicto("Stock insuficiente."));

        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON).content(COMPRA.formatted(false)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.orderId").doesNotExist())
                .andExpect(jsonPath("$.pasos[1].resultado").value("FALLIDO"))
                .andExpect(jsonPath("$.pasos[2].paso").value("LIBERAR_STOCK"));

        verify(servicios).liberar(RATON);
        verifyNoInteractions(ordenes);
    }

    @Test
    void rechazoSimuladoLiberaLasReservasRechazaElPagoYCancelaLaOrden() throws Exception {
        simularCompraHastaPago();

        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON).content(COMPRA.formatted(true)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.pagoId").value(90))
                .andExpect(jsonPath("$.pasos[4].paso").value("APROBAR_PAGO"))
                .andExpect(jsonPath("$.pasos[4].resultado").value("FALLIDO"))
                .andExpect(jsonPath("$.pasos[8].paso").value("CANCELAR_ORDEN"));

        verify(servicios, never()).aprobarPago(anyLong());
        verify(servicios).liberar(RATON);
        verify(servicios).liberar(NOTEBOOK);
        verify(servicios).rechazarPago(90);
        verify(ordenes).cambiarEstado(101, "CANCELADA");
    }

    @Test
    void responde503SiInventarioNoEstaDisponible() throws Exception {
        when(servicios.reservar(1, 2)).thenThrow(new FalloCheckout(
                HttpStatus.SERVICE_UNAVAILABLE, "Inventario no disponible.", false));

        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON).content(COMPRA.formatted(false)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.pasos.length()").value(1));

        verifyNoInteractions(ordenes);
        verify(servicios, never()).liberar(any());
    }

    @Test
    void cancelaElEnvioYLiberaSoloElProductoAunNoConfirmado() throws Exception {
        simularCompraHastaPago();
        when(servicios.confirmar(RATON, 101)).thenReturn("GH-101");
        when(servicios.confirmar(NOTEBOOK, 101)).thenThrow(conflicto("No se pudo confirmar el producto."));

        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON).content(COMPRA.formatted(false)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.pasos[7].paso").value("CANCELAR_ENVIO"));

        verify(servicios).cancelarEnvio("GH-101");
        verify(servicios, never()).liberar(RATON);
        verify(servicios).liberar(NOTEBOOK);
        verify(servicios).rechazarPago(90);
        verify(ordenes).cambiarEstado(101, "CANCELADA");
    }

    @Test
    void conservaLaCompensacionCuandoInventarioConfirmaSinCrearEnvio() throws Exception {
        simularCompraHastaPago();
        when(servicios.confirmar(NOTEBOOK, 101)).thenThrow(conflicto("No se pudo confirmar el producto."));

        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON).content(COMPRA.formatted(false)))
                .andExpect(status().isConflict());

        verify(servicios).reintegrar(RATON);
        verify(servicios).liberar(NOTEBOOK);
        verify(servicios, never()).cancelarEnvio(any());
    }

    @Test
    void informaLaConfirmacionIndeterminadaSinLiberarDosVecesElStock() throws Exception {
        simularCompraHastaPago();
        when(servicios.confirmar(RATON, 101)).thenReturn("GH-101");
        when(servicios.confirmar(NOTEBOOK, 101)).thenThrow(new FalloCheckout(
                HttpStatus.SERVICE_UNAVAILABLE, "Se perdió la respuesta de Inventario.", true));

        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON).content(COMPRA.formatted(false)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.pasos[8].paso").value("LIBERAR_STOCK"))
                .andExpect(jsonPath("$.pasos[8].resultado").value("FALLIDO"));

        verify(servicios).cancelarEnvio("GH-101");
        verify(servicios, never()).liberar(NOTEBOOK);
        verify(servicios).rechazarPago(90);
    }

    private void simularCompraHastaPago() {
        when(servicios.reservar(1, 2)).thenReturn(RATON);
        when(servicios.reservar(2, 1)).thenReturn(NOTEBOOK);
        when(ordenes.registrar(any())).thenReturn(101L);
        when(servicios.registrarPago(eq(101L), any(), eq("DEBITO"))).thenReturn(90L);
        when(ordenes.cambiarEstado(101, "PAGADA")).thenReturn(Optional.of(new OrdenResumen(101, 42, "PAGADA")));
        when(ordenes.cambiarEstado(101, "CANCELADA")).thenReturn(Optional.of(new OrdenResumen(101, 42, "CANCELADA")));
    }

    private FalloCheckout conflicto(String texto) {
        return new FalloCheckout(HttpStatus.CONFLICT, texto, false);
    }
}
