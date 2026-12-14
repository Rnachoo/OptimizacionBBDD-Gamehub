package com.gamehub.ordenes.oracle;

import com.gamehub.ordenes.api.ApiExceptionHandler;
import com.gamehub.ordenes.api.OrdenController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.io.Reader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RegistroOrdenOracleTest {

    private static final String URL = "/api/v1/ordenes";
    private static final String SOLICITUD = """
            {"userId": 1, "items": [{"productId": 2, "cantidad": 3, "precioUnitario": 12990.50}]}
            """;

    private final DataSource fuente = mock(DataSource.class);
    private final Connection conexion = mock(Connection.class);
    private final CallableStatement llamada = mock(CallableStatement.class);
    private final JsonMapper json = new JsonMapper();
    private MockMvc mvc;

    @BeforeEach
    void preparar() throws SQLException {
        when(fuente.getConnection()).thenReturn(conexion);
        when(conexion.getAutoCommit()).thenReturn(true);
        when(conexion.prepareCall(contains("pkg_msvc_ordenes.prc_registrar_orden_json"))).thenReturn(llamada);

        var ordenes = new OrdenesOracle(json, new JdbcTemplate(fuente), new JdbcTransactionManager(fuente));
        mvc = MockMvcBuilders.standaloneSetup(new OrdenController(ordenes))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void devuelveElIdDeOracleYConfirmaLaTransaccion() throws Exception {
        when(llamada.getBigDecimal(3)).thenReturn(BigDecimal.valueOf(101));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(SOLICITUD))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", URL + "/101"))
                .andExpect(jsonPath("$.orderId").value(101));

        var items = ArgumentCaptor.forClass(Reader.class);
        var orden = inOrder(conexion, llamada);
        orden.verify(conexion).setAutoCommit(false);
        orden.verify(llamada).setClob(eq(1), items.capture());
        orden.verify(llamada).setLong(2, 1L);
        orden.verify(llamada).registerOutParameter(3, Types.NUMERIC);
        orden.verify(llamada).execute();
        orden.verify(llamada).getBigDecimal(3);
        orden.verify(conexion).commit();

        var contenido = new StringWriter();
        items.getValue().transferTo(contenido);
        assertEquals(json.readTree(SOLICITUD).get("items"), json.readTree(contenido.toString()));
    }

    @Test
    void traduceUnaValidacionDeOracleYRevierteLaTransaccion() throws Exception {
        when(llamada.execute()).thenThrow(new SQLException("ORA-20012: cantidad inválida", "72000", 20012));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(SOLICITUD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value("Las cantidades de los ítems deben ser mayores a cero."));

        verify(conexion).rollback();
        verify(conexion, never()).commit();
    }

    @Test
    void rechazaUnCarritoVacioAntesDeConectarseAOracle() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"userId": 1, "items": []}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").exists());

        verifyNoInteractions(fuente);
    }

    @Test
    void responde503CuandoNoPuedeAbrirLaConexion() throws Exception {
        when(fuente.getConnection()).thenThrow(new SQLException("Conexión rechazada", "08001"));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(SOLICITUD))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").exists());

        verifyNoInteractions(llamada);
    }
}
