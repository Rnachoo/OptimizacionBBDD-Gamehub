package com.gamehub.ordenes.oracle;

import com.gamehub.ordenes.api.dto.OrdenDtos.CrearOrdenSolicitud;
import com.gamehub.ordenes.api.dto.OrdenDtos.ItemOrden;
import com.gamehub.ordenes.api.dto.OrdenDtos.OrdenDetalle;
import com.gamehub.ordenes.api.dto.OrdenDtos.OrdenResumen;
import com.gamehub.ordenes.api.dto.OrdenDtos.ResumenOrdenes;
import com.gamehub.ordenes.api.dto.OrdenDtos.TotalPorEstado;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.CallableStatementCallback;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.StringReader;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;

public class OrdenesOracle {

    // Adapta el JSON al tipo del package hasta que esté disponible prc_registrar_orden_json.
    private static final String REGISTRAR_ORDEN = """
            DECLARE
                v_items_json CLOB := ?;
                v_items pkg_msvc_ordenes.t_items_varray := pkg_msvc_ordenes.t_items_varray();
            BEGIN
                FOR item IN (
                    SELECT product_id, cantidad, precio_unit
                    FROM JSON_TABLE(v_items_json, '$[*]' ERROR ON ERROR COLUMNS (
                        posicion FOR ORDINALITY,
                        product_id NUMBER PATH '$.productId',
                        cantidad NUMBER PATH '$.cantidad',
                        precio_unit NUMBER PATH '$.precioUnitario'
                    ))
                    ORDER BY posicion
                ) LOOP
                    v_items.EXTEND;
                    v_items(v_items.LAST).product_id := item.product_id;
                    v_items(v_items.LAST).cantidad := item.cantidad;
                    v_items(v_items.LAST).precio_unit := item.precio_unit;
                END LOOP;

                pkg_msvc_ordenes.prc_registrar_orden_bulk(
                    p_user_id => ?,
                    p_codigo_promo => NULL,
                    p_items => v_items,
                    p_order_id => ?
                );
            END;
            """;

    private static final String LISTAR_ORDENES = """
            SELECT order_id, user_id, estado
            FROM orders
            ORDER BY fecha DESC NULLS LAST, order_id DESC
            FETCH FIRST 50 ROWS ONLY
            """;

    private static final String BUSCAR_ORDEN = """
            SELECT order_id, user_id, estado, total
            FROM orders
            WHERE order_id = ?
            """;

    private static final String BUSCAR_ITEMS = """
            SELECT product_id, cantidad, precio_unit
            FROM order_items
            WHERE order_id = ?
            ORDER BY order_item_id
            """;

    private static final String BLOQUEAR_ORDEN = """
            SELECT order_id
            FROM orders
            WHERE order_id = ?
            FOR UPDATE
            """;

    private static final String ACTUALIZAR_ESTADO =
            "BEGIN pkg_msvc_ordenes.prc_actualizar_estado_orden(?, ?); END;";

    private static final String CALCULAR_TOTAL = """
            SELECT pkg_msvc_ordenes.fn_calcular_total_orden(?)
            FROM dual
            """;

    private static final String RESUMIR_POR_ESTADO = """
            SELECT estado, COUNT(*) AS cantidad
            FROM orders
            GROUP BY estado
            ORDER BY estado
            """;

    private static final String BLOQUE_CON_SALIDA = """
            BEGIN
                DBMS_OUTPUT.DISABLE;
                DBMS_OUTPUT.ENABLE(NULL);
                %s;
            END;
            """;

    private static final String PROCESAR_USUARIO =
            BLOQUE_CON_SALIDA.formatted("pkg_msvc_ordenes.prc_procesar_ordenes_usuario(?)");
    private static final String REPORTE_RESUMEN =
            BLOQUE_CON_SALIDA.formatted("pkg_msvc_ordenes.prc_reporte_resumen_ordenes");
    private static final String CANCELAR_PENDIENTES = """
            DECLARE
                v_canceladas NUMBER;
            """ + BLOQUE_CON_SALIDA.formatted(
            "pkg_msvc_ordenes.prc_cancelar_ordenes_pendientes(p_dias => ?, p_canceladas => v_canceladas)");
    private static final String LEER_SALIDA = "BEGIN DBMS_OUTPUT.GET_LINES(?, ?); END;";
    private static final String DESACTIVAR_SALIDA = "BEGIN DBMS_OUTPUT.DISABLE; END;";
    private static final int LINEAS_POR_LOTE = 100;

    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate escritura;
    private final TransactionTemplate lectura;

    public OrdenesOracle(ObjectMapper json, JdbcTemplate jdbc, PlatformTransactionManager gestor) {
        this.json = json;
        this.jdbc = jdbc;
        this.escritura = new TransactionTemplate(gestor);
        this.lectura = new TransactionTemplate(gestor);
        this.lectura.setReadOnly(true);
        this.lectura.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
    }

    public long registrar(CrearOrdenSolicitud solicitud) {
        String itemsJson = json.writeValueAsString(solicitud.items());
        return escritura.execute(estado -> jdbc.execute(REGISTRAR_ORDEN, (CallableStatementCallback<Long>) llamada -> {
            llamada.setClob(1, new StringReader(itemsJson));
            llamada.setLong(2, solicitud.userId());
            llamada.registerOutParameter(3, Types.NUMERIC);
            llamada.execute();

            var id = llamada.getBigDecimal(3);
            if (id == null || id.signum() <= 0) {
                throw new DataRetrievalFailureException("Oracle no devolvió un identificador de orden válido.");
            }
            try {
                return id.longValueExact();
            } catch (ArithmeticException ex) {
                throw new DataRetrievalFailureException("El identificador de orden está fuera del rango esperado.", ex);
            }
        }));
    }

    public List<OrdenResumen> listarRecientes() {
        return lectura.execute(transaccion -> jdbc.query(LISTAR_ORDENES, (fila, numero) -> new OrdenResumen(
                fila.getLong("order_id"), fila.getLong("user_id"), fila.getString("estado"))));
    }

    public Optional<OrdenDetalle> buscarDetalle(long id) {
        return lectura.execute(transaccion -> {
            var cabeceras = jdbc.query(BUSCAR_ORDEN, (fila, numero) -> new CabeceraOrden(
                    fila.getLong("order_id"), fila.getLong("user_id"), fila.getString("estado"),
                    fila.getBigDecimal("total")), id);
            return cabeceras.stream().findFirst().map(this::completarDetalle);
        });
    }

    public String procesarOrdenesUsuario(long idUsuario) {
        return lectura.execute(transaccion -> ejecutarConSalida(
                PROCESAR_USUARIO, parametros -> parametros.setLong(1, idUsuario)));
    }

    public ResumenOrdenes resumirOrdenes() {
        return lectura.execute(transaccion -> {
            List<TotalPorEstado> estados = jdbc.query(RESUMIR_POR_ESTADO, (fila, numero) ->
                    new TotalPorEstado(fila.getString("estado"), fila.getLong("cantidad")));
            return new ResumenOrdenes(estados, ejecutarConSalida(REPORTE_RESUMEN, null));
        });
    }

    public String cancelarPendientes(int dias) {
        return escritura.execute(transaccion -> ejecutarConSalida(
                CANCELAR_PENDIENTES, parametros -> parametros.setInt(1, dias)));
    }

    public Optional<OrdenResumen> cambiarEstado(long id, String estado) {
        return escritura.execute(transaccion -> {
            if (jdbc.queryForList(BLOQUEAR_ORDEN, Long.class, id).isEmpty()) {
                return Optional.empty();
            }
            jdbc.execute(ACTUALIZAR_ESTADO, (CallableStatementCallback<Void>) llamada -> {
                llamada.setLong(1, id);
                llamada.setString(2, estado.strip().toUpperCase(Locale.ROOT));
                llamada.execute();
                return null;
            });
            return Optional.of(jdbc.queryForObject(BUSCAR_ORDEN, (fila, numero) -> new OrdenResumen(
                    fila.getLong("order_id"), fila.getLong("user_id"), fila.getString("estado")), id));
        });
    }

    private String ejecutarConSalida(String bloque, PreparedStatementSetter parametros) {
        return jdbc.execute((ConnectionCallback<String>) conexion -> {
            try (var proceso = conexion.prepareCall(bloque);
                 var lecturaSalida = conexion.prepareCall(LEER_SALIDA);
                 var desactivar = conexion.prepareCall(DESACTIVAR_SALIDA)) {
                String salida;
                try {
                    if (parametros != null) {
                        parametros.setValues(proceso);
                    }
                    proceso.execute();
                    salida = recuperarSalida(lecturaSalida);
                } catch (SQLException | RuntimeException error) {
                    try {
                        desactivar.execute();
                    } catch (SQLException errorLimpieza) {
                        error.addSuppressed(errorLimpieza);
                    }
                    throw error;
                }
                desactivar.execute();
                return salida;
            }
        });
    }

    private String recuperarSalida(CallableStatement lecturaSalida) throws SQLException {
        lecturaSalida.registerOutParameter(1, Types.ARRAY, "SYS.DBMSOUTPUT_LINESARRAY");
        lecturaSalida.registerOutParameter(2, Types.INTEGER);
        var salida = new StringJoiner("\n");
        int cantidad;
        do {
            lecturaSalida.setInt(2, LINEAS_POR_LOTE);
            lecturaSalida.execute();
            cantidad = lecturaSalida.getInt(2);
            if (cantidad > 0) {
                var lote = lecturaSalida.getArray(1);
                try {
                    Object[] lineas = (Object[]) lote.getArray();
                    for (int i = 0; i < cantidad; i++) {
                        salida.add(Objects.toString(lineas[i], ""));
                    }
                } finally {
                    lote.free();
                }
            }
        } while (cantidad == LINEAS_POR_LOTE);
        return salida.toString();
    }

    private OrdenDetalle completarDetalle(CabeceraOrden cabecera) {
        List<ItemOrden> items = jdbc.query(BUSCAR_ITEMS, (fila, numero) -> new ItemOrden(
                fila.getLong("product_id"), fila.getInt("cantidad"), fila.getBigDecimal("precio_unit")),
                cabecera.orderId());
        // El package rechaza las órdenes sin ítems. Para esas órdenes se conserva el total guardado.
        BigDecimal total = items.isEmpty()
                ? cabecera.totalGuardado()
                : jdbc.queryForObject(CALCULAR_TOTAL, BigDecimal.class, cabecera.orderId());
        return new OrdenDetalle(cabecera.orderId(), cabecera.userId(), cabecera.estado(), total, items);
    }

    private record CabeceraOrden(long orderId, long userId, String estado, BigDecimal totalGuardado) {
    }
}
