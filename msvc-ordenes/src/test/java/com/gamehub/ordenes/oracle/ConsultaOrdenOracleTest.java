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
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConsultaOrdenOracleTest {

    private static final String RUTA_LISTADO = "/api/v1/ordenes";
    private static final String RUTA_DETALLE = RUTA_LISTADO + "/{id}";
    private static final long ID = 101L;

    private final DataSource fuente = mock(DataSource.class);
    private final Connection conexion = mock(Connection.class);
    private final Statement sentenciaListado = mock(Statement.class);
    private MockMvc mvc;

    @BeforeEach
    void preparar() throws SQLException {
        when(fuente.getConnection()).thenReturn(conexion);
        when(conexion.getAutoCommit()).thenReturn(true);
        when(conexion.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);

        var ordenes = new OrdenesOracle(new JsonMapper(), new JdbcTemplate(fuente),
                new JdbcTransactionManager(fuente));
        mvc = MockMvcBuilders.standaloneSetup(new OrdenController(ordenes))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void listaLas50OrdenesEnElOrdenDevueltoPorOracle() throws Exception {
        ResultSet filas = simularListado();
        var posicion = new AtomicInteger();
        when(filas.next()).thenAnswer(invocacion -> posicion.incrementAndGet() <= 50);
        when(filas.getLong("order_id")).thenAnswer(invocacion -> 151L - posicion.get());
        when(filas.getLong("user_id")).thenReturn(42L);
        when(filas.getString("estado")).thenReturn("PENDIENTE");

        mvc.perform(get(RUTA_LISTADO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(50))
                .andExpect(jsonPath("$[0].orderId").value(150))
                .andExpect(jsonPath("$[0].userId").value(42))
                .andExpect(jsonPath("$[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$[49].orderId").value(101));

        verify(sentenciaListado).executeQuery(contains("ORDER BY fecha DESC NULLS LAST, order_id DESC"));
        verify(sentenciaListado).executeQuery(contains("FETCH FIRST 50 ROWS ONLY"));
    }

    @Test
    void devuelveUnaListaVaciaCuandoNoHayOrdenes() throws Exception {
        simularListado();

        mvc.perform(get(RUTA_LISTADO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void devuelve503AlListarSiOracleNoEstaDisponible() throws Exception {
        when(fuente.getConnection()).thenThrow(new SQLException("Conexión rechazada", "08001"));

        mvc.perform(get(RUTA_LISTADO))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").exists());
    }

    @Test
    void devuelveLaOrdenConTodosSusItemsYElTotalDelPackage() throws Exception {
        var cabecera = simularCabecera(new BigDecimal("31990.00"));
        var items = simularConsulta("FROM order_items");
        when(items.filas().next()).thenReturn(true, true, false);
        when(items.filas().getLong("product_id")).thenReturn(2L, 4L);
        when(items.filas().getInt("cantidad")).thenReturn(2, 1);
        when(items.filas().getBigDecimal("precio_unit"))
                .thenReturn(new BigDecimal("15000.25"), new BigDecimal("4990.10"));
        var total = simularConsulta("pkg_msvc_ordenes.fn_calcular_total_orden");
        var columnasTotal = mock(ResultSetMetaData.class);
        when(total.filas().getMetaData()).thenReturn(columnasTotal);
        when(columnasTotal.getColumnCount()).thenReturn(1);
        when(total.filas().next()).thenReturn(true, false);
        when(total.filas().getBigDecimal(1)).thenReturn(new BigDecimal("34990.60"));

        mvc.perform(get(RUTA_DETALLE, ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(101))
                .andExpect(jsonPath("$.userId").value(42))
                .andExpect(jsonPath("$.estado").value("PAGADA"))
                .andExpect(jsonPath("$.total").value(34990.60))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].productId").value(2))
                .andExpect(jsonPath("$.items[0].cantidad").value(2))
                .andExpect(jsonPath("$.items[0].precioUnitario").value(15000.25))
                .andExpect(jsonPath("$.items[1].productId").value(4))
                .andExpect(jsonPath("$.items[1].cantidad").value(1))
                .andExpect(jsonPath("$.items[1].precioUnitario").value(4990.10));

        verify(fuente).getConnection();
        verify(conexion).setReadOnly(true);
        verify(conexion).setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        verify(cabecera.sentencia()).setObject(1, ID);
        verify(items.sentencia()).setObject(1, ID);
        verify(total.sentencia()).setObject(1, ID);
    }

    @Test
    void devuelve404SiLaOrdenNoExiste() throws Exception {
        simularConsulta("FROM orders");

        mvc.perform(get(RUTA_DETALLE, ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensaje").value("No se encontró la orden 101."));

        verify(conexion, never()).prepareStatement(contains("FROM order_items"));
        verify(conexion, never()).prepareStatement(contains("fn_calcular_total_orden"));
    }

    @Test
    void usaElTotalGuardadoParaUnaOrdenSinItems() throws Exception {
        simularCabecera(new BigDecimal("7990.00"));
        simularConsulta("FROM order_items");

        mvc.perform(get(RUTA_DETALLE, ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total").value(7990));

        verify(conexion, never()).prepareStatement(contains("fn_calcular_total_orden"));
    }

    @Test
    void rechazaUnIdInvalidoAntesDeConectarse() throws Exception {
        mvc.perform(get(RUTA_DETALLE, 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").exists());

        verifyNoInteractions(fuente);
    }

    @Test
    void devuelve503SiOracleNoEstaDisponible() throws Exception {
        when(fuente.getConnection()).thenThrow(new SQLException("Conexión rechazada", "08001"));

        mvc.perform(get(RUTA_DETALLE, ID))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").exists());
    }

    private ResultSet simularListado() throws SQLException {
        var filas = mock(ResultSet.class);
        when(conexion.createStatement()).thenReturn(sentenciaListado);
        when(sentenciaListado.executeQuery(anyString())).thenReturn(filas);
        return filas;
    }

    private ConsultaSimulada simularCabecera(BigDecimal totalGuardado) throws SQLException {
        var consulta = simularConsulta("FROM orders");
        when(consulta.filas().next()).thenReturn(true, false);
        when(consulta.filas().getLong("order_id")).thenReturn(ID);
        when(consulta.filas().getLong("user_id")).thenReturn(42L);
        when(consulta.filas().getString("estado")).thenReturn("PAGADA");
        when(consulta.filas().getBigDecimal("total")).thenReturn(totalGuardado);
        return consulta;
    }

    private ConsultaSimulada simularConsulta(String fragmentoSql) throws SQLException {
        var sentencia = mock(PreparedStatement.class);
        var filas = mock(ResultSet.class);
        when(conexion.prepareStatement(contains(fragmentoSql))).thenReturn(sentencia);
        when(sentencia.executeQuery()).thenReturn(filas);
        return new ConsultaSimulada(sentencia, filas);
    }

    private record ConsultaSimulada(PreparedStatement sentencia, ResultSet filas) {
    }
}
