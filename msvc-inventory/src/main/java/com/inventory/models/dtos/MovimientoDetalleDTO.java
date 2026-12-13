package com.inventory.models.dtos;

import com.inventory.models.MotivoMovimiento;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.time.LocalDateTime;

@Getter
@Setter
@ToString
@NoArgsConstructor
public class MovimientoDetalleDTO {
    private String id;
    private Long productId;
    private String tipo;
    private Long cantidad;
    private LocalDateTime fecha;
    private Long orderId;
    private MotivoMovimiento motivo;
}