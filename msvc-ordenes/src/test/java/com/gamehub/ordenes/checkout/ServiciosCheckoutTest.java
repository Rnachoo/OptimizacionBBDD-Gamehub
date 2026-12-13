package com.gamehub.ordenes.checkout;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ServiciosCheckoutTest {

    @Test
    void usaLosContratosHttpDeInventarioEnviosYPagos() throws Exception {
        var peticiones = new CopyOnWriteArrayList<Peticion>();
        var servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/", intercambio -> {
            try (intercambio) {
                var ruta = intercambio.getRequestURI().getPath();
                peticiones.add(new Peticion(intercambio.getRequestMethod(), ruta,
                        new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                String respuesta = switch (ruta) {
                    case "/api/v1/inventories/producto/4/reservar" -> "{\"id\":\"mongo-4\",\"stockDisponible\":5}";
                    case "/api/v1/inventories/producto/4/confirmar-venta" -> "{\"codigoSeguimiento\":\"GH-101\"}";
                    case "/api/v1/pagos" -> "{\"pagoId\":90}";
                    default -> "{}";
                };
                var datos = respuesta.getBytes(StandardCharsets.UTF_8);
                intercambio.getResponseHeaders().set("Content-Type", "application/json");
                intercambio.sendResponseHeaders(200, datos.length);
                intercambio.getResponseBody().write(datos);
            }
        });
        servidor.start();
        try {
            String base = "http://127.0.0.1:" + servidor.getAddress().getPort() + "/api/v1";
            var clientes = new ServiciosCheckout(base + "/inventories", base + "/envios", base + "/pagos", "", "");
            var reserva = clientes.reservar(4, 2);
            long pago = clientes.registrarPago(101, new BigDecimal("34990.50"), "DEBITO");
            clientes.aprobarPago(pago);
            String codigo = clientes.confirmar(reserva, 101);
            clientes.cancelarEnvio(codigo);
            clientes.liberar(reserva);
            clientes.reintegrar(reserva);
            clientes.rechazarPago(pago);

            assertEquals("mongo-4", reserva.inventarioId());
            assertEquals(90, pago);
            assertEquals("GH-101", codigo);
            var rutas = new ArrayList<String>();
            peticiones.forEach(peticion -> rutas.add(peticion.metodo() + " " + peticion.ruta()));
            assertEquals(List.of(
                    "PUT /api/v1/inventories/producto/4/reservar",
                    "POST /api/v1/pagos",
                    "PUT /api/v1/pagos/90/aprobar",
                    "PUT /api/v1/inventories/producto/4/confirmar-venta",
                    "PUT /api/v1/envios/GH-101/estado",
                    "PUT /api/v1/inventories/producto/4/liberar",
                    "POST /api/v1/inventories/mongo-4/movimientos",
                    "PUT /api/v1/pagos/90/rechazar"
            ), rutas);
            var json = new JsonMapper();
            JsonNode registroPago = json.readTree(peticiones.get(1).cuerpo());
            assertEquals(101, registroPago.get("orderId").asLong());
            assertEquals("DEBITO", registroPago.get("metodoPago").asString());
            assertEquals(0, new BigDecimal("34990.50").compareTo(registroPago.get("monto").decimalValue()));
            JsonNode confirmacion = json.readTree(peticiones.get(3).cuerpo());
            assertEquals(101, confirmacion.get("orderId").asLong());
            assertEquals(2, confirmacion.get("cantidad").asLong());
            assertEquals("CANCELADO", json.readTree(peticiones.get(4).cuerpo()).get("estado").asString());
            assertEquals("ENTRADA", json.readTree(peticiones.get(6).cuerpo()).get("tipo").asString());
        } finally {
            servidor.stop(0);
        }
    }

    private record Peticion(String metodo, String ruta, String cuerpo) {
    }
}
