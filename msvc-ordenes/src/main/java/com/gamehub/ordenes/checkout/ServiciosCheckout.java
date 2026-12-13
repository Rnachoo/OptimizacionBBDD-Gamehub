package com.gamehub.ordenes.checkout;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;

@Component
public class ServiciosCheckout {

    private final RestClient inventario;
    private final RestClient envios;
    private final RestClient pagos;

    public ServiciosCheckout(
            @Value("${INVENTARIO_API_URL:http://localhost:8005/api/v1/inventories}") String inventarioUrl,
            @Value("${ENVIOS_API_URL:http://localhost:8005/api/v1/envios}") String enviosUrl,
            @Value("${PAGOS_API_URL:http://localhost:8007/api/v1/pagos}") String pagosUrl,
            @Value("${INVENTARIO_API_TOKEN:}") String inventarioToken,
            @Value("${PAGOS_API_TOKEN:}") String pagosToken
    ) {
        inventario = cliente(inventarioUrl, inventarioToken);
        envios = cliente(enviosUrl, inventarioToken);
        pagos = cliente(pagosUrl, pagosToken);
    }

    Reserva reservar(long productId, long cantidad) {
        DatosInventario datos = llamar("reservar stock", () -> inventario.put()
                .uri("/producto/{productId}/reservar", productId)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("cantidad", cantidad))
                .retrieve().body(DatosInventario.class));
        return new Reserva(productId, cantidad, datos == null ? null : datos.id());
    }

    String confirmar(Reserva reserva, long orderId) {
        DatosInventario datos = llamar("confirmar la venta", () -> inventario.put()
                .uri("/producto/{productId}/confirmar-venta", reserva.productId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("cantidad", reserva.cantidad(), "orderId", orderId))
                .retrieve().body(DatosInventario.class));
        return datos == null || datos.codigoSeguimiento() == null || datos.codigoSeguimiento().isBlank()
                ? null : datos.codigoSeguimiento();
    }

    void liberar(Reserva reserva) {
        llamar("liberar stock", () -> inventario.put()
                .uri("/producto/{productId}/liberar", reserva.productId())
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("cantidad", reserva.cantidad()))
                .retrieve().toBodilessEntity());
    }

    void reintegrar(Reserva reserva) {
        if (reserva.inventarioId() == null || reserva.inventarioId().isBlank()) {
            throw new FalloCheckout(HttpStatus.SERVICE_UNAVAILABLE,
                    "Inventario no devolvió el ID necesario para reintegrar el stock.", false);
        }
        llamar("reintegrar stock", () -> inventario.post()
                .uri("/{id}/movimientos", reserva.inventarioId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("tipo", "ENTRADA", "cantidad", reserva.cantidad()))
                .retrieve().toBodilessEntity());
    }

    void cancelarEnvio(String codigo) {
        llamar("cancelar el envío", () -> envios.put().uri("/{codigo}/estado", codigo)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("estado", "CANCELADO", "nota", "Compensación del checkout"))
                .retrieve().toBodilessEntity());
    }

    long registrarPago(long orderId, BigDecimal monto, String metodoPago) {
        PagoRegistrado pago = llamar("registrar el pago", () -> pagos.post()
                .uri("").contentType(MediaType.APPLICATION_JSON).body(new SolicitudPago(orderId, monto, metodoPago))
                .retrieve().body(PagoRegistrado.class));
        if (pago == null || pago.pagoId() == null || pago.pagoId() <= 0) {
            throw new FalloCheckout(HttpStatus.SERVICE_UNAVAILABLE,
                    "Pagos no devolvió el ID del pago. Su registro quedó sin confirmar.", true);
        }
        return pago.pagoId();
    }

    void aprobarPago(long pagoId) {
        llamar("aprobar el pago", () -> pagos.put().uri("/{id}/aprobar", pagoId).retrieve().toBodilessEntity());
    }

    void rechazarPago(long pagoId) {
        llamar("rechazar el pago", () -> pagos.put().uri("/{id}/rechazar", pagoId).retrieve().toBodilessEntity());
    }

    private static RestClient cliente(String url, String token) {
        var fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(3));
        fabrica.setReadTimeout(Duration.ofSeconds(10));
        var cliente = RestClient.builder().baseUrl(url.strip().replaceFirst("/+$", "")).requestFactory(fabrica);
        if (!token.isBlank()) {
            cliente.defaultHeaders(headers -> headers.setBearerAuth(token));
        }
        return cliente.build();
    }

    private static <T> T llamar(String accion, Supplier<T> solicitud) {
        try {
            return solicitud.get();
        } catch (RestClientResponseException error) {
            int codigo = error.getStatusCode().value();
            if (codigo == 400 || codigo == 404 || codigo == 409 || codigo == 422) {
                throw new FalloCheckout(HttpStatus.CONFLICT, "El servicio rechazó la solicitud de " + accion + ".", false);
            }
            throw new FalloCheckout(HttpStatus.SERVICE_UNAVAILABLE, "El servicio respondió " + codigo
                    + " al intentar " + accion + ".", error.getStatusCode().is5xxServerError());
        } catch (RestClientException error) {
            Throwable causa = error.getMostSpecificCause();
            if (causa instanceof ConnectException || causa instanceof NoRouteToHostException
                    || causa instanceof UnknownHostException) {
                throw new FalloCheckout(HttpStatus.SERVICE_UNAVAILABLE,
                        "No se pudo conectar al servicio para " + accion + ".", false);
            }
            throw new FalloCheckout(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo confirmar el resultado de la solicitud para " + accion + ".", true);
        }
    }

    record Reserva(long productId, long cantidad, String inventarioId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record DatosInventario(String id, String codigoSeguimiento) {
    }

    private record SolicitudPago(long orderId, BigDecimal monto, String metodoPago) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record PagoRegistrado(Long pagoId) {
    }
}
