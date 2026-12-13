package com.gamehub.ordenes.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public final class OrdenDtos {

    private OrdenDtos() {
    }

    public record ItemOrden(
            @Schema(example = "1", minimum = "1") @NotNull @Positive Long productId,
            @Schema(example = "2", minimum = "1") @NotNull @Positive Integer cantidad,
            @Schema(description = "Precio unitario que se guarda en la orden", maximum = "99999999.99")
            @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal precioUnitario
    ) {
    }

    public record CrearOrdenSolicitud(
            @Schema(example = "42", minimum = "1") @NotNull @Positive Long userId,
            @NotNull @Size(min = 1, max = 20, message = "debe tener entre 1 y 20 ítems")
            List<@NotNull @Valid ItemOrden> items
    ) {
    }

    public record CambiarEstadoSolicitud(
            @Schema(description = "Estado de destino admitido por Oracle", example = "CANCELADA")
            @NotBlank @Size(max = 20) String estado
    ) {
    }

    public record OrdenCreada(@Schema(example = "101") long orderId) {
    }

    public record OrdenResumen(
            long orderId,
            long userId,
            @Schema(example = "PAGADA") String estado
    ) {
    }

    public record OrdenDetalle(
            long orderId,
            long userId,
            @Schema(example = "PAGADA") String estado,
            @Schema(description = "Suma de los ítems calculada por fn_calcular_total_orden; para órdenes sin ítems se usa el total guardado")
            BigDecimal total,
            List<ItemOrden> items
    ) {
    }

    public record ReportePlSql(
            @Schema(description = "Texto emitido por DBMS_OUTPUT") String salidaPlSql
    ) {
    }

    public record TotalPorEstado(
            @Schema(example = "PAGADA") String estado,
            @Schema(example = "12") long cantidad
    ) {
    }

    public record ResumenOrdenes(
            List<TotalPorEstado> estados,
            @Schema(description = "Texto emitido por DBMS_OUTPUT") String salidaPlSql
    ) {
    }
}
