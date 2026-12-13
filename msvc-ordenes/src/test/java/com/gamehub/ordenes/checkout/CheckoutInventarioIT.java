package com.gamehub.ordenes.checkout;

import com.gamehub.ordenes.api.dto.OrdenDtos.OrdenResumen;
import com.gamehub.ordenes.oracle.OrdenesOracle;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@EnabledIfSystemProperty(named = "gamehub.it.inventory-url", matches = "http://(127\\.0\\.0\\.1|localhost):[0-9]+")
class CheckoutInventarioIT {

    private static final String INVENTARIO = System.getProperty("gamehub.it.inventory-url");
    private static final JsonMapper JSON = new JsonMapper();
    private static final Map<Long, String> ESTADOS_PAGO = new ConcurrentHashMap<>();
    private static final HttpServer PAGOS = iniciarPagos();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort
    private int puertoOrdenes;

    @MockitoBean
    private OrdenesOracle ordenes;

    @DynamicPropertySource
    static void servicios(DynamicPropertyRegistry registro) {
        registro.add("INVENTARIO_API_URL", () -> INVENTARIO + "/api/v1/inventories");
        registro.add("ENVIOS_API_URL", () -> INVENTARIO + "/api/v1/envios");
        registro.add("PAGOS_API_URL", () -> "http://127.0.0.1:" + PAGOS.getAddress().getPort() + "/api/v1/pagos");
        registro.add("INVENTARIO_API_TOKEN", () -> "");
        registro.add("PAGOS_API_TOKEN", () -> "");
    }

    @AfterAll
    static void detenerPagos() {
        PAGOS.stop(0);
    }

    @Test
    void entregaRegistraSalidaVinculadaALaOrden() throws Exception {
        long orderId = 56001;
        simularOrden(orderId, "PAGADA");
        JsonNode antes = producto(1);

        var respuesta = comprar(1, 2, false);

        assertThat(respuesta.statusCode()).as(respuesta.body()).isEqualTo(201);
        JsonNode resultado = JSON.readTree(respuesta.body());
        assertThat(resultado.path("orderId").asLong()).isEqualTo(orderId);
        assertThat(resultado.path("resultado").asString()).isEqualTo("EXITOSO");
        assertThat(ESTADOS_PAGO.get(orderId + 100)).isEqualTo("APROBADO");
        verify(ordenes).cambiarEstado(orderId, "PAGADA");

        String codigo = resultado.path("codigoSeguimiento").asString();
        assertThat(codigo).isNotBlank();
        JsonNode reservado = producto(1);
        assertThat(reservado.path("stockDisponible").asLong()).isEqualTo(antes.path("stockDisponible").asLong() - 2);
        assertThat(reservado.path("stockReservado").asLong()).isEqualTo(antes.path("stockReservado").asLong() + 2);
        assertThat(reservado.path("movimientosDTO")).isEqualTo(antes.path("movimientosDTO"));

        JsonNode transporte = aplicarEvento(codigo, "RETIRADO");
        assertThat(transporte.path("estado").asString()).isEqualTo("EN_TRANSPORTE");
        assertThat(transporte.path("orderId").asLong()).isEqualTo(orderId);
        assertThat(producto(1).path("stockEnTransito").asLong()).isEqualTo(antes.path("stockEnTransito").asLong() + 2);

        JsonNode entrega = aplicarEvento(codigo, "ENTREGADO");
        assertThat(entrega.path("estado").asString()).isEqualTo("ENTREGADO");
        assertThat(entrega.path("orderId").asLong()).isEqualTo(orderId);
        JsonNode despues = producto(1);
        assertThat(despues.path("stockDisponible").asLong()).isEqualTo(antes.path("stockDisponible").asLong() - 2);
        assertThat(despues.path("stockEnTransito").asLong()).isEqualTo(antes.path("stockEnTransito").asLong());
        assertThat(despues.path("stockReservado").asLong()).isEqualTo(antes.path("stockReservado").asLong());
        assertThat(StreamSupport.stream(despues.path("movimientosDTO").spliterator(), false)
                .filter(movimiento -> movimiento.path("orderId").asLong() == orderId).toList())
                .singleElement().satisfies(movimiento -> {
                    assertThat(movimiento.path("tipo").asString()).isEqualTo("SALIDA");
                    assertThat(movimiento.path("cantidad").asLong()).isEqualTo(2);
                    assertThat(movimiento.path("productId").asLong()).isEqualTo(1);
                });
        System.out.printf("Compra exitosa: orden %d, pago %d, disponible de %d a %d, reservado de %d a %d, SALIDA de 2 en el historial.%n",
                orderId, orderId + 100, antes.path("stockDisponible").asLong(), despues.path("stockDisponible").asLong(),
                antes.path("stockReservado").asLong(), despues.path("stockReservado").asLong());
    }

