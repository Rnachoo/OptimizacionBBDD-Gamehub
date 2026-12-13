package com.inventory.models.dtos;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import java.util.List;

@Getter
@Setter
@ToString
@NoArgsConstructor
public class InventoryDetalleDTO {
    private String id;
    private Long productId;
    private Long stockDisponible;
    private Long stockReservado;
    private Long stockEnTransito;
    private Long stockEnRevision;
    private Long stockMinimo;
    private String ubicacion;
    private String codigoSeguimiento;
    private List<MovimientoDetalleDTO> movimientosDTO;
}