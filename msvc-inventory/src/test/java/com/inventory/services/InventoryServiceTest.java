package com.inventory.services;

import com.inventory.exceptions.InventoryException;
import com.inventory.models.Envio;
import com.inventory.models.Inventory;
import com.inventory.models.MovimientoInventario;
import com.inventory.models.dtos.*;
import com.inventory.repositories.InventoryRepository;
import com.inventory.repositories.MovimientoRepository;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class InventoryServiceTest {

    private static final String ID = "665f1c2ab4e8a91d2c3f0001";

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private MovimientoRepository movimientoRepository;

    @Mock
    private MongoTemplate mongoTemplate;

    @Mock
    private EnvioService envioService;

    @InjectMocks
    private InventoryServiceImpl inventoryService;

    private Inventory inventario;

    @BeforeEach
    public void setUp() {
        inventario = new Inventory();
        inventario.setId(ID);
        inventario.setProductId(100L);
        inventario.setStockDisponible(50L);
        inventario.setStockReservado(10L);
        inventario.setStockMinimo(5L);
        inventario.setUbicacion("Pasillo 3, Estante A");
        inventario.setFechaUltimaActualizacion(LocalDateTime.now());
    }

    private Inventory copiaCon(long disponible, long reservado) {
        Inventory inv = new Inventory();
        inv.setId(ID);
        inv.setProductId(100L);
        inv.setStockDisponible(disponible);
        inv.setStockReservado(reservado);
        inv.setStockMinimo(5L);
        inv.setUbicacion(inventario.getUbicacion());
        return inv;
    }

    private Inventory copiaCon(long disponible, long reservado, long enTransito) {
        Inventory inv = copiaCon(disponible, reservado);
        inv.setStockEnTransito(enTransito);
        return inv;
    }

    private void cuandoModificaDevuelve(Inventory resultado) {
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Inventory.class))).thenReturn(resultado);
    }

    private void cuandoBuscaPorIdDevuelve(Inventory inv) {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(inv));
        lenient().when(movimientoRepository.findByInventoryIdOrderByFechaDesc(ID)).thenReturn(List.of());
    }

    @Test
    @DisplayName("Debe listar inventarios con su historial en una sola consulta de movimientos")
    public void shouldFindAllWithMovimientos() {
        MovimientoInventario mov = new MovimientoInventario();
        mov.setId("m1");
        mov.setInventoryId(ID);
        mov.setTipo("ENTRADA");
        mov.setCantidad(50L);
        mov.setFecha(LocalDateTime.now());
        when(inventoryRepository.findAll()).thenReturn(List.of(inventario));
        when(movimientoRepository.findByInventoryIdIn(List.of(ID))).thenReturn(List.of(mov));

        List<InventoryDetalleDTO> resultado = inventoryService.findAll();

        assertThat(resultado).hasSize(1);
        assertThat(resultado.get(0).getMovimientosDTO()).hasSize(1);
        verify(movimientoRepository, times(1)).findByInventoryIdIn(anyList());
    }

    @Test
    @DisplayName("Debe exponer el orderId de los movimientos en el historial")
    public void shouldExposeOrderIdInHistorial() {
        MovimientoInventario mov = new MovimientoInventario();
        mov.setId("m2");
        mov.setInventoryId(ID);
        mov.setProductId(100L);
        mov.setTipo("SALIDA");
        mov.setCantidad(5L);
        mov.setOrderId(900L);
        mov.setFecha(LocalDateTime.now());
        when(inventoryRepository.findAll()).thenReturn(List.of(inventario));
        when(movimientoRepository.findByInventoryIdIn(List.of(ID))).thenReturn(List.of(mov));

        List<InventoryDetalleDTO> resultado = inventoryService.findAll();

        assertThat(resultado.get(0).getMovimientosDTO().get(0).getOrderId()).isEqualTo(900L);
    }

    @Test
    @DisplayName("Debe buscar un inventario por su ID")
    public void shouldFindById() {
        cuandoBuscaPorIdDevuelve(inventario);

        InventoryDetalleDTO dto = inventoryService.findByID(ID);

        assertThat(dto.getId()).isEqualTo(ID);
        assertThat(dto.getProductId()).isEqualTo(100L);
    }

    @Test
    @DisplayName("Debe lanzar excepción si el inventario no existe")
    public void shouldThrowWhenNotFound() {
        when(inventoryRepository.findById("x")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inventoryService.findByID("x"))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("no encontrado");
    }

    @Test
    @DisplayName("Debe crear un inventario y registrar sus movimientos iniciales")
    public void shouldSaveInventory() {
        InventorySaveDTO dto = new InventorySaveDTO();
        dto.setProductId(100L);
        dto.setStockDisponible(50L);
        dto.setStockReservado(0L);
        dto.setStockMinimo(5L);
        dto.setUbicacion("Pasillo 3, Estante A");
        MovimientoDetalleDTO mov = new MovimientoDetalleDTO();
        mov.setTipo("ENTRADA");
        mov.setCantidad(50L);
        dto.setMovimientosDTO(List.of(mov));

        when(inventoryRepository.insert(any(Inventory.class))).thenReturn(inventario);
        cuandoBuscaPorIdDevuelve(inventario);

        InventoryDetalleDTO resultado = inventoryService.save(dto);

        assertThat(resultado.getId()).isEqualTo(ID);
        verify(movimientoRepository).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("Debe rechazar un productId duplicado (índice único)")
    public void shouldRejectDuplicateProduct() {
        InventorySaveDTO dto = new InventorySaveDTO();
        dto.setProductId(100L);
        dto.setStockDisponible(1L);
        dto.setStockReservado(0L);
        dto.setStockMinimo(1L);
        dto.setUbicacion("A");
        when(inventoryRepository.insert(any(Inventory.class))).thenThrow(new DuplicateKeyException("dup"));

        assertThatThrownBy(() -> inventoryService.save(dto))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("Ya existe");
    }

    @Test
    @DisplayName("Debe lanzar excepción al actualizar stock a un valor negativo")
    public void shouldThrowWhenNegativeStock() {
        InventoryUpdateCantidadDisponibleDTO dto = new InventoryUpdateCantidadDisponibleDTO();
        dto.setStockDisponible(-5L);

        assertThatThrownBy(() -> inventoryService.updateCantidadDisponible(ID, dto))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("negativo");
        verify(inventoryRepository, never()).save(any());
    }

    @Test
    @DisplayName("Debe actualizar el stock disponible de forma atómica y registrar una ENTRADA por la diferencia")
    public void shouldUpdateCantidadDisponibleAtomically() {
        InventoryUpdateCantidadDisponibleDTO dto = new InventoryUpdateCantidadDisponibleDTO();
        dto.setStockDisponible(80L);
        cuandoModificaDevuelve(copiaCon(50, 10));
        cuandoBuscaPorIdDevuelve(copiaCon(80, 10));

        InventoryDetalleDTO resultado = inventoryService.updateCantidadDisponible(ID, dto);

        assertThat(resultado.getStockDisponible()).isEqualTo(80L);
        verify(inventoryRepository, never()).save(any());
        ArgumentCaptor<MovimientoInventario> captor = ArgumentCaptor.forClass(MovimientoInventario.class);
        verify(movimientoRepository).insert(captor.capture());
        assertThat(captor.getValue().getTipo()).isEqualTo("ENTRADA");
        assertThat(captor.getValue().getCantidad()).isEqualTo(30L);
        assertThat(captor.getValue().getOrderId()).isNull();
    }

    @Test
    @DisplayName("Debe registrar una SALIDA si el ajuste manual baja el stock")
    public void shouldRegisterSalidaWhenUpdateLowersStock() {
        InventoryUpdateCantidadDisponibleDTO dto = new InventoryUpdateCantidadDisponibleDTO();
        dto.setStockDisponible(20L);
        cuandoModificaDevuelve(copiaCon(50, 10));
        cuandoBuscaPorIdDevuelve(copiaCon(20, 10));

        inventoryService.updateCantidadDisponible(ID, dto);

        ArgumentCaptor<MovimientoInventario> captor = ArgumentCaptor.forClass(MovimientoInventario.class);
        verify(movimientoRepository).insert(captor.capture());
        assertThat(captor.getValue().getTipo()).isEqualTo("SALIDA");
        assertThat(captor.getValue().getCantidad()).isEqualTo(30L);
    }

    @Test
    @DisplayName("No debe registrar movimiento si el ajuste deja el mismo stock")
    public void shouldNotRegisterMovementWhenStockUnchanged() {
        InventoryUpdateCantidadDisponibleDTO dto = new InventoryUpdateCantidadDisponibleDTO();
        dto.setStockDisponible(50L);
        cuandoModificaDevuelve(copiaCon(50, 10));
        cuandoBuscaPorIdDevuelve(copiaCon(50, 10));

        inventoryService.updateCantidadDisponible(ID, dto);

        verify(movimientoRepository, never()).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("Debe lanzar excepción si el inventario a actualizar no existe")
    public void shouldThrowWhenUpdateNotFound() {
        InventoryUpdateCantidadDisponibleDTO dto = new InventoryUpdateCantidadDisponibleDTO();
        dto.setStockDisponible(80L);
        cuandoModificaDevuelve(null);

        assertThatThrownBy(() -> inventoryService.updateCantidadDisponible(ID, dto))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("no encontrado");
    }

    @Test
    @DisplayName("Debe eliminar el inventario y su historial si no tiene stock reservado")
    public void shouldDeleteById() {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(copiaCon(50, 0)));

        inventoryService.deleteById(ID);

        verify(movimientoRepository).deleteByInventoryId(ID);
        verify(inventoryRepository).delete(any(Inventory.class));
    }

    @Test
    @DisplayName("No debe eliminar un inventario con stock reservado")
    public void shouldNotDeleteWithReservedStock() {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(inventario));

        assertThatThrownBy(() -> inventoryService.deleteById(ID))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("reservados");
        verify(inventoryRepository, never()).delete(any());
    }

    @Test
    @DisplayName("No debe eliminar un inventario con stock en tránsito")
    public void shouldNotDeleteWithStockInTransit() {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(copiaCon(50, 0, 3)));

        assertThatThrownBy(() -> inventoryService.deleteById(ID))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("en tránsito");
        verify(inventoryRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Debe registrar una SALIDA cuando hay stock suficiente")
    public void shouldRegisterSalida() {
        InventoryMovimientoDTO dto = new InventoryMovimientoDTO();
        dto.setTipo("salida");
        dto.setCantidad(20L);
        cuandoModificaDevuelve(copiaCon(30, 10));
        cuandoBuscaPorIdDevuelve(copiaCon(30, 10));

        InventoryDetalleDTO resultado = inventoryService.registrarMovimiento(ID, dto);

        assertThat(resultado.getStockDisponible()).isEqualTo(30L);
        verify(movimientoRepository).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("Debe rechazar una SALIDA con stock insuficiente sin registrar movimiento")
    public void shouldRejectSalidaWithoutStock() {
        InventoryMovimientoDTO dto = new InventoryMovimientoDTO();
        dto.setTipo("SALIDA");
        dto.setCantidad(999L);
        cuandoModificaDevuelve(null);
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(inventario));

        assertThatThrownBy(() -> inventoryService.registrarMovimiento(ID, dto))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("Stock insuficiente");
        verify(movimientoRepository, never()).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("Debe rechazar un tipo de movimiento inválido")
    public void shouldRejectInvalidTipo() {
        InventoryMovimientoDTO dto = new InventoryMovimientoDTO();
        dto.setTipo("REGALO");
        dto.setCantidad(1L);

        assertThatThrownBy(() -> inventoryService.registrarMovimiento(ID, dto))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("ENTRADA o SALIDA");
    }

    @Test
    @DisplayName("Debe reservar stock de forma atómica")
    public void shouldReservarStock() {
        InventoryCantidadDTO dto = new InventoryCantidadDTO();
        dto.setCantidad(10L);
        cuandoModificaDevuelve(copiaCon(40, 20));
        cuandoBuscaPorIdDevuelve(copiaCon(40, 20));

        InventoryDetalleDTO resultado = inventoryService.reservarStock(100L, dto);

        assertThat(resultado.getStockDisponible()).isEqualTo(40L);
        assertThat(resultado.getStockReservado()).isEqualTo(20L);
    }

    @Test
    @DisplayName("Debe rechazar la reserva si el stock no alcanza")
    public void shouldRejectReservaWithoutStock() {
        InventoryCantidadDTO dto = new InventoryCantidadDTO();
        dto.setCantidad(100L);
        cuandoModificaDevuelve(null);
        when(inventoryRepository.findByProductId(100L)).thenReturn(List.of(inventario));

        assertThatThrownBy(() -> inventoryService.reservarStock(100L, dto))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("Stock insuficiente");
    }

    @Test
    @DisplayName("Debe confirmar la venta creando el envío y dejando el stock reservado, sin registrar SALIDA")
    public void shouldConfirmarVenta() {
        InventoryCantidadDTO dto = new InventoryCantidadDTO();
        dto.setCantidad(5L);
        dto.setOrderId(900L);
        Envio envio = new Envio();
        envio.setCodigoSeguimiento("GH-ABCDEFGHJK");
        when(inventoryRepository.findByProductId(100L)).thenReturn(List.of(inventario));
        when(envioService.registrarItem(900L, 100L, 5L)).thenReturn(envio);
        cuandoBuscaPorIdDevuelve(inventario);

        InventoryDetalleDTO resultado = inventoryService.confirmarVenta(100L, dto);

        assertThat(resultado.getCodigoSeguimiento()).isEqualTo("GH-ABCDEFGHJK");
        // El stock sigue reservado hasta que el envío se despache
        assertThat(resultado.getStockReservado()).isEqualTo(10L);
        verify(movimientoRepository, never()).insert(any(MovimientoInventario.class));
        verify(mongoTemplate, never()).findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Inventory.class));
    }

    @Test
    @DisplayName("Debe rechazar la confirmación de venta sin orderId")
    public void shouldRejectConfirmarVentaWithoutOrderId() {
        InventoryCantidadDTO dto = new InventoryCantidadDTO();
        dto.setCantidad(5L);

        assertThatThrownBy(() -> inventoryService.confirmarVenta(100L, dto))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("orderId");
        verifyNoInteractions(envioService);
        verify(movimientoRepository, never()).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("No debe crear el envío si se confirman más unidades de las reservadas")
    public void shouldNotCreateEnvioWhenConfirmExceedsReserved() {
        InventoryCantidadDTO dto = new InventoryCantidadDTO();
        dto.setCantidad(99L);
        dto.setOrderId(900L);
        when(inventoryRepository.findByProductId(100L)).thenReturn(List.of(inventario));

        assertThatThrownBy(() -> inventoryService.confirmarVenta(100L, dto))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("reservados");
        verifyNoInteractions(envioService);
        verify(movimientoRepository, never()).insert(any(MovimientoInventario.class));
    }

    @Test
    @DisplayName("Debe propagar el rechazo si la orden ya tiene confirmado el producto")
    public void shouldPropagateWhenOrderAlreadyConfirmed() {
        InventoryCantidadDTO dto = new InventoryCantidadDTO();
        dto.setCantidad(5L);
        dto.setOrderId(900L);
        when(inventoryRepository.findByProductId(100L)).thenReturn(List.of(inventario));
        when(envioService.registrarItem(900L, 100L, 5L))
                .thenThrow(new InventoryException("La orden 900 ya tiene confirmado el producto 100"));

        assertThatThrownBy(() -> inventoryService.confirmarVenta(100L, dto))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("ya tiene confirmado");
    }

    private void cuandoElHistorialSuma(long entradas, long salidas) {
        List<Document> grupos = new java.util.ArrayList<>();
        if (entradas > 0) grupos.add(new Document("_id", "ENTRADA").append("total", entradas));
        if (salidas > 0) grupos.add(new Document("_id", "SALIDA").append("total", salidas));
        when(mongoTemplate.aggregate(any(Aggregation.class), eq(MovimientoInventario.class), eq(Document.class)))
                .thenReturn(new AggregationResults<>(grupos, new Document()));
    }

    @Test
    @DisplayName("Debe conciliar cuando el stock físico coincide con el saldo del historial")
    public void shouldConciliarWhenBalanced() {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(copiaCon(40, 20)));
        cuandoElHistorialSuma(65L, 5L);

        ConciliacionDTO dto = inventoryService.conciliar(ID);

        assertThat(dto.getStockFisico()).isEqualTo(60L);
        assertThat(dto.getSaldoHistorial()).isEqualTo(60L);
        assertThat(dto.getDiferencia()).isZero();
        assertThat(dto.isCuadra()).isTrue();
    }

    @Test
    @DisplayName("Debe informar la diferencia cuando el historial no cuadra con el stock")
    public void shouldReportDifferenceWhenNotBalanced() {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(copiaCon(40, 20)));
        cuandoElHistorialSuma(50L, 0L);

        ConciliacionDTO dto = inventoryService.conciliar(ID);

        assertThat(dto.getTotalEntradas()).isEqualTo(50L);
        assertThat(dto.getTotalSalidas()).isZero();
        assertThat(dto.getDiferencia()).isEqualTo(10L);
        assertThat(dto.isCuadra()).isFalse();
    }

    @Test
    @DisplayName("Debe tratar un historial vacío como saldo cero")
    public void shouldConciliarWithEmptyHistorial() {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(copiaCon(40, 20)));
        cuandoElHistorialSuma(0L, 0L);

        ConciliacionDTO dto = inventoryService.conciliar(ID);

        assertThat(dto.getSaldoHistorial()).isZero();
        assertThat(dto.getDiferencia()).isEqualTo(60L);
        assertThat(dto.isCuadra()).isFalse();
    }

    @Test
    @DisplayName("Debe lanzar excepción al conciliar un inventario que no existe")
    public void shouldThrowWhenConciliarNotFound() {
        when(inventoryRepository.findById("x")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inventoryService.conciliar("x"))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("no encontrado");
    }

    @Test
    @DisplayName("Debe contar el stock en tránsito como parte del stock físico al conciliar")
    public void shouldConciliarCountingStockInTransit() {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(copiaCon(40, 10, 10)));
        cuandoElHistorialSuma(65L, 5L);

        ConciliacionDTO dto = inventoryService.conciliar(ID);

        assertThat(dto.getStockEnTransito()).isEqualTo(10L);
        assertThat(dto.getStockFisico()).isEqualTo(60L);
        assertThat(dto.getDiferencia()).isZero();
        assertThat(dto.isCuadra()).isTrue();
    }

    private Inventory inventarioBajo(String id, long disponible, long minimo) {
        Inventory inv = new Inventory();
        inv.setId(id);
        inv.setProductId(100L);
        inv.setStockDisponible(disponible);
        inv.setStockReservado(0L);
        inv.setStockMinimo(minimo);
        inv.setUbicacion("Bodega");
        return inv;
    }

    @Test
    @DisplayName("Debe reponer hasta el doble del mínimo filtrando por el stock leído y registrar la ENTRADA")
    public void shouldReponerStockBajoWithReadStockFilter() {
        Inventory bajo = inventarioBajo(ID, 3L, 5L);
        when(mongoTemplate.find(any(Query.class), eq(Inventory.class))).thenReturn(List.of(bajo));
        cuandoModificaDevuelve(inventarioBajo(ID, 10L, 5L));
        cuandoBuscaPorIdDevuelve(inventarioBajo(ID, 10L, 5L));

        List<InventoryDetalleDTO> repuestos = inventoryService.reponerStockBajo();

        assertThat(repuestos).hasSize(1);
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).findAndModify(query.capture(), update.capture(),
                any(FindAndModifyOptions.class), eq(Inventory.class));
        // El filtro incluye el stock leído (3): si cambió, no matchea
        assertThat(query.getValue().getQueryObject().get("stockDisponible")).isEqualTo(3L);
        Document inc = (Document) update.getValue().getUpdateObject().get("$inc");
        assertThat(inc.get("stockDisponible")).isEqualTo(7L);

        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<List> entradas = ArgumentCaptor.forClass(List.class);
        verify(movimientoRepository).insert(entradas.capture());
        assertThat(entradas.getValue()).hasSize(1);
        MovimientoInventario entrada = (MovimientoInventario) entradas.getValue().get(0);
        assertThat(entrada.getTipo()).isEqualTo("ENTRADA");
        assertThat(entrada.getCantidad()).isEqualTo(7L);
    }

    @Test
    @DisplayName("Debe omitir el inventario cuyo stock cambió mientras se leía, sin registrar ENTRADA")
    public void shouldSkipInventoryChangedWhileReading() {
        Inventory a = inventarioBajo("a", 3L, 5L);
        Inventory b = inventarioBajo("b", 2L, 5L);
        when(mongoTemplate.find(any(Query.class), eq(Inventory.class))).thenReturn(List.of(a, b));
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(Inventory.class)))
                .thenReturn(inventarioBajo("a", 10L, 5L), (Inventory) null);
        when(inventoryRepository.findById("a")).thenReturn(Optional.of(inventarioBajo("a", 10L, 5L)));

        List<InventoryDetalleDTO> repuestos = inventoryService.reponerStockBajo();

        assertThat(repuestos).hasSize(1);
        assertThat(repuestos.get(0).getId()).isEqualTo("a");
        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<List> entradas = ArgumentCaptor.forClass(List.class);
        verify(movimientoRepository).insert(entradas.capture());
        assertThat(entradas.getValue()).hasSize(1);
    }

    @Test
    @DisplayName("No debe registrar movimientos si no hay inventarios con stock bajo")
    public void shouldNotReponerWhenNothingIsLow() {
        when(mongoTemplate.find(any(Query.class), eq(Inventory.class))).thenReturn(List.of());

        assertThat(inventoryService.reponerStockBajo()).isEmpty();

        verify(movimientoRepository, never()).insert(anyList());
    }

    @Test
    @DisplayName("Debe liberar como máximo lo que hay reservado")
    public void shouldLiberarStock() {
        InventoryCantidadDTO dto = new InventoryCantidadDTO();
        dto.setCantidad(50L);
        when(inventoryRepository.findByProductId(100L)).thenReturn(List.of(inventario));
        cuandoModificaDevuelve(copiaCon(60, 0));
        cuandoBuscaPorIdDevuelve(copiaCon(60, 0));

        InventoryDetalleDTO resultado = inventoryService.liberarStock(100L, dto);

        assertThat(resultado.getStockDisponible()).isEqualTo(60L);
        assertThat(resultado.getStockReservado()).isZero();
    }
}