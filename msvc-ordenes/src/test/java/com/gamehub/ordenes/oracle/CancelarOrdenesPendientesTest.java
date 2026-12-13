package com.gamehub.ordenes.oracle;

import com.gamehub.ordenes.api.ApiExceptionHandler;
import com.gamehub.ordenes.api.OrdenController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CancelarOrdenesPendientesTest {

    private static final String RUTA = "/api/v1/ordenes/cancelar-pendientes";

    private final DataSource fuente = mock(DataSource.class);
    private final Connection conexion = mock(Connection.class);
    private final CallableStatement cancelacion = mock(CallableStatement.class);
    private final CallableStatement salida = mock(CallableStatement.class);
    private final CallableStatement desactivar = mock(CallableStatement.class);
    private MockMvc mvc;

    @BeforeEach
    void preparar() throws SQLException {
        when(fuente.getConnection()).thenReturn(conexion);
        when(conexion.getAutoCommit()).thenReturn(true);
        when(conexion.prepareCall(contains("pkg_msvc_ordenes.prc_cancelar_ordenes_pendientes("
                + "p_dias => ?, p_canceladas => v_canceladas)"))).thenReturn(cancelacion);
        when(conexion.prepareCall(contains("DBMS_OUTPUT.GET_LINES"))).thenReturn(salida);
        when(conexion.prepareCall("BEGIN DBMS_OUTPUT.DISABLE; END;")).thenReturn(desactivar);

        var ordenes = new OrdenesOracle(new JsonMapper(), new JdbcTemplate(fuente), new JdbcTransactionManager(fuente));
        mvc = MockMvcBuilders.standaloneSetup(new OrdenController(ordenes))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void devuelveElReporteYConfirmaLaCancelacionDespuesDeLeerlo() throws Exception {
        String mensaje = "Ordenes pendientes canceladas (mas de 7 dias): 3";
        Array lote = simularSalida(mensaje);

        mvc.perform(post(RUTA).param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salidaPlSql").value(mensaje));

        verify(fuente).getConnection();
        verify(conexion, never()).setReadOnly(true);
        var secuencia = inOrder(conexion, cancelacion, salida, lote, desactivar);
        secuencia.verify(conexion).setAutoCommit(false);
        secuencia.verify(conexion).prepareCall(contains("v_canceladas NUMBER;"));
        secuencia.verify(cancelacion).setInt(1, 7);
        secuencia.verify(cancelacion).execute();
        secuencia.verify(salida).execute();
        secuencia.verify(lote).free();
        secuencia.verify(desactivar).execute();
        secuencia.verify(conexion).commit();
    }

    @Test
    void aceptaUnDiaYDevuelveElReporteSiNoHayOrdenesQueCancelar() throws Exception {
        String mensaje = "Ordenes pendientes canceladas (mas de 1 dias): 0";
        simularSalida(mensaje);

        mvc.perform(post(RUTA).param("dias", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salidaPlSql").value(mensaje));

        verify(cancelacion).setInt(1, 1);
        verify(conexion).commit();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"0", "-1", "1.5", "texto"})
    void rechazaDiasInvalidosAntesDeConectarseAOracle(String dias) throws Exception {
        var solicitud = post(RUTA);
        if (dias != null) {
            solicitud.param("dias", dias);
        }

        mvc.perform(solicitud)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").exists());

        verifyNoInteractions(fuente);
    }

    @Test
    void devuelve400YRevierteLaTransaccionSiOracleRechazaLaAntiguedad() throws Exception {
        when(cancelacion.execute()).thenThrow(new SQLException("ORA-20015", "72000", 20015));

        mvc.perform(post(RUTA).param("dias", "7"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value("El número de días indicado no es válido para la cancelación."));

        verify(salida, never()).execute();
        verify(desactivar).execute();
        verify(conexion).rollback();
        verify(conexion, never()).commit();
    }

    @Test
    void devuelve500YRevierteLaCancelacionSiFallaLaLecturaDelReporte() throws Exception {
        when(salida.execute()).thenThrow(new SQLException("No se pudo leer DBMS_OUTPUT", "72000", 6550));

        mvc.perform(post(RUTA).param("dias", "7"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.mensaje").exists())
                .andExpect(jsonPath("$.salidaPlSql").doesNotExist());

        var secuencia = inOrder(cancelacion, salida, desactivar, conexion);
        secuencia.verify(cancelacion).execute();
        secuencia.verify(salida).execute();
        secuencia.verify(desactivar).execute();
        secuencia.verify(conexion).rollback();
        verify(conexion, never()).commit();
    }

    @Test
    void devuelve503SiNoPuedeConectarseAOracle() throws Exception {
        when(fuente.getConnection()).thenThrow(new SQLException("Conexión rechazada", "08001"));

        mvc.perform(post(RUTA).param("dias", "7"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").exists());

        verifyNoInteractions(cancelacion);
    }

    private Array simularSalida(String mensaje) throws SQLException {
        var lote = mock(Array.class);
        when(lote.getArray()).thenReturn(new String[]{mensaje});
        when(salida.getInt(2)).thenReturn(1);
        when(salida.getArray(1)).thenReturn(lote);
        return lote;
    }
}
