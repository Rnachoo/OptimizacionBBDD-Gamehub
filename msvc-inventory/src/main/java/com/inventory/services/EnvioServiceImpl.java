package com.inventory.services;

import com.inventory.exceptions.InventoryException;
import com.inventory.exceptions.TransicionInvalidaException;
import com.inventory.models.Envio;
import com.inventory.models.EstadoEnvio;
import com.inventory.models.EventoEnvio;
import com.inventory.models.HistorialEstado;
import com.inventory.models.Inventory;
import com.inventory.models.ItemEnvio;
import com.inventory.models.MotivoMovimiento;
import com.inventory.models.MovimientoInventario;
import com.inventory.models.dtos.EnvioDetalleDTO;
import com.inventory.repositories.EnvioRepository;
import com.inventory.repositories.MovimientoRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
@Slf4j
public class EnvioServiceImpl implements EnvioService {

    // Sin 0/O ni 1/I para que el código se pueda dictar sin confusiones
    private static final String ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired
    private EnvioRepository envioRepository;

    @Autowired
    private MovimientoRepository movimientoRepository;

    @Autowired
    private MongoTemplate mongoTemplate;

    // Un solo upsert atómico por orden. El filtro excluye los envíos que ya tienen ese producto
    // o que ya no están pendientes: en ese caso Mongo intenta insertar, choca con el índice único
    // de orderId y se rechaza. El estado inicial sale de la igualdad del filtro.
    @Override
    public Envio registrarItem(Long orderId, Long productId, Long cantidad) {
        LocalDateTime ahora = LocalDateTime.now();
        Query query = new Query(Criteria.where("orderId").is(orderId)
                .and("estado").is(EstadoEnvio.PENDIENTE_DESPACHO)
                .and("items.productId").ne(productId));

        HistorialEstado inicial = new HistorialEstado(ahora, EstadoEnvio.PENDIENTE_DESPACHO,
                HistorialEstado.Origen.CODIGO, "Envío creado al confirmar la venta");
        Update update = new Update()
                .push("items", new ItemEnvio(productId, cantidad))
                .setOnInsert("codigoSeguimiento", generarCodigo())
                .setOnInsert("historialEstados", List.of(inicial))
                .setOnInsert("fechaCreacion", ahora)
                .set("fechaUltimaActualizacion", ahora);

        try {
            return this.mongoTemplate.findAndModify(query, update,
                    FindAndModifyOptions.options().upsert(true).returnNew(true), Envio.class);
        } catch (DuplicateKeyException e) {
            throw new InventoryException("La orden " + orderId + " ya tiene confirmado el producto " + productId
                    + " o su envío ya no está pendiente de despacho");
        }
    }

    @Override
    public List<EnvioDetalleDTO> listar(EstadoEnvio estado) {
        List<Envio> envios = estado == null
                ? this.envioRepository.findAll()
                : this.envioRepository.findByEstado(estado);
        return envios.stream()
                .sorted(Comparator.comparing(Envio::getFechaCreacion).reversed())
                .map(this::toDTO)
                .toList();
    }

    @Override
    public EnvioDetalleDTO buscarPorCodigo(String codigoSeguimiento) {
        return toDTO(buscar(codigoSeguimiento));
    }

    @Transactional
    @Override
    public EnvioDetalleDTO cambiarEstadoManual(String codigoSeguimiento, EstadoEnvio destino, String nota) {
        EventoEnvio evento = EventoEnvio.paraDestino(destino).orElseThrow(
                () -> new TransicionInvalidaException("No se puede cambiar un envío al estado " + destino));
        return transicionar(codigoSeguimiento, evento, HistorialEstado.Origen.MANUAL, nota);
    }

    @Transactional
    @Override
    public EnvioDetalleDTO aplicarEvento(String codigoSeguimiento, EventoEnvio evento) {
        if (!evento.isPorCodigo()) {
            throw new InventoryException("El evento " + evento + " solo se puede aplicar manualmente");
        }
        return transicionar(codigoSeguimiento, evento, HistorialEstado.Origen.CODIGO, null);
    }

    // Ambos caminos (manual y por código) pasan por aquí y por la misma tabla de transiciones
    private EnvioDetalleDTO transicionar(String codigo, EventoEnvio evento, HistorialEstado.Origen origen, String nota) {
        Envio envio = buscar(codigo);
        EstadoEnvio actual = envio.getEstado();
        if (!TransicionEnvio.transicionPermitida(actual, evento)) {
            throw new TransicionInvalidaException("Transición inválida: no se puede aplicar " + evento
                    + " a un envío en estado " + actual);
        }

        // Se reclama la transición filtrando por el estado actual (mismo patrón que reservar):
        // si otro proceso la hizo antes, no matchea y no se toca el stock
        LocalDateTime ahora = LocalDateTime.now();
        Envio actualizado = this.mongoTemplate.findAndModify(
                new Query(Criteria.where("codigoSeguimiento").is(codigo).and("estado").is(actual)),
                new Update()
                        .set("estado", evento.getDestino())
                        .set("fechaUltimaActualizacion", ahora)
                        .push("historialEstados", new HistorialEstado(ahora, evento.getDestino(), origen, nota)),
                FindAndModifyOptions.options().returnNew(true), Envio.class);
        if (actualizado == null) {
            throw new TransicionInvalidaException("El envío " + codigo + " cambió de estado mientras se procesaba");
        }

        moverStock(actualizado, evento);
        log.info("Envío " + codigo + ": " + actual + " -> " + evento.getDestino() + " (" + origen + ")");
        return toDTO(actualizado);
    }

