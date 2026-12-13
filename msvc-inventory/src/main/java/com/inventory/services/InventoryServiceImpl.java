package com.inventory.services;

import com.inventory.exceptions.InventoryException;
import com.inventory.models.Envio;
import com.inventory.models.Inventory;
import com.inventory.models.MotivoMovimiento;
import com.inventory.models.MovimientoInventario;
import com.inventory.models.dtos.*;
import com.inventory.repositories.InventoryRepository;
import com.inventory.repositories.MovimientoRepository;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.MongoExpression;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Slf4j
public class InventoryServiceImpl implements InventoryService {

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private MovimientoRepository movimientoRepository;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private EnvioService envioService;

    @Override
    public List<InventoryDetalleDTO> findAllByProduct(Long productId) {
        log.info("Listando inventario del producto " + productId);
        return conMovimientos(this.inventoryRepository.findByProductId(productId));
    }

    @Override
    public List<InventoryDetalleDTO> findAll() {
        log.info("Listando todos los inventarios");
        return conMovimientos(this.inventoryRepository.findAll());
    }

    @Override
    public InventoryDetalleDTO findByID(String id) {
        Inventory inventory = buscar(id);
        return toDTO(inventory, this.movimientoRepository.findByInventoryIdOrderByFechaDesc(id));
    }

    @Transactional
    @Override
    public InventoryDetalleDTO save(InventorySaveDTO dto) {
        Inventory inventory = new Inventory();
        inventory.setProductId(dto.getProductId());
        inventory.setStockDisponible(dto.getStockDisponible());
        inventory.setStockReservado(dto.getStockReservado());
        inventory.setStockMinimo(dto.getStockMinimo());
        inventory.setUbicacion(dto.getUbicacion());
        inventory.setFechaUltimaActualizacion(LocalDateTime.now());

        try {
            inventory = this.inventoryRepository.insert(inventory);
        } catch (DuplicateKeyException e) {
            throw new InventoryException("Ya existe un inventario para el producto " + dto.getProductId());
        }

        if (dto.getMovimientosDTO() != null) {
            for (MovimientoDetalleDTO mov : dto.getMovimientosDTO()) {
                registrarEnHistorial(inventory, mov.getTipo(), mov.getCantidad(), mov.getMotivo());
            }
        }
        log.info("Inventario " + inventory.getId() + " creado");
        return findByID(inventory.getId());
    }

    @Transactional
    @Override
    public InventoryDetalleDTO updateCantidadDisponible(String id, InventoryUpdateCantidadDisponibleDTO dto) {
        Long nuevo = dto.getStockDisponible();
        if (nuevo < 0) {
            throw new InventoryException("El stock disponible no puede quedar en negativo.");
        }
        // Atómico: devuelve el documento ANTERIOR en la misma operación que aplica el cambio,
        // así la diferencia es exacta aunque otro proceso modifique el stock al mismo tiempo
        Inventory anterior = this.mongoTemplate.findAndModify(
                new Query(Criteria.where("_id").is(id)),
                new Update().set("stockDisponible", nuevo).set("fechaUltimaActualizacion", LocalDateTime.now()),
                FindAndModifyOptions.options().returnNew(false), Inventory.class);
        if (anterior == null) {
            throw new InventoryException("Inventario con ID " + id + " no encontrado");
        }

        // El ajuste queda en el historial como ENTRADA o SALIDA por la diferencia
        long diferencia = nuevo - anterior.getStockDisponible();
        if (diferencia != 0) {
            registrarEnHistorial(anterior, diferencia > 0 ? "ENTRADA" : "SALIDA", Math.abs(diferencia), MotivoMovimiento.AJUSTE);
        }
        log.info("Ajuste manual del inventario " + id + ": " + anterior.getStockDisponible() + " -> " + nuevo);
        return findByID(id);
    }

