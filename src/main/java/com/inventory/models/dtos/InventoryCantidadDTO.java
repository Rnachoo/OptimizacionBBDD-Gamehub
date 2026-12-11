package com.inventory.models.dtos;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

@Getter
@Setter
@ToString
@NoArgsConstructor
public class InventoryCantidadDTO {
    @NotNull(message = "La cantidad es obligatoria")
    private Long cantidad;

    // Obligatorio solo al confirmar una venta (el servicio lo valida); reservar y liberar lo ignoran
    @Positive(message = "El orderId debe ser mayor que cero")
    private Long orderId;
}