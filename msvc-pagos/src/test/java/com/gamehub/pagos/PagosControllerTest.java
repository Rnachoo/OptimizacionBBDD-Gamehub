package com.gamehub.pagos;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PagosControllerTest {
    private PagosService service;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        service = mock(PagosService.class);
        mvc = MockMvcBuilders.standaloneSetup(new PagosController(service))
            .addPlaceholderValue("gamehub.frontend-origin", "http://localhost:5173")
            .setControllerAdvice(new PagosErrores()).build();
    }

    @Test
    void registraPago() throws Exception {
        when(service.registrar(1L, new BigDecimal("49990"), "DEBITO"))
            .thenReturn(new PagosService.Pago(4L, "PENDIENTE"));

        mvc.perform(post("/api/v1/pagos").contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"orderId":1,"monto":49990,"metodoPago":"DEBITO"}
                """))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.pagoId").value(4))
            .andExpect(jsonPath("$.estado").value("PENDIENTE"));
    }

    @Test
    void medioInvalidoConMensajeOracle() throws Exception {
        when(service.aprobarLote("EFECTIVO")).thenThrow(oracle(20032, "Medio de pago invalido."));
        mvc.perform(post("/api/v1/pagos/lote-aprobacion").param("metodo", "EFECTIVO"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.mensaje").value("Medio de pago invalido."));
    }

    @Test
    void pagoBloqueado() throws Exception {
        when(service.aprobar(5L)).thenThrow(oracle(20030, "No se puede aprobar un pago rechazado."));
        mvc.perform(put("/api/v1/pagos/5/aprobar"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.mensaje").value("No se puede aprobar un pago rechazado."));
    }

    @Test
    void rechazaPago() throws Exception {
        when(service.rechazar(4L)).thenReturn(new PagosService.Pago(4L, "RECHAZADO"));
        mvc.perform(put("/api/v1/pagos/4/rechazar"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("RECHAZADO"));
    }

    @Test
    void pendientesDevuelveMontoYConsola() throws Exception {
        when(service.pendientes()).thenReturn(new PagosService.Pendientes(
            new BigDecimal("49990"), List.of("Total pagos pendientes: 1")));
        mvc.perform(get("/api/v1/pagos/pendientes"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.montoPendiente").value(49990))
            .andExpect(jsonPath("$.salidaPlsql[0]").value("Total pagos pendientes: 1"));
    }

    @Test
    void apruebaLoteConConsola() throws Exception {
        when(service.aprobarLote("DEBITO")).thenReturn(new PagosService.Lote(1, List.of("Pagos aprobados: 1")));
        mvc.perform(post("/api/v1/pagos/lote-aprobacion").param("metodo", "DEBITO"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.aprobados").value(1))
            .andExpect(jsonPath("$.salidaPlsql[0]").value("Pagos aprobados: 1"));
    }

    private DataAccessResourceFailureException oracle(int codigo, String mensaje) {
        SQLException cause = new SQLException("ORA-" + codigo + ": " + mensaje + "\nORA-06512: at line 1",
            null, codigo, new IllegalStateException("Detalle interno del driver"));
        return new DataAccessResourceFailureException("Fallo de Oracle", cause);
    }
}