    // Efecto de cada evento en el stock. Si algo no cuadra se lanza la excepción y @Transactional
    // revierte también el cambio de estado
    private void moverStock(Envio envio, EventoEnvio evento) {
        // Iniciar la devolución solo cambia el estado: las unidades todavía no han vuelto a la bodega
        if (evento == EventoEnvio.DEVOLUCION_INICIADA) {
            return;
        }

        for (ItemEnvio item : envio.getItems()) {
            Long productId = item.getProductId();
            Long cantidad = item.getCantidad();

            Inventory inventory = switch (evento) {
                case RETIRADO -> actualizarStock(
                        Criteria.where("productId").is(productId).and("stockReservado").gte(cantidad),
                        new Update().inc("stockReservado", -cantidad).inc("stockEnTransito", cantidad));
                case ENTREGADO -> actualizarStock(
                        Criteria.where("productId").is(productId).and("stockEnTransito").gte(cantidad),
                        new Update().inc("stockEnTransito", -cantidad));
                case CANCELADO -> actualizarStock(
                        Criteria.where("productId").is(productId).and("stockReservado").gte(cantidad),
                        new Update().inc("stockReservado", -cantidad).inc("stockDisponible", cantidad));
                case DEVOLUCION_RECIBIDA -> actualizarStock(
                        Criteria.where("productId").is(productId),
                        new Update().inc("stockEnRevision", cantidad));
                case REINTEGRADO -> actualizarStock(
                        Criteria.where("productId").is(productId).and("stockEnRevision").gte(cantidad),
                        new Update().inc("stockEnRevision", -cantidad).inc("stockDisponible", cantidad));
                case DESCARTADO -> actualizarStock(
                        Criteria.where("productId").is(productId).and("stockEnRevision").gte(cantidad),
                        new Update().inc("stockEnRevision", -cantidad));
                case DEVOLUCION_INICIADA -> throw new IllegalStateException("DEVOLUCION_INICIADA no mueve stock");
            };
            if (inventory == null) {
                throw new InventoryException("Stock inconsistente del producto " + productId + ": no alcanza para aplicar "
                        + evento + " al envío " + envio.getCodigoSeguimiento());
            }

            // Los movimientos con orderId dejan la trazabilidad orden -> stock
            switch (evento) {
                case ENTREGADO -> registrarMovimiento(inventory, "SALIDA", cantidad, envio.getOrderId(), MotivoMovimiento.VENTA);
                case DEVOLUCION_RECIBIDA -> registrarMovimiento(inventory, "ENTRADA", cantidad, envio.getOrderId(), MotivoMovimiento.DEVOLUCION);
                case DESCARTADO -> registrarMovimiento(inventory, "SALIDA", cantidad, envio.getOrderId(), MotivoMovimiento.MERMA);
                default -> {
                    // RETIRADO, CANCELADO y REINTEGRADO solo mueven unidades entre estados: sin movimiento
                }
            }
        }
    }

    private Inventory actualizarStock(Criteria filtro, Update update) {
        update.set("fechaUltimaActualizacion", LocalDateTime.now());
        return this.mongoTemplate.findAndModify(new Query(filtro), update,
                FindAndModifyOptions.options().returnNew(true), Inventory.class);
    }

    private void registrarMovimiento(Inventory inventory, String tipo, Long cantidad, Long orderId, MotivoMovimiento motivo) {
        MovimientoInventario mov = new MovimientoInventario();
        mov.setInventoryId(inventory.getId());
        mov.setProductId(inventory.getProductId());
        mov.setTipo(tipo);
        mov.setCantidad(cantidad);
        mov.setFecha(LocalDateTime.now());
        mov.setOrderId(orderId);
        mov.setMotivo(motivo);
        this.movimientoRepository.insert(mov);
    }

    private Envio buscar(String codigoSeguimiento) {
        return this.envioRepository.findByCodigoSeguimiento(codigoSeguimiento).orElseThrow(
                () -> new InventoryException("Envío con código " + codigoSeguimiento + " no encontrado"));
    }

    private String generarCodigo() {
        StringBuilder codigo = new StringBuilder("GH-");
        for (int i = 0; i < 10; i++) {
            codigo.append(ALFABETO.charAt(RANDOM.nextInt(ALFABETO.length())));
        }
        return codigo.toString();
    }

    private EnvioDetalleDTO toDTO(Envio envio) {
        EnvioDetalleDTO dto = new EnvioDetalleDTO();
        dto.setId(envio.getId());
        dto.setOrderId(envio.getOrderId());
        dto.setCodigoSeguimiento(envio.getCodigoSeguimiento());
        dto.setEstado(envio.getEstado());
        dto.setItems(envio.getItems());
        dto.setHistorialEstados(envio.getHistorialEstados());
        dto.setTransicionesPermitidas(new ArrayList<>(TransicionEnvio.eventosPermitidos(envio.getEstado())));
        dto.setFechaCreacion(envio.getFechaCreacion());
        dto.setFechaUltimaActualizacion(envio.getFechaUltimaActualizacion());
        return dto;
    }
}