package com.gamehub.ordenes.oracle;

import com.gamehub.ordenes.api.ApiExceptionHandler;
import com.gamehub.ordenes.api.OrdenController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ResumenOrdenesOracleTest {

    private static final String RUTA = "/api/v1/ordenes/resumen";

    private final DataSource fuente = mock(DataSource.class);
    private final Connection conexion = mock(Connection.class);
    private final Statement consulta = mock(Statement.class);
    private final ResultSet estados = mock(ResultSet.class);
    private final CallableStatement reporte = mock(CallableStatement.class);
    private final CallableStatement salida = mock(CallableStatement.class);
    private final CallableStatement desactivar = mock(CallableStatement.class);
    private MockMvc mvc;

    @BeforeEach
    void preparar() throws SQLException {
        when(fuente.getConnection()).thenReturn(conexion);
        when(conexion.getAutoCommit()).thenReturn(true);
        when(conexion.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);
        when(conexion.createStatement()).thenReturn(consulta);
        when(consulta.executeQuery(anyString())).thenReturn(estados);
        when(conexion.prepareCall(contains("pkg_msvc_ordenes.prc_reporte_resumen_ordenes;"))).thenReturn(reporte);
        when(conexion.prepareCall(contains("DBMS_OUTPUT.GET_LINES"))).thenReturn(salida);
        when(conexion.prepareCall("BEGIN DBMS_OUTPUT.DISABLE; END;")).thenReturn(desactivar);

        var ordenes = new OrdenesOracle(new JsonMapper(), new JdbcTemplate(fuente), new JdbcTransactionManager(fuente));
        mvc = MockMvcBuilders.standaloneSetup(new OrdenController(ordenes))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void devuelveLosEstadosYSuReporteDesdeUnaMismaTransaccion() throws Exception {
        when(estados.next()).thenReturn(true, true, false);
        when(estados.getString("estado")).thenReturn("PAGADA", "PENDIENTE");
        when(estados.getLong("cantidad")).thenReturn(3L, 1L);
        String[] lineas = {
                "Estado: PAGADA     | Ordenes: 3 | Monto total: $89970",
                "Estado: PENDIENTE  | Ordenes: 1 | Monto total: $7990",
                "Ordenes pendientes (fn_total_ordenes_pendientes): 1"
        };
        Array lote = simularSalida(lineas);

        mvc.perform(get(RUTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estados.length()").value(2))
                .andExpect(jsonPath("$.estados[0].estado").value("PAGADA"))
                .andExpect(jsonPath("$.estados[0].cantidad").value(3))
                .andExpect(jsonPath("$.estados[1].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.estados[1].cantidad").value(1))
                .andExpect(jsonPath("$.salidaPlSql").value(String.join("\n", lineas)));

        verify(fuente).getConnection();
        var secuencia = inOrder(conexion, consulta, reporte, salida, lote, desactivar);
        secuencia.verify(conexion).setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        secuencia.verify(consulta).executeQuery(contains("GROUP BY estado\nORDER BY estado"));
        secuencia.verify(reporte).execute();
        secuencia.verify(salida).execute();
        secuencia.verify(lote).free();
        secuencia.verify(desactivar).execute();
        secuencia.verify(conexion).commit();
    }

    @Test
    void devuelveEstadosVaciosYConservaElReporteSiNoHayOrdenes() throws Exception {
        String linea = "Ordenes pendientes (fn_total_ordenes_pendientes): 0";
        simularSalida(linea);

        mvc.perform(get(RUTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estados").isArray())
                .andExpect(jsonPath("$.estados.length()").value(0))
                .andExpect(jsonPath("$.salidaPlSql").value(linea));
    }

    @Test
    void devuelve500YRevierteLaTransaccionSiFallaElReporte() throws Exception {
        when(reporte.execute()).thenThrow(new SQLException("ORA-06550", "72000", 6550));

        mvc.perform(get(RUTA))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.mensaje").exists())
                .andExpect(jsonPath("$.estados").doesNotExist());

        verify(salida, never()).execute();
        verify(desactivar).execute();
        verify(conexion).rollback();
    }

    @Test
    void devuelve503SiNoPuedeConectarseAOracle() throws Exception {
        when(fuente.getConnection()).thenThrow(new SQLException("Conexión rechazada", "08001"));

        mvc.perform(get(RUTA))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").exists());
    }

    private Array simularSalida(String... lineas) throws SQLException {
        var lote = mock(Array.class);
        when(lote.getArray()).thenReturn(lineas);
        when(salida.getInt(2)).thenReturn(lineas.length);
        when(salida.getArray(1)).thenReturn(lote);
        return lote;
    }
}