    @Transactional
    @Override
    public void deleteById(String id) {
        Inventory inventory = buscar(id);
        if (inventory.getStockReservado() > 0 || enTransito(inventory) > 0 || enRevision(inventory) > 0) {
            throw new InventoryException("No se puede eliminar el inventario dado que hay productos reservados, en tránsito o en revisión");
        }
        this.movimientoRepository.deleteByInventoryId(id);
        this.inventoryRepository.delete(inventory);
        log.info("Inventario " + id + " y su historial eliminados");
    }

    @Override
    public InventoryDetalleDTO reservarStock(Long productId, InventoryCantidadDTO cantidadDTO) {
        Long cantidad = cantidadDTO.getCantidad();
        Inventory inventory = modificarAtomico(
                Criteria.where("productId").is(productId).and("stockDisponible").gte(cantidad),
                new Update().inc("stockDisponible", -cantidad).inc("stockReservado", cantidad));
        if (inventory == null) {
            Inventory actual = buscarPorProducto(productId);
            throw new InventoryException("Stock insuficiente, Solicitado:" + cantidad + ", Disponible:" + actual.getStockDisponible());
        }
        return findByID(inventory.getId());
    }

    @Transactional
    @Override
    public InventoryDetalleDTO confirmarVenta(Long productId, InventoryCantidadDTO cantidadDTO) {
        Long cantidad = cantidadDTO.getCantidad();
        Long orderId = cantidadDTO.getOrderId();
        if (orderId == null) {
            throw new InventoryException("El orderId es obligatorio para confirmar una venta");
        }

        // Las unidades siguen reservadas hasta que el envío se despache: aquí solo se valida
        // que alcance lo reservado y se crea (o completa) el envío de la orden
        Inventory inventory = buscarPorProducto(productId);
        if (inventory.getStockReservado() < cantidad) {
            throw new InventoryException("Error: Se estan intentado confirmar mas productos de los reservados");
        }

        Envio envio = this.envioService.registrarItem(orderId, productId, cantidad);

        log.info("Venta confirmada: " + cantidad + " unidades del producto " + productId + " para la orden " + orderId
                + " (envío " + envio.getCodigoSeguimiento() + ")");
        InventoryDetalleDTO dto = findByID(inventory.getId());
        dto.setCodigoSeguimiento(envio.getCodigoSeguimiento());
        return dto;
    }

    @Override
    public InventoryDetalleDTO liberarStock(Long productId, InventoryCantidadDTO cantidadDTO) {
        Inventory actual = buscarPorProducto(productId);
        long cantidad = Math.min(cantidadDTO.getCantidad(), actual.getStockReservado());
        Inventory inventory = modificarAtomico(
                Criteria.where("productId").is(productId).and("stockReservado").gte(cantidad),
                new Update().inc("stockReservado", -cantidad).inc("stockDisponible", cantidad));
        if (inventory == null) {
            throw new InventoryException("La reserva cambió mientras se liberaba, intenta de nuevo");
        }
        return findByID(inventory.getId());
    }

    @Transactional
    @Override
    public InventoryDetalleDTO registrarMovimiento(String id, InventoryMovimientoDTO movimientoDTO) {
        String tipo = movimientoDTO.getTipo().trim().toUpperCase();
        Long cantidad = movimientoDTO.getCantidad();
        if (!tipo.equals("ENTRADA") && !tipo.equals("SALIDA")) {
            throw new InventoryException("El tipo de movimiento debe ser ENTRADA o SALIDA");
        }

        Criteria filtro = Criteria.where("_id").is(id);
        Update update = new Update();
        if (tipo.equals("SALIDA")) {
            filtro.and("stockDisponible").gte(cantidad);
            update.inc("stockDisponible", -cantidad);
        } else {
            update.inc("stockDisponible", cantidad);
        }

        Inventory inventory = modificarAtomico(filtro, update);
        if (inventory == null) {
            Inventory actual = buscar(id);
            throw new InventoryException("Stock insuficiente, Solicitado:" + cantidad + ", Disponible:" + actual.getStockDisponible());
        }

        registrarEnHistorial(inventory, tipo, cantidad, MotivoMovimiento.AJUSTE);
        log.info("Movimiento " + tipo + " de " + cantidad + " en inventario " + id);
        return findByID(id);
    }