    @Test
    void rechazoDePagoRestauraElStockYNoDejaSalida() throws Exception {
        long orderId = 56002;
        simularOrden(orderId, "CANCELADA");
        JsonNode antes = producto(2);

        var respuesta = comprar(2, 1, true);

        assertThat(respuesta.statusCode()).as(respuesta.body()).isEqualTo(409);
        assertThat(JSON.readTree(respuesta.body()).path("orderId").asLong()).isEqualTo(orderId);
        assertThat(ESTADOS_PAGO.get(orderId + 100)).isEqualTo("RECHAZADO");
        verify(ordenes).cambiarEstado(orderId, "CANCELADA");
        JsonNode despues = producto(2);
        assertThat(despues.path("stockDisponible")).isEqualTo(antes.path("stockDisponible"));
        assertThat(despues.path("stockReservado")).isEqualTo(antes.path("stockReservado"));
        assertThat(despues.path("movimientosDTO")).isEqualTo(antes.path("movimientosDTO"));
        System.out.printf("Rechazo: orden %d, pago %d, disponible %d, reservado %d; historial intacto.%n",
                orderId, orderId + 100, despues.path("stockDisponible").asLong(), despues.path("stockReservado").asLong());
    }

    private void simularOrden(long id, String estado) {
        when(ordenes.registrar(any())).thenReturn(id);
        when(ordenes.cambiarEstado(id, estado)).thenReturn(Optional.of(new OrdenResumen(id, 42, estado)));
    }

    private HttpResponse<String> comprar(long producto, int cantidad, boolean simularRechazo) throws Exception {
        String compra = JSON.writeValueAsString(Map.of("userId", 42, "medioPago", "DEBITO",
                "simularRechazoPago", simularRechazo,
                "items", new Object[]{Map.of("productId", producto, "cantidad", cantidad, "precioUnitario", 900)}));
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + puertoOrdenes + "/api/v1/checkout"))
                .timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(compra)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode aplicarEvento(String codigo, String evento) throws Exception {
        String cuerpo = JSON.writeValueAsString(Map.of("codigo", codigo, "evento", evento));
        var respuesta = HTTP.send(HttpRequest.newBuilder(URI.create(INVENTARIO + "/api/v1/envios/eventos"))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(respuesta.statusCode()).as(respuesta.body()).isEqualTo(200);
        return JSON.readTree(respuesta.body());
    }

    private JsonNode producto(long id) throws Exception {
        var respuesta = HTTP.send(HttpRequest.newBuilder(URI.create(INVENTARIO + "/api/v1/inventories/producto/" + id))
                .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(respuesta.statusCode()).as(respuesta.body()).isEqualTo(200);
        var inventarios = JSON.readTree(respuesta.body()).path("_embedded").path("inventoryDetalleDTOList");
        assertThat(inventarios.isArray()).as(respuesta.body()).isTrue();
        assertThat(inventarios.size()).as(respuesta.body()).isEqualTo(1);
        return inventarios.get(0);
    }

    private static HttpServer iniciarPagos() {
        try {
            var servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            servidor.createContext("/api/v1/pagos", CheckoutInventarioIT::simularPago);
            servidor.start();
            return servidor;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static void simularPago(HttpExchange peticion) throws IOException {
        try (peticion) {
            String ruta = peticion.getRequestURI().getPath();
            if ("POST".equals(peticion.getRequestMethod()) && "/api/v1/pagos".equals(ruta)) {
                var registro = JSON.readTree(peticion.getRequestBody());
                long id = registro.path("orderId").asLong() + 100;
                ESTADOS_PAGO.put(id, "PENDIENTE");
                byte[] cuerpo = JSON.writeValueAsBytes(Map.of("pagoId", id));
                peticion.getResponseHeaders().set("Content-Type", "application/json");
                peticion.sendResponseHeaders(201, cuerpo.length);
                peticion.getResponseBody().write(cuerpo);
                return;
            }
            if ("PUT".equals(peticion.getRequestMethod()) && ruta.matches("/api/v1/pagos/\\d+/(aprobar|rechazar)")) {
                String[] partes = ruta.split("/");
                long id = Long.parseLong(partes[4]);
                String estado = "aprobar".equals(partes[5]) ? "APROBADO" : "RECHAZADO";
                peticion.sendResponseHeaders(ESTADOS_PAGO.replace(id, estado) != null ? 204 : 404, -1);
                return;
            }
            peticion.sendResponseHeaders(404, -1);
        }
    }
}
