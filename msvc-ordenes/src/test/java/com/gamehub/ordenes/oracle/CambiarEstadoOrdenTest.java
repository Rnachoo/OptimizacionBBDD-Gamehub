package com.gamehub.ordenes.oracle;

import com.gamehub.ordenes.api.ApiExceptionHandler;
import com.gamehub.ordenes.api.OrdenController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CambiarEstadoOrdenTest {

    private static final String RUTA = "/api/v1/ordenes/101/estado";
    private final DataSource fuente = mock(DataSource.class);
    private final Connection conexion = mock(Connection.class);
    private final PreparedStatement bloqueo = mock(PreparedStatement.class);
    private final ResultSet filaBloqueada = mock(ResultSet.class);
    private final CallableStatement cambio = mock(CallableStatement.class);
    private MockMvc mvc;

    @BeforeEach
    void preparar() throws SQLException {
        when(fuente.getConnection()).thenReturn(conexion);
        when(conexion.getAutoCommit()).thenReturn(true);
        when(conexion.prepareStatement(contains("FOR UPDATE"))).thenReturn(bloqueo);
        when(bloqueo.executeQuery()).thenReturn(filaBloqueada);
        when(conexion.prepareCall(contains("pkg_msvc_ordenes.prc_actualizar_estado_orden(?, ?)"))).thenReturn(cambio);
        var ordenes = new OrdenesOracle(new JsonMapper(), new JdbcTemplate(fuente), new JdbcTransactionManager(fuente));
        mvc = MockMvcBuilders.standaloneSetup(new OrdenController(ordenes))
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }

    @Test
    void devuelveElEstadoGuardadoYConfirmaLaTransaccion() throws Exception {
        simularOrdenExistente();
        var consulta = mock(PreparedStatement.class);
        var fila = mock(ResultSet.class);
        when(conexion.prepareStatement(contains("SELECT order_id, user_id, estado, total"))).thenReturn(consulta);
        when(consulta.executeQuery()).thenReturn(fila);
        when(fila.next()).thenReturn(true, false);
        when(fila.getLong("order_id")).thenReturn(101L);
        when(fila.getLong("user_id")).thenReturn(42L);
        when(fila.getString("estado")).thenReturn("PAGADA");

        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content("{\"estado\": \" pagada \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(101))
                .andExpect(jsonPath("$.userId").value(42))
                .andExpect(jsonPath("$.estado").value("PAGADA"));

        var orden = inOrder(conexion, bloqueo, cambio, consulta);
        orden.verify(conexion).setAutoCommit(false);
        orden.verify(bloqueo).setObject(1, 101L);
        orden.verify(bloqueo).executeQuery();
        orden.verify(cambio).setLong(1, 101);
        orden.verify(cambio).setString(2, "PAGADA");
        orden.verify(cambio).execute();
        orden.verify(consulta).executeQuery();
        orden.verify(conexion).commit();
        verify(fuente).getConnection();
    }

    @Test
    void devuelve404SinActualizarSiNoExisteLaOrden() throws Exception {
        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content("{\"estado\": \"PAGADA\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensaje").value("No se encontró la orden 101."));
        verifyNoInteractions(cambio);
    }

    @Test
    void rechazaUnEstadoVacioAntesDeAbrirConexion() throws Exception {
        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content("{\"estado\": \" \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(fuente);
    }

    @Test
    void revierteLaTransaccionCuandoOracleRechazaElEstado() throws Exception {
        simularOrdenExistente();
        when(cambio.execute()).thenThrow(new SQLException("ORA-02290", "23000", 2290));

        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content("{\"estado\": \"INVALIDO\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").exists());
        verify(conexion).rollback();
        verify(conexion, never()).commit();
    }

    private void simularOrdenExistente() throws SQLException {
        var columnas = mock(ResultSetMetaData.class);
        when(filaBloqueada.getMetaData()).thenReturn(columnas);
        when(columnas.getColumnCount()).thenReturn(1);
        when(filaBloqueada.next()).thenReturn(true, false);
        when(filaBloqueada.getLong(1)).thenReturn(101L);
    }
}