    @Override
    public InventoryDetalleDTO actualizarStockMinimo(String id, InventoryMinimoDTO minimoDTO) {
        Inventory inventory = modificarAtomico(Criteria.where("_id").is(id),
                new Update().set("stockMinimo", minimoDTO.getStockMinimo()));
        if (inventory == null) {
            throw new InventoryException("Inventario con ID " + id + " no encontrado");
        }
        return findByID(id);
    }

    // Un findAndModify por inventario cuyo filtro incluye el stock que se leyó: si otro proceso lo
    // cambió entre la lectura y la escritura, no matchea, se omite y no queda ENTRADA sin respaldo
    @Transactional
    @Override
    public List<InventoryDetalleDTO> reponerStockBajo() {
        Query stockBajo = new Query(Criteria.expr(
                MongoExpression.create("{ $lte: ['$stockDisponible', '$stockMinimo'] }")));
        List<Inventory> bajos = this.mongoTemplate.find(stockBajo, Inventory.class);
        if (bajos.isEmpty()) return List.of();

        LocalDateTime ahora = LocalDateTime.now();
        List<MovimientoInventario> entradas = new ArrayList<>();
        List<String> ids = new ArrayList<>();

        for (Inventory inv : bajos) {
            long cantidad = inv.getStockMinimo() * 2 - inv.getStockDisponible();
            if (cantidad <= 0) continue;

            Inventory repuesto = this.mongoTemplate.findAndModify(
                    new Query(Criteria.where("_id").is(inv.getId()).and("stockDisponible").is(inv.getStockDisponible())),
                    new Update().inc("stockDisponible", cantidad).set("fechaUltimaActualizacion", ahora),
                    FindAndModifyOptions.options().returnNew(true), Inventory.class);
            if (repuesto == null) {
                log.warn("Reposición omitida: el stock del inventario " + inv.getId() + " cambió mientras se leía");
                continue;
            }
            entradas.add(nuevoMovimiento(repuesto, "ENTRADA", cantidad, ahora, MotivoMovimiento.REPOSICION));
            ids.add(repuesto.getId());
        }
        if (ids.isEmpty()) return List.of();

        this.movimientoRepository.insert(entradas);
        log.info("Reposición masiva: " + ids.size() + " inventarios repuestos");
        return ids.stream().map(this::findByID).toList();
    }

