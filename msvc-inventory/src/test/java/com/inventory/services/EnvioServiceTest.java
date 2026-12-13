package com.inventory.services;

import com.inventory.exceptions.InventoryException;
import com.inventory.exceptions.TransicionInvalidaException;
import com.inventory.models.Envio;
import com.inventory.models.EstadoEnvio;
import com.inventory.models.EventoEnvio;
import com.inventory.models.Inventory;
import com.inventory.models.ItemEnvio;
import com.inventory.models.MotivoMovimiento;
import com.inventory.models.MovimientoInventario;
import com.inventory.models.dtos.EnvioDetalleDTO;
import com.inventory.repositories.EnvioRepository;
import com.inventory.repositories.MovimientoRepository;
import org.bson.Document;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class EnvioServiceTest {

    private static final String CODIGO = "GH-ABCDEFGHJK";
    private static final String INV_ID = "665f1c2ab4e8a91d2c3f0001";

    @Mock
    private EnvioRepository envioRepository;

    @Mock
    private MovimientoRepository movimientoRepository;

    @Mock
    private MongoTemplate mongoTemplate;

    @InjectMocks
    private EnvioServiceImpl envioService;

    private Envio envioEn(EstadoEnvio estado, ItemEnvio... items) {
        Envio envio = new Envio();
        envio.setId("e1");
        envio.setOrderId(900L);
        envio.setCodigoSeguimiento(CODIGO);
        envio.setEstado(estado);
        envio.setItems(new ArrayList<>(List.of(items)));
        envio.setFechaCreacion(LocalDateTime.now());
        return envio;
    }

    private Inventory inventario(long disponible, long reservado, long enTransito) {
        Inventory inv = new Inventory();
        inv.setId(INV_ID);
        inv.setProductId(100L);
        inv.setStockDisponible(disponible);
        inv.setStockReservado(reservado);
        inv.setStockEnTransito(enTransito);
        inv.setStockMinimo(5L);
        inv.setUbicacion("Bodega");
        return inv;
    }

    private void cuandoExisteEnvio(Envio envio) {
        when(envioRepository.findByCodigoSeguimiento(CODIGO)).thenReturn(Optional.of(envio));
    }

    // Resultado de la operación atómica que reclama la transición (o crea el envío)
    private void cuandoElEnvioSeReclama(Envio resultado) {
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Envio.class))).thenReturn(resultado);
    }

    // Resultado de la operación atómica sobre el stock del inventario
    private void cuandoElStockSeMueve(Inventory resultado) {
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Inventory.class))).thenReturn(resultado);
    }

    // Captura el $inc que se aplicó al stock del inventario
    private Document incrementosAlStock() {
        ArgumentCaptor<Update> updateStock = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).findAndModify(any(Query.class), updateStock.capture(),
                any(FindAndModifyOptions.class), eq(Inventory.class));
        return (Document) updateStock.getValue().getUpdateObject().get("$inc");
    }

    // ---------------------------------------------------------------- creación del envío

    @Test
    @DisplayName("Debe crear el envío con un upsert atómico y un código de seguimiento nuevo")
    public void shouldRegisterItemWithUpsert() {
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.PENDIENTE_DESPACHO, new ItemEnvio(100L, 5L)));

        Envio resultado = envioService.registrarItem(900L, 100L, 5L);

        assertThat(resultado.getCodigoSeguimiento()).isEqualTo(CODIGO);
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        ArgumentCaptor<FindAndModifyOptions> opciones = ArgumentCaptor.forClass(FindAndModifyOptions.class);
        verify(mongoTemplate).findAndModify(query.capture(), update.capture(), opciones.capture(), eq(Envio.class));
        assertThat(opciones.getValue().isUpsert()).isTrue();
        assertThat(opciones.getValue().isReturnNew()).isTrue();
        // El filtro busca la orden pendiente; el estado inicial sale de la igualdad del filtro
        Document filtro = query.getValue().getQueryObject();
        assertThat(filtro.get("orderId")).isEqualTo(900L);
        assertThat(filtro.get("estado")).isEqualTo(EstadoEnvio.PENDIENTE_DESPACHO);
        Document alInsertar = (Document) update.getValue().getUpdateObject().get("$setOnInsert");
        assertThat(alInsertar.getString("codigoSeguimiento")).startsWith("GH-").hasSize(13);
    }

    @Test
    @DisplayName("Debe rechazar un producto ya confirmado en la orden (índice único de orderId)")
    public void shouldRejectDuplicateItem() {
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Envio.class))).thenThrow(new DuplicateKeyException("dup"));

        assertThatThrownBy(() -> envioService.registrarItem(900L, 100L, 5L))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("ya tiene confirmado");
    }

    // ---------------------------------------------------------------- despacho, entrega y cancelación

    @Test
    @DisplayName("Debe despachar a mano: reclama la transición por el estado actual y pasa reservado a en tránsito")
    public void shouldDispatchManually() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.PENDIENTE_DESPACHO, new ItemEnvio(100L, 5L)));
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.EN_TRANSPORTE, new ItemEnvio(100L, 5L)));
        cuandoElStockSeMueve(inventario(40, 5, 5));

        EnvioDetalleDTO resultado = envioService.cambiarEstadoManual(CODIGO, EstadoEnvio.EN_TRANSPORTE, "Retiro en bodega");

        assertThat(resultado.getEstado()).isEqualTo(EstadoEnvio.EN_TRANSPORTE);
        assertThat(resultado.getTransicionesPermitidas()).containsExactly(EventoEnvio.ENTREGADO);

        // La transición se reclama filtrando por el estado actual
        ArgumentCaptor<Query> queryEnvio = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateEnvio = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).findAndModify(queryEnvio.capture(), updateEnvio.capture(),
                any(FindAndModifyOptions.class), eq(Envio.class));
        assertThat(queryEnvio.getValue().getQueryObject().get("codigoSeguimiento")).isEqualTo(CODIGO);
        assertThat(queryEnvio.getValue().getQueryObject().get("estado")).isEqualTo(EstadoEnvio.PENDIENTE_DESPACHO);
        Document set = (Document) updateEnvio.getValue().getUpdateObject().get("$set");
        assertThat(set.get("estado")).isEqualTo(EstadoEnvio.EN_TRANSPORTE);

        // El stock pasa de reservado a en tránsito, sin movimiento en el historial
        Document inc = incrementosAlStock();
        assertThat(inc.get("stockReservado")).isEqualTo(-5L);
        assertThat(inc.get("stockEnTransito")).isEqualTo(5L);
        verify(movimientoRepository, never()).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("Debe entregar por código: saca de en tránsito y registra la SALIDA de venta con el orderId")
    public void shouldDeliverByCodeAndRegisterSalida() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.EN_TRANSPORTE, new ItemEnvio(100L, 5L)));
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.ENTREGADO, new ItemEnvio(100L, 5L)));
        cuandoElStockSeMueve(inventario(40, 0, 0));

        EnvioDetalleDTO resultado = envioService.aplicarEvento(CODIGO, EventoEnvio.ENTREGADO);

        assertThat(resultado.getEstado()).isEqualTo(EstadoEnvio.ENTREGADO);
        // Desde ENTREGADO solo se puede iniciar una devolución
        assertThat(resultado.getTransicionesPermitidas()).containsExactly(EventoEnvio.DEVOLUCION_INICIADA);

        assertThat(incrementosAlStock().get("stockEnTransito")).isEqualTo(-5L);

        ArgumentCaptor<MovimientoInventario> salida = ArgumentCaptor.forClass(MovimientoInventario.class);
        verify(movimientoRepository).insert(salida.capture());
        assertThat(salida.getValue().getTipo()).isEqualTo("SALIDA");
        assertThat(salida.getValue().getCantidad()).isEqualTo(5L);
        assertThat(salida.getValue().getOrderId()).isEqualTo(900L);
        assertThat(salida.getValue().getMotivo()).isEqualTo(MotivoMovimiento.VENTA);
        assertThat(salida.getValue().getInventoryId()).isEqualTo(INV_ID);
    }

    @Test
    @DisplayName("Debe cancelar un envío pendiente devolviendo el stock de reservado a disponible, sin movimiento")
    public void shouldCancelPendingEnvio() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.PENDIENTE_DESPACHO, new ItemEnvio(100L, 5L)));
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.CANCELADO, new ItemEnvio(100L, 5L)));
        cuandoElStockSeMueve(inventario(45, 0, 0));

        EnvioDetalleDTO resultado = envioService.cambiarEstadoManual(CODIGO, EstadoEnvio.CANCELADO, "Cliente desistió");

        assertThat(resultado.getEstado()).isEqualTo(EstadoEnvio.CANCELADO);
        Document inc = incrementosAlStock();
        assertThat(inc.get("stockReservado")).isEqualTo(-5L);
        assertThat(inc.get("stockDisponible")).isEqualTo(5L);
        verify(movimientoRepository, never()).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("Debe rechazar cancelar un envío que ya va en transporte, sin tocar el stock")
    public void shouldRejectCancelWhileInTransit() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.EN_TRANSPORTE, new ItemEnvio(100L, 5L)));

        assertThatThrownBy(() -> envioService.cambiarEstadoManual(CODIGO, EstadoEnvio.CANCELADO, null))
                .isInstanceOf(TransicionInvalidaException.class)
                .hasMessageContaining("Transición inválida");
        verifyNoInteractions(mongoTemplate, movimientoRepository);
    }

    @Test
    @DisplayName("Debe rechazar entregar dos veces el mismo envío")
    public void shouldRejectDeliveringTwice() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.ENTREGADO, new ItemEnvio(100L, 5L)));

        assertThatThrownBy(() -> envioService.aplicarEvento(CODIGO, EventoEnvio.ENTREGADO))
                .isInstanceOf(TransicionInvalidaException.class);
        verifyNoInteractions(mongoTemplate, movimientoRepository);
    }

    // ---------------------------------------------------------------- devoluciones

    @Test
    @DisplayName("Debe iniciar la devolución por código sin mover stock ni registrar movimientos")
    public void shouldStartReturnWithoutMovingStock() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.ENTREGADO, new ItemEnvio(100L, 5L)));
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.DEVOLUCION_SOLICITADA, new ItemEnvio(100L, 5L)));

        EnvioDetalleDTO resultado = envioService.aplicarEvento(CODIGO, EventoEnvio.DEVOLUCION_INICIADA);

        assertThat(resultado.getEstado()).isEqualTo(EstadoEnvio.DEVOLUCION_SOLICITADA);
        assertThat(resultado.getTransicionesPermitidas()).containsExactly(EventoEnvio.DEVOLUCION_RECIBIDA);
        verify(mongoTemplate, never()).findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Inventory.class));
        verifyNoInteractions(movimientoRepository);
    }

    @Test
    @DisplayName("Debe recibir la devolución: suma a en revisión y registra una ENTRADA con motivo DEVOLUCION")
    public void shouldReceiveReturnAsEntradaInRevision() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.DEVOLUCION_SOLICITADA, new ItemEnvio(100L, 5L)));
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.EN_REVISION, new ItemEnvio(100L, 5L)));
        cuandoElStockSeMueve(inventario(40, 0, 0));

        EnvioDetalleDTO resultado = envioService.aplicarEvento(CODIGO, EventoEnvio.DEVOLUCION_RECIBIDA);

        assertThat(resultado.getEstado()).isEqualTo(EstadoEnvio.EN_REVISION);
        assertThat(resultado.getTransicionesPermitidas())
                .containsExactlyInAnyOrder(EventoEnvio.REINTEGRADO, EventoEnvio.DESCARTADO);
        assertThat(incrementosAlStock().get("stockEnRevision")).isEqualTo(5L);

        ArgumentCaptor<MovimientoInventario> entrada = ArgumentCaptor.forClass(MovimientoInventario.class);
        verify(movimientoRepository).insert(entrada.capture());
        assertThat(entrada.getValue().getTipo()).isEqualTo("ENTRADA");
        assertThat(entrada.getValue().getCantidad()).isEqualTo(5L);
        assertThat(entrada.getValue().getOrderId()).isEqualTo(900L);
        assertThat(entrada.getValue().getMotivo()).isEqualTo(MotivoMovimiento.DEVOLUCION);
    }

    @Test
    @DisplayName("Debe reintegrar a mano: pasa de en revisión a disponible, sin movimiento")
    public void shouldReintegrateManually() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.EN_REVISION, new ItemEnvio(100L, 5L)));
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.REINTEGRADO, new ItemEnvio(100L, 5L)));
        cuandoElStockSeMueve(inventario(45, 0, 0));

        EnvioDetalleDTO resultado = envioService.cambiarEstadoManual(CODIGO, EstadoEnvio.REINTEGRADO, "Producto en buen estado");

        assertThat(resultado.getEstado()).isEqualTo(EstadoEnvio.REINTEGRADO);
        assertThat(resultado.getTransicionesPermitidas()).isEmpty();
        Document inc = incrementosAlStock();
        assertThat(inc.get("stockEnRevision")).isEqualTo(-5L);
        assertThat(inc.get("stockDisponible")).isEqualTo(5L);
        verify(movimientoRepository, never()).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("Debe descartar a mano: sale de en revisión y registra una SALIDA con motivo MERMA")
    public void shouldDiscardManuallyAsMerma() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.EN_REVISION, new ItemEnvio(100L, 5L)));
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.DESCARTADO, new ItemEnvio(100L, 5L)));
        cuandoElStockSeMueve(inventario(40, 0, 0));

        EnvioDetalleDTO resultado = envioService.cambiarEstadoManual(CODIGO, EstadoEnvio.DESCARTADO, "Producto dañado");

        assertThat(resultado.getEstado()).isEqualTo(EstadoEnvio.DESCARTADO);
        assertThat(incrementosAlStock().get("stockEnRevision")).isEqualTo(-5L);

        ArgumentCaptor<MovimientoInventario> salida = ArgumentCaptor.forClass(MovimientoInventario.class);
        verify(movimientoRepository).insert(salida.capture());
        assertThat(salida.getValue().getTipo()).isEqualTo("SALIDA");
        assertThat(salida.getValue().getCantidad()).isEqualTo(5L);
        assertThat(salida.getValue().getOrderId()).isEqualTo(900L);
        assertThat(salida.getValue().getMotivo()).isEqualTo(MotivoMovimiento.MERMA);
    }

    @Test
    @DisplayName("Debe rechazar la devolución de un envío que no se ha entregado")
    public void shouldRejectReturnOfShipmentNotDelivered() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.EN_TRANSPORTE, new ItemEnvio(100L, 5L)));

        assertThatThrownBy(() -> envioService.cambiarEstadoManual(CODIGO, EstadoEnvio.DEVOLUCION_SOLICITADA, null))
                .isInstanceOf(TransicionInvalidaException.class);
        verifyNoInteractions(mongoTemplate, movimientoRepository);
    }

    @Test
    @DisplayName("Debe rechazar reintegrar una devolución que aún no se recibe")
    public void shouldRejectReintegrateBeforeReceiving() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.DEVOLUCION_SOLICITADA, new ItemEnvio(100L, 5L)));

        assertThatThrownBy(() -> envioService.cambiarEstadoManual(CODIGO, EstadoEnvio.REINTEGRADO, null))
                .isInstanceOf(TransicionInvalidaException.class);
        verifyNoInteractions(mongoTemplate, movimientoRepository);
    }

    @Test
    @DisplayName("Debe rechazar una segunda devolución sobre un envío ya reintegrado")
    public void shouldRejectSecondReturn() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.REINTEGRADO, new ItemEnvio(100L, 5L)));

        assertThatThrownBy(() -> envioService.aplicarEvento(CODIGO, EventoEnvio.DEVOLUCION_INICIADA))
                .isInstanceOf(TransicionInvalidaException.class);
        verifyNoInteractions(mongoTemplate, movimientoRepository);
    }

    // ---------------------------------------------------------------- reglas generales

    @ParameterizedTest(name = "{0} solo se puede aplicar a mano")
    @EnumSource(value = EventoEnvio.class, names = {"CANCELADO", "REINTEGRADO", "DESCARTADO"})
    @DisplayName("Debe rechazar por código los eventos que solo se pueden aplicar a mano")
    public void shouldRejectManualOnlyEventsByCode(EventoEnvio evento) {
        assertThatThrownBy(() -> envioService.aplicarEvento(CODIGO, evento))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("manualmente");
        verifyNoInteractions(envioRepository, mongoTemplate);
    }

    @Test
    @DisplayName("Debe responder no encontrado con un código de seguimiento desconocido")
    public void shouldThrowWhenCodeIsUnknown() {
        when(envioRepository.findByCodigoSeguimiento("GH-NOEXISTE")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> envioService.aplicarEvento("GH-NOEXISTE", EventoEnvio.RETIRADO))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("no encontrado");
        verifyNoInteractions(mongoTemplate);
    }

    @Test
    @DisplayName("Debe rechazar la transición si otro proceso cambió el estado antes, sin tocar el stock")
    public void shouldRejectWhenTransitionWasClaimedByAnotherProcess() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.PENDIENTE_DESPACHO, new ItemEnvio(100L, 5L)));
        cuandoElEnvioSeReclama(null);

        assertThatThrownBy(() -> envioService.aplicarEvento(CODIGO, EventoEnvio.RETIRADO))
                .isInstanceOf(TransicionInvalidaException.class)
                .hasMessageContaining("cambió de estado");
        verify(mongoTemplate, never()).findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Inventory.class));
        verify(movimientoRepository, never()).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("Debe lanzar excepción si el stock no alcanza para aplicar la transición")
    public void shouldThrowWhenStockIsInconsistent() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.PENDIENTE_DESPACHO, new ItemEnvio(100L, 5L)));
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.EN_TRANSPORTE, new ItemEnvio(100L, 5L)));
        cuandoElStockSeMueve(null);

        assertThatThrownBy(() -> envioService.aplicarEvento(CODIGO, EventoEnvio.RETIRADO))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("Stock inconsistente");
    }

    @Test
    @DisplayName("Debe rechazar un cambio manual al estado inicial")
    public void shouldRejectManualChangeToInitialState() {
        assertThatThrownBy(() -> envioService.cambiarEstadoManual(CODIGO, EstadoEnvio.PENDIENTE_DESPACHO, null))
                .isInstanceOf(TransicionInvalidaException.class)
                .hasMessageContaining("No se puede cambiar");
        verifyNoInteractions(envioRepository, mongoTemplate);
    }

    @Test
    @DisplayName("Debe mover el stock de cada ítem del envío")
    public void shouldMoveStockForEveryItem() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.PENDIENTE_DESPACHO, new ItemEnvio(100L, 5L), new ItemEnvio(200L, 2L)));
        cuandoElEnvioSeReclama(envioEn(EstadoEnvio.EN_TRANSPORTE, new ItemEnvio(100L, 5L), new ItemEnvio(200L, 2L)));
        cuandoElStockSeMueve(inventario(40, 5, 5));

        envioService.aplicarEvento(CODIGO, EventoEnvio.RETIRADO);

        verify(mongoTemplate, times(2)).findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Inventory.class));
    }

    @Test
    @DisplayName("Debe buscar un envío con las transiciones permitidas desde su estado")
    public void shouldFindByCodeWithAllowedTransitions() {
        cuandoExisteEnvio(envioEn(EstadoEnvio.PENDIENTE_DESPACHO, new ItemEnvio(100L, 5L)));

        EnvioDetalleDTO resultado = envioService.buscarPorCodigo(CODIGO);

        assertThat(resultado.getCodigoSeguimiento()).isEqualTo(CODIGO);
        assertThat(resultado.getTransicionesPermitidas())
                .containsExactlyInAnyOrder(EventoEnvio.RETIRADO, EventoEnvio.CANCELADO);
    }

    @Test
    @DisplayName("Debe listar los envíos del más reciente al más antiguo")
    public void shouldListNewestFirst() {
        Envio viejo = envioEn(EstadoEnvio.PENDIENTE_DESPACHO, new ItemEnvio(100L, 1L));
        viejo.setCodigoSeguimiento("GH-VIEJO");
        viejo.setFechaCreacion(LocalDateTime.now().minusDays(1));
        Envio nuevo = envioEn(EstadoEnvio.PENDIENTE_DESPACHO, new ItemEnvio(100L, 1L));
        nuevo.setCodigoSeguimiento("GH-NUEVO");
        when(envioRepository.findAll()).thenReturn(List.of(viejo, nuevo));

        List<EnvioDetalleDTO> resultado = envioService.listar(null);

        assertThat(resultado).extracting(EnvioDetalleDTO::getCodigoSeguimiento)
                .containsExactly("GH-NUEVO", "GH-VIEJO");
    }

    @Test
    @DisplayName("Debe filtrar los envíos por estado")
    public void shouldListByState() {
        when(envioRepository.findByEstado(EstadoEnvio.EN_TRANSPORTE))
                .thenReturn(List.of(envioEn(EstadoEnvio.EN_TRANSPORTE, new ItemEnvio(100L, 1L))));

        List<EnvioDetalleDTO> resultado = envioService.listar(EstadoEnvio.EN_TRANSPORTE);

        assertThat(resultado).hasSize(1);
        verify(envioRepository, never()).findAll();
    }
}