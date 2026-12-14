package com.gamehub.pagos;

import java.sql.Array;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.jdbc.core.CallableStatementCallback;
import org.springframework.jdbc.core.JdbcTemplate;

/** Invocar dentro de una transaccion del mismo DataSource para fijar la sesion Oracle. */
public final class OracleOutput {
    private static final int BATCH_SIZE = 100;

    private OracleOutput() {
    }

    public static <T> Resultado<T> capturar(JdbcTemplate jdbc, Supplier<T> operacion) {
        control(jdbc, "BEGIN DBMS_OUTPUT.ENABLE(NULL); END;");
        try {
            T valor = operacion.get();
            List<String> lineas = leer(jdbc);
            control(jdbc, "BEGIN DBMS_OUTPUT.DISABLE; END;");
            return new Resultado<>(valor, lineas);
        } catch (RuntimeException | Error failure) {
            try {
                control(jdbc, "BEGIN DBMS_OUTPUT.DISABLE; END;");
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static List<String> leer(JdbcTemplate jdbc) {
        return jdbc.execute("BEGIN DBMS_OUTPUT.GET_LINES(?, ?); END;",
            (CallableStatementCallback<List<String>>) statement -> {
                List<String> lines = new ArrayList<>();
                statement.registerOutParameter(1, Types.ARRAY, "SYS.DBMSOUTPUT_LINESARRAY");
                statement.registerOutParameter(2, Types.INTEGER);
                int count;
                do {
                    statement.setInt(2, BATCH_SIZE);
                    statement.execute();
                    count = statement.getInt(2);
                    Array batch = statement.getArray(1);
                    if (batch != null) {
                        try {
                            Object[] values = (Object[]) batch.getArray();
                            for (int i = 0; i < count; i++) {
                                lines.add(values[i] == null ? "" : values[i].toString());
                            }
                        } finally {
                            batch.free();
                        }
                    }
                } while (count == BATCH_SIZE);
                return List.copyOf(lines);
            });
    }

    private static void control(JdbcTemplate jdbc, String sql) {
        jdbc.execute(sql, (CallableStatementCallback<Void>) statement -> {
            statement.execute();
            return null;
        });
    }

    public record Resultado<T>(T valor, List<String> salidaPlsql) {
    }
}
