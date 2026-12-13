package com.gamehub.ordenes.checkout;

import com.gamehub.ordenes.api.dto.CheckoutDtos.CheckoutResultado;
import com.gamehub.ordenes.api.dto.CheckoutDtos.CheckoutSolicitud;
import com.gamehub.ordenes.api.dto.CheckoutDtos.Motor;
import com.gamehub.ordenes.api.dto.CheckoutDtos.PasoCheckout;
import com.gamehub.ordenes.api.dto.CheckoutDtos.Resultado;
import com.gamehub.ordenes.api.dto.OrdenDtos.CrearOrdenSolicitud;
import com.gamehub.ordenes.checkout.ServiciosCheckout.Reserva;
import com.gamehub.ordenes.oracle.OrdenesOracle;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionException;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static com.gamehub.ordenes.api.dto.CheckoutDtos.Motor.MONGODB;
import static com.gamehub.ordenes.api.dto.CheckoutDtos.Motor.ORACLE;

@Service
public class CheckoutService {

    private final OrdenesOracle ordenes;
    private final ServiciosCheckout servicios;

    public CheckoutService(OrdenesOracle ordenes, ServiciosCheckout servicios) {
        this.ordenes = ordenes;
        this.servicios = servicios;
    }

    public Ejecucion checkout(CheckoutSolicitud solicitud) {
        var compra = new Compra();
        try {
            reservar(compra, solicitud);
            compra.orderId = paso(compra, "CREAR_ORDEN", ORACLE,
                    () -> ordenes.registrar(new CrearOrdenSolicitud(solicitud.userId(), solicitud.items())));
            BigDecimal monto = solicitud.items().stream()
                    .map(item -> item.precioUnitario().multiply(BigDecimal.valueOf(item.cantidad())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            compra.pagoId = paso(compra, "REGISTRAR_PAGO", ORACLE,
                    () -> servicios.registrarPago(compra.orderId, monto, solicitud.medioPago().strip()));
            pagoYConfirmacion(compra, solicitud.simularRechazoPago());
            return compra.respuesta(HttpStatus.CREATED, Resultado.EXITOSO, "Compra completada.");
        } catch (FalloCheckout error) {
            compensar(compra);
            String mensaje = error.getMessage();
            if (error.indeterminado() || compra.compensacionIncompleta) {
                mensaje += " Hay pasos que requieren revisión antes de reintentar.";
            }
            return compra.respuesta(error.estado(), Resultado.FALLIDO, mensaje);
        }
    }

    private void reservar(Compra compra, CheckoutSolicitud solicitud) {
        Map<Long, Long> cantidades = new LinkedHashMap<>();
        solicitud.items().forEach(item -> cantidades.merge(item.productId(), item.cantidad().longValue(), Long::sum));
        cantidades.forEach((producto, cantidad) -> compra.reservas.add(
                paso(compra, "RESERVAR_STOCK", MONGODB, () -> servicios.reservar(producto, cantidad))));
    }

    private void pagoYConfirmacion(Compra compra, boolean simularRechazo) {
        ejecutar(compra, "APROBAR_PAGO", ORACLE, () -> {
            if (simularRechazo) {
                throw new FalloCheckout(HttpStatus.CONFLICT, "El pago fue rechazado en la simulación.", false);
            }
            servicios.aprobarPago(compra.pagoId);
        });
        for (Reserva reserva : compra.reservas) {
            try {
                String codigo = paso(compra, "CONFIRMAR_VENTA", MONGODB,
                        () -> servicios.confirmar(reserva, compra.orderId));
                compra.confirmadas.put(reserva, codigo);
                if (codigo != null) {
                    compra.codigos.add(codigo);
                }
            } catch (FalloCheckout error) {
                if (error.indeterminado()) {
                    compra.confirmacionIndeterminada = reserva;
                }
                throw error;
            }
        }
        ejecutar(compra, "PAGAR_ORDEN", ORACLE, () -> cambiarEstado(compra.orderId, "PAGADA"));
    }

    private void cambiarEstado(long id, String estado) {
        var orden = ordenes.cambiarEstado(id, estado);
        if (orden.isEmpty() || !estado.equals(orden.get().estado())) {
            throw new FalloCheckout(HttpStatus.CONFLICT, "Oracle no confirmó el estado " + estado + " de la orden.", false);
        }
    }

    private void compensar(Compra compra) {
        for (String codigo : compra.codigos) {
            intentar(compra, "CANCELAR_ENVIO", MONGODB, () -> servicios.cancelarEnvio(codigo));
        }
        for (Reserva reserva : compra.reservas.reversed()) {
            if (reserva.equals(compra.confirmacionIndeterminada)) {
                compra.pasos.add(new PasoCheckout("LIBERAR_STOCK", MONGODB, Resultado.FALLIDO,
                        "La confirmación del producto " + reserva.productId() + " quedó sin verificar."));
            } else if (!compra.confirmadas.containsKey(reserva)) {
                intentar(compra, "LIBERAR_STOCK", MONGODB, () -> servicios.liberar(reserva));
            } else if (compra.confirmadas.get(reserva) == null) {
                intentar(compra, "REINTEGRAR_STOCK", MONGODB, () -> servicios.reintegrar(reserva));
            }
        }
        if (compra.pagoId != null) {
            intentar(compra, "RECHAZAR_PAGO", ORACLE, () -> servicios.rechazarPago(compra.pagoId));
        }
        if (compra.orderId != null) {
            intentar(compra, "CANCELAR_ORDEN", ORACLE, () -> cambiarEstado(compra.orderId, "CANCELADA"));
        }
    }

    private void intentar(Compra compra, String nombre, Motor motor, Runnable accion) {
        try {
            ejecutar(compra, nombre, motor, accion);
        } catch (FalloCheckout error) {
            compra.compensacionIncompleta = true;
        }
    }

    private void ejecutar(Compra compra, String nombre, Motor motor, Runnable accion) {
        paso(compra, nombre, motor, () -> {
            accion.run();
            return null;
        });
    }

    private <T> T paso(Compra compra, String nombre, Motor motor, Supplier<T> accion) {
        try {
            T resultado = accion.get();
            compra.pasos.add(new PasoCheckout(nombre, motor, Resultado.EXITOSO, null));
            return resultado;
        } catch (FalloCheckout error) {
            throw fallo(compra, nombre, motor, error);
        } catch (DataAccessException error) {
            boolean rechazo = error.getRootCause() instanceof SQLException sql
                    && (sql.getErrorCode() >= 20011 && sql.getErrorCode() <= 20017
                    || sql.getErrorCode() == 1438 || sql.getErrorCode() == 2290 || sql.getErrorCode() == 2291);
            throw fallo(compra, nombre, motor, new FalloCheckout(
                    rechazo ? HttpStatus.CONFLICT : HttpStatus.SERVICE_UNAVAILABLE,
                    rechazo ? "Oracle rechazó la operación." : "Falló la operación en Oracle.", false));
        } catch (TransactionException error) {
            throw fallo(compra, nombre, motor, new FalloCheckout(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo confirmar la transacción en Oracle.", !(error instanceof CannotCreateTransactionException)));
        }
    }

    private FalloCheckout fallo(Compra compra, String nombre, Motor motor, FalloCheckout error) {
        compra.pasos.add(new PasoCheckout(nombre, motor, Resultado.FALLIDO, error.getMessage()));
        return error;
    }

    private static final class Compra {
        private final List<PasoCheckout> pasos = new ArrayList<>();
        private final List<Reserva> reservas = new ArrayList<>();
        private final Map<Reserva, String> confirmadas = new HashMap<>();
        private final Set<String> codigos = new LinkedHashSet<>();
        private Reserva confirmacionIndeterminada;
        private Long orderId;
        private Long pagoId;
        private boolean compensacionIncompleta;

        private Ejecucion respuesta(HttpStatus estado, Resultado resultado, String mensaje) {
            return new Ejecucion(estado, new CheckoutResultado(resultado, orderId, pagoId,
                    codigos.stream().findFirst().orElse(null), List.copyOf(pasos), mensaje));
        }
    }

    public record Ejecucion(HttpStatus estado, CheckoutResultado resultado) {
    }
}
