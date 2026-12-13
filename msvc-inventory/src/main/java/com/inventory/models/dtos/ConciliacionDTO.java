package com.inventory.models.dtos;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

@Getter
@Setter
@ToString
@NoArgsConstructor
public class ConciliacionDTO {
    private String inventoryId;
    private Long productId;
    private Long stockDisponible;
    private Long stockReservado;
    private Long stockEnTransito;
    private Long stockEnRevision;
    // Unidades físicas: disponible + reservado + en tránsito + en revisión
    private Long stockFisico;
    private Long totalEntradas;
    private Long totalSalidas;
    // Entradas - salidas del historial
    private Long saldoHistorial;
    // stockFisico - saldoHistorial (0 cuando todo cuadra)
    private Long diferencia;
    private boolean cuadra;
}