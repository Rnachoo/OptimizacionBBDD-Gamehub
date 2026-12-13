package com.inventory.services;

import com.inventory.exceptions.InventoryException;
import com.inventory.models.Inventory;
import com.inventory.models.MotivoMovimiento;
import com.inventory.models.MovimientoInventario;
import com.inventory.models.dtos.ConciliacionDTO;
import com.inventory.models.dtos.InventoryDetalleDTO;
import com.inventory.models.dtos.InventoryMovimientoDTO;
import com.inventory.models.dtos.InventoryUpdateCantidadDisponibleDTO;
import com.inventory.repositories.InventoryRepository;
import com.inventory.repositories.MovimientoRepository;
import org.bson.Document;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

// Cubre el motivo de los movimientos (N2) y el stock en revisión en la conciliación y el borrado
@ExtendWith(MockitoExtension.class)
public class InventoryServiceMotivosTest {

    private static final String ID = "665f1c2ab4e8a91d2c3f0001";

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private MovimientoRepository movimientoRepository;

    @Mock
    private MongoTemplate mongoTemplate;

    @InjectMocks
    private InventoryServiceImpl inventoryService;

    private Inventory inventario(long disponible, long reservado, long enRevision, long minimo) {
        Inventory inv = new Inventory();
        inv.setId(ID);
        inv.setProductId(100L);
        inv.setStockDisponible(disponible);
        inv.setStockReservado(reservado);
        inv.setStockEnRevision(enRevision);
        inv.setStockMinimo(minimo);
        inv.setUbicacion("Bodega");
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

    private void cuandoElHistorialSuma(long entradas, long salidas) {
        List<Document> grupos = new ArrayList<>();
        if (entradas > 0) grupos.add(new Document("_id", "ENTRADA").append("total", entradas));
        if (salidas > 0) grupos.add(new Document("_id", "SALIDA").append("total", salidas));
        when(mongoTemplate.aggregate(any(Aggregation.class), eq(MovimientoInventario.class), eq(Document.class)))
                .thenReturn(new AggregationResults<>(grupos, new Document()));
    }

    @Test
    @DisplayName("El ajuste manual de cantidad debe quedar en el historial con motivo AJUSTE")
    public void shouldRegisterAjusteOnManualUpdate() {
        InventoryUpdateCantidadDisponibleDTO dto = new InventoryUpdateCantidadDisponibleDTO();
        dto.setStockDisponible(80L);
        cuandoModificaDevuelve(inventario(50, 10, 0, 5));
        cuandoBuscaPorIdDevuelve(inventario(80, 10, 0, 5));

        inventoryService.updateCantidadDisponible(ID, dto);

        ArgumentCaptor<MovimientoInventario> captor = ArgumentCaptor.forClass(MovimientoInventario.class);
        verify(movimientoRepository).insert(captor.capture());
        assertThat(captor.getValue().getMotivo()).isEqualTo(MotivoMovimiento.AJUSTE);
    }

    @Test
    @DisplayName("El movimiento manual de stock debe quedar con motivo AJUSTE")
    public void shouldRegisterAjusteOnManualMovement() {
        InventoryMovimientoDTO dto = new InventoryMovimientoDTO();
        dto.setTipo("ENTRADA");
        dto.setCantidad(20L);
        cuandoModificaDevuelve(inventario(70, 10, 0, 5));
        cuandoBuscaPorIdDevuelve(inventario(70, 10, 0, 5));

        InventoryDetalleDTO resultado = inventoryService.registrarMovimiento(ID, dto);

        assertThat(resultado.getStockDisponible()).isEqualTo(70L);
        ArgumentCaptor<MovimientoInventario> captor = ArgumentCaptor.forClass(MovimientoInventario.class);
        verify(movimientoRepository).insert(captor.capture());
        assertThat(captor.getValue().getMotivo()).isEqualTo(MotivoMovimiento.AJUSTE);
    }

    @Test
    @DisplayName("La reposición masiva debe registrar las ENTRADAS con motivo REPOSICION")
    public void shouldRegisterReposicionOnBulkRestock() {
        when(mongoTemplate.find(any(Query.class), eq(Inventory.class)))
                .thenReturn(List.of(inventario(3, 0, 0, 5)));
        cuandoModificaDevuelve(inventario(10, 0, 0, 5));
        cuandoBuscaPorIdDevuelve(inventario(10, 0, 0, 5));

        inventoryService.reponerStockBajo();

        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<List> entradas = ArgumentCaptor.forClass(List.class);
        verify(movimientoRepository).insert(entradas.capture());
        MovimientoInventario entrada = (MovimientoInventario) entradas.getValue().get(0);
        assertThat(entrada.getMotivo()).isEqualTo(MotivoMovimiento.REPOSICION);
    }

    @Test
    @DisplayName("Debe contar el stock en revisión como parte del stock físico al conciliar")
    public void shouldConciliarCountingStockInRevision() {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(inventario(40, 10, 10, 5)));
        cuandoElHistorialSuma(65L, 5L);

        ConciliacionDTO dto = inventoryService.conciliar(ID);

        assertThat(dto.getStockEnRevision()).isEqualTo(10L);
        assertThat(dto.getStockFisico()).isEqualTo(60L);
        assertThat(dto.getDiferencia()).isZero();
        assertThat(dto.isCuadra()).isTrue();
    }

    @Test
    @DisplayName("No debe eliminar un inventario con stock en revisión")
    public void shouldNotDeleteWithStockInRevision() {
        when(inventoryRepository.findById(ID)).thenReturn(Optional.of(inventario(50, 0, 3, 5)));

        assertThatThrownBy(() -> inventoryService.deleteById(ID))
                .isInstanceOf(InventoryException.class)
                .hasMessageContaining("en revisión");
        verify(inventoryRepository, never()).delete(any());
    }
}