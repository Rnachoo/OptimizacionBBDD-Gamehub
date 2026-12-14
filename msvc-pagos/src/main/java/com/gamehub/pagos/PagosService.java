package com.gamehub.pagos;

import java.math.BigDecimal;
import java.sql.Types;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlOutParameter;
import org.springframework.jdbc.core.SqlParameter;
import org.springframework.jdbc.core.simple.SimpleJdbcCall;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PagosService {
    private final JdbcTemplate jdbc;
    private final SimpleJdbcCall registrar;
    private final SimpleJdbcCall aprobar;
    private final SimpleJdbcCall rechazar;
    private final SimpleJdbcCall reporte;
    private final SimpleJdbcCall lote;

    public PagosService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        registrar = call("PRC_REGISTRAR_PAGO",
            new SqlParameter("P_ORDER_ID", Types.NUMERIC),
            new SqlParameter("P_MONTO", Types.NUMERIC),
            new SqlParameter("P_METODO_PAGO", Types.VARCHAR),
            new SqlOutParameter("P_PAGO_ID", Types.NUMERIC));
        aprobar = call("PRC_APROBAR_PAGO", new SqlParameter("P_PAGO_ID", Types.NUMERIC));
        rechazar = call("PRC_RECHAZAR_PAGO", new SqlParameter("P_PAGO_ID", Types.NUMERIC));
        reporte = call("PRC_REPORTE_PAGOS_PENDIENTES");
        lote = call("PRC_APROBAR_PAGOS_LOTE",
            new SqlParameter("P_METODO_PAGO", Types.VARCHAR),
            new SqlOutParameter("P_APROBADOS", Types.NUMERIC));
    }

    private SimpleJdbcCall call(String procedure, SqlParameter... parameters) {
        return new SimpleJdbcCall(jdbc).withCatalogName("PKG_MSVC_PAGOS")
            .withProcedureName(procedure).withoutProcedureColumnMetaDataAccess()
            .declareParameters(parameters);
    }

    @Transactional
    public Pago registrar(long orderId, BigDecimal monto, String metodo) {
        Number id = registrar.executeObject(Number.class,
            Map.of("P_ORDER_ID", orderId, "P_MONTO", monto, "P_METODO_PAGO", metodo));
        return new Pago(id.longValue(), "PENDIENTE");
    }

    @Transactional
    public Pago aprobar(long id) {
        aprobar.execute(Map.of("P_PAGO_ID", id));
        return new Pago(id, "APROBADO");
    }

    @Transactional
    public Pago rechazar(long id) {
        rechazar.execute(Map.of("P_PAGO_ID", id));
        return new Pago(id, "RECHAZADO");
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.SERIALIZABLE)
    public Pendientes pendientes() {
        var resultado = OracleOutput.capturar(jdbc, () -> {
            reporte.execute();
            return jdbc.queryForObject("SELECT PKG_MSVC_PAGOS.FN_MONTO_TOTAL_PENDIENTE() FROM dual", BigDecimal.class);
        });
        return new Pendientes(resultado.valor(), resultado.salidaPlsql());
    }

    @Transactional
    public Lote aprobarLote(String metodo) {
        var resultado = OracleOutput.capturar(jdbc, () ->
            lote.executeObject(Number.class, Map.of("P_METODO_PAGO", metodo)));
        return new Lote(resultado.valor().intValue(), resultado.salidaPlsql());
    }

    public record Pago(long pagoId, String estado) {}
    public record Pendientes(BigDecimal montoPendiente, List<String> salidaPlsql) {}
    public record Lote(int aprobados, List<String> salidaPlsql) {}
}
