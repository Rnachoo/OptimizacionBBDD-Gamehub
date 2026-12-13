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
import java.sql.SQLException;
import java.sql.Types;
import java.util.Arrays;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProcesoOrdenesUsuarioTest {

    private static final String RUTA = "/api/v1/ordenes/{idUsuario}/proceso";
    private static final String RUTA_ORIGINAL = "/api/v1/ordenes/usuario/{idUsuario}/proceso";

    private final DataSource fuente = mock(DataSource.class);
    private final Connection conexion = mock(Connection.class);
    private final CallableStatement proceso = mock(CallableStatement.class);
    private final CallableStatement salida = mock(CallableStatement.class);
    private final CallableStatement desactivar = mock(CallableStatement.class);
    private MockMvc mvc;

    @BeforeEach
    void preparar() throws SQLException {
        when(fuente.getConnection()).thenReturn(conexion);
        when(conexion.getAutoCommit()).thenReturn(true);
        when(conexion.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);
        when(conexion.prepareCall(contains("pkg_msvc_ordenes.prc_procesar_ordenes_usuario"))).thenReturn(proceso);
        when(conexion.prepareCall(contains("DBMS_OUTPUT.GET_LINES"))).thenReturn(salida);
        when(conexion.prepareCall("BEGIN DBMS_OUTPUT.DISABLE; END;")).thenReturn(desactivar);

        var ordenes = new OrdenesOracle(new JsonMapper(), new JdbcTemplate(fuente), new JdbcTransactionManager(fuente));
        mvc = MockMvcBuilders.standaloneSetup(new OrdenController(ordenes))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void conservaElOrdenYLasLineasVaciasAlRecuperarVariosLotes() throws Exception {
        String[] lineas = IntStream.rangeClosed(1, 101).mapToObj(numero -> "Línea " + numero).toArray(String[]::new);
        lineas[1] = "";
        String[] primerLote = Arrays.copyOf(lineas, 100);
        primerLote[1] = null;
        var primerArray = mock(Array.class);
        var segundoArray = mock(Array.class);
        when(primerArray.getArray()).thenReturn(primerLote);
        when(segundoArray.getArray()).thenReturn(new String[]{lineas[100]});
        when(salida.getInt(2)).thenReturn(100, 1);
        when(salida.getArray(1)).thenReturn(primerArray, segundoArray);

        mvc.perform(get(RUTA, 42))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salidaPlSql").value(String.join("\n", lineas)));

        verify(fuente).getConnection();
        verify(conexion).prepareCall(contains("DBMS_OUTPUT.ENABLE(NULL)"));
        var secuencia = inOrder(proceso, salida, primerArray, segundoArray, desactivar);
        secuencia.verify(proceso).setLong(1, 42L);
        secuencia.verify(proceso).execute();
        secuencia.verify(salida).registerOutParameter(1, Types.ARRAY, "SYS.DBMSOUTPUT_LINESARRAY");
        secuencia.verify(salida).registerOutParameter(2, Types.INTEGER);
        secuencia.verify(salida).setInt(2, 100);
        secuencia.verify(salida).execute();
        secuencia.verify(primerArray).free();
        secuencia.verify(salida).setInt(2, 100);
        secuencia.verify(salida).execute();
        secuencia.verify(segundoArray).free();
        secuencia.verify(desactivar).execute();
    }

    @Test
    void aceptaLaRutaOriginalYDevuelveTextoVacioSiNoHaySalida() throws Exception {
        when(salida.getInt(2)).thenReturn(0);

        mvc.perform(get(RUTA_ORIGINAL, 42))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salidaPlSql").value(""));

        verify(proceso).setLong(1, 42L);
        verify(salida, never()).getArray(1);
        verify(desactivar).execute();
    }

    @Test
    void rechazaUnIdNoPositivoAntesDeConsultarOracle() throws Exception {
        mvc.perform(get(RUTA, 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").exists());

        verifyNoInteractions(fuente);
    }

    @Test
    void desactivaLaSalidaAunqueFalleElProcedimiento() throws Exception {
        when(proceso.execute()).thenThrow(new SQLException("ORA-06550", "72000", 6550));

        mvc.perform(get(RUTA, 42))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.mensaje").value("No se pudo completar la operación en Oracle."));

        verify(salida, never()).execute();
        verify(desactivar).execute();
        verify(conexion).rollback();
    }

    @Test
    void devuelve503SiNoPuedeConectarse() throws Exception {
        when(fuente.getConnection()).thenThrow(new SQLException("Conexión rechazada", "08001"));

        mvc.perform(get(RUTA, 42))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").exists());
    }
}
