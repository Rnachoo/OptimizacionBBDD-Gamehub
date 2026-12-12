package com.inventory.services;

import com.inventory.models.Envio;
import com.inventory.models.EstadoEnvio;
import com.inventory.models.EventoEnvio;
import com.inventory.models.dtos.EnvioDetalleDTO;

import java.util.List;

public interface EnvioService {
    Envio registrarItem(Long orderId, Long productId, Long cantidad);

    List<EnvioDetalleDTO> listar(EstadoEnvio estado);

    EnvioDetalleDTO buscarPorCodigo(String codigoSeguimiento);

    EnvioDetalleDTO cambiarEstadoManual(String codigoSeguimiento, EstadoEnvio destino, String nota);

    EnvioDetalleDTO aplicarEvento(String codigoSeguimiento, EventoEnvio evento);
}