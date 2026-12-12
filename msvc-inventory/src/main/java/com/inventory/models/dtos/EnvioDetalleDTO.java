package com.inventory.models.dtos;

import com.inventory.models.EstadoEnvio;
import com.inventory.models.EventoEnvio;
import com.inventory.models.HistorialEstado;
import com.inventory.models.ItemEnvio;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@ToString
@NoArgsConstructor
public class EnvioDetalleDTO {
    private String id;
    private Long orderId;
    private String codigoSeguimiento;
    private EstadoEnvio estado;
    private List<ItemEnvio> items;
    private List<HistorialEstado> historialEstados;
    private List<EventoEnvio> transicionesPermitidas;
    private LocalDateTime fechaCreacion;
    private LocalDateTime fechaUltimaActualizacion;
}