    // Compara el stock físico con el saldo del historial (equivalente a prc_auditar_historial_stock de Oracle)
    @Override
    public ConciliacionDTO conciliar(String id) {
        Inventory inventory = buscar(id);

        // Un solo $group en el servidor: suma las cantidades por tipo sin traer el historial a la aplicación
        Aggregation agregacion = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("inventoryId").is(id)),
                Aggregation.group("tipo").sum("cantidad").as("total"));

        long entradas = 0L;
        long salidas = 0L;
        for (Document doc : this.mongoTemplate
                .aggregate(agregacion, MovimientoInventario.class, Document.class).getMappedResults()) {
            long total = ((Number) doc.get("total")).longValue();
            if ("ENTRADA".equals(doc.getString("_id"))) {
                entradas = total;
            } else if ("SALIDA".equals(doc.getString("_id"))) {
                salidas = total;
            }
        }

        long fisico = stockFisico(inventory);
        long saldo = entradas - salidas;

        ConciliacionDTO dto = new ConciliacionDTO();
        dto.setInventoryId(inventory.getId());
        dto.setProductId(inventory.getProductId());
        dto.setStockDisponible(inventory.getStockDisponible());
        dto.setStockReservado(inventory.getStockReservado());
        dto.setStockEnTransito(enTransito(inventory));
        dto.setStockEnRevision(enRevision(inventory));
        dto.setStockFisico(fisico);
        dto.setTotalEntradas(entradas);
        dto.setTotalSalidas(salidas);
        dto.setSaldoHistorial(saldo);
        dto.setDiferencia(fisico - saldo);
        dto.setCuadra(fisico == saldo);
        return dto;
    }

    // Unidades físicas del producto: disponible + reservado + en tránsito + en revisión.
    // Si se agregan más estados de stock, se suman aquí
    private long stockFisico(Inventory inventory) {
        return inventory.getStockDisponible() + inventory.getStockReservado()
                + enTransito(inventory) + enRevision(inventory);
    }

    private long enTransito(Inventory inventory) {
        return inventory.getStockEnTransito() == null ? 0L : inventory.getStockEnTransito();
    }

    private long enRevision(Inventory inventory) {
        return inventory.getStockEnRevision() == null ? 0L : inventory.getStockEnRevision();
    }

    // Equivalente al FOR UPDATE de Oracle: el filtro y el $inc ocurren en una sola operación atómica
    private Inventory modificarAtomico(Criteria filtro, Update update) {
        update.set("fechaUltimaActualizacion", LocalDateTime.now());
        return this.mongoTemplate.findAndModify(new Query(filtro), update,
                FindAndModifyOptions.options().returnNew(true), Inventory.class);
    }

    private void registrarEnHistorial(Inventory inventory, String tipo, Long cantidad, MotivoMovimiento motivo) {
        this.movimientoRepository.insert(nuevoMovimiento(inventory, tipo, cantidad, LocalDateTime.now(), motivo));
    }

    private MovimientoInventario nuevoMovimiento(Inventory inventory, String tipo, Long cantidad,
                                                 LocalDateTime fecha, MotivoMovimiento motivo) {
        MovimientoInventario mov = new MovimientoInventario();
        mov.setInventoryId(inventory.getId());
        mov.setProductId(inventory.getProductId());
        mov.setTipo(tipo);
        mov.setCantidad(cantidad);
        mov.setFecha(fecha);
        mov.setMotivo(motivo);
        return mov;
    }

    private Inventory buscar(String id) {
        return this.inventoryRepository.findById(id).orElseThrow(
                () -> new InventoryException("Inventario con ID " + id + " no encontrado"));
    }

    private Inventory buscarPorProducto(Long productId) {
        return this.inventoryRepository.findByProductId(productId).stream().findFirst().orElseThrow(
                () -> new InventoryException("Inventario no encontrado para el producto con id " + productId));
    }

    // Una sola consulta para todos los historiales (evita N+1, el "JOIN" se hace en la aplicación)
    private List<InventoryDetalleDTO> conMovimientos(List<Inventory> inventarios) {
        List<String> ids = inventarios.stream().map(Inventory::getId).toList();
        Map<String, List<MovimientoInventario>> porInventario = this.movimientoRepository.findByInventoryIdIn(ids)
                .stream().collect(Collectors.groupingBy(MovimientoInventario::getInventoryId));
        return inventarios.stream()
                .map(inv -> toDTO(inv, porInventario.getOrDefault(inv.getId(), List.of())))
                .toList();
    }

    private InventoryDetalleDTO toDTO(Inventory inventory, List<MovimientoInventario> movimientos) {
        InventoryDetalleDTO dto = new InventoryDetalleDTO();
        dto.setId(inventory.getId());
        dto.setProductId(inventory.getProductId());
        dto.setStockDisponible(inventory.getStockDisponible());
        dto.setStockReservado(inventory.getStockReservado());
        dto.setStockEnTransito(enTransito(inventory));
        dto.setStockEnRevision(enRevision(inventory));
        dto.setStockMinimo(inventory.getStockMinimo());
        dto.setUbicacion(inventory.getUbicacion());
        dto.setMovimientosDTO(movimientos.stream()
                .sorted((a, b) -> b.getFecha().compareTo(a.getFecha()))
                .map(mov -> {
                    MovimientoDetalleDTO m = new MovimientoDetalleDTO();
                    m.setId(mov.getId());
                    m.setProductId(mov.getProductId());
                    m.setTipo(mov.getTipo());
                    m.setCantidad(mov.getCantidad());
                    m.setFecha(mov.getFecha());
                    m.setOrderId(mov.getOrderId());
                    m.setMotivo(mov.getMotivo());
                    return m;
                }).toList());
        return dto;
    }
}