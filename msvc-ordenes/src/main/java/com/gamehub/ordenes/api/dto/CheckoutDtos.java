package com.gamehub.ordenes.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.gamehub.ordenes.api.dto.OrdenDtos.ItemOrden;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Objects;

public final class CheckoutDtos {

    private CheckoutDtos() {
    }

    public record CheckoutSolicitud(
            @Schema(example = "42", minimum = "1") @NotNull @Positive Long userId,
            @Schema(description = "Medio admitido por el servicio de Pagos", example = "DEBITO")
            @NotBlank String medioPago,
            @NotNull @Size(min = 1, max = 20, message = "debe tener entre 1 y 20 ítems")
            List<@NotNull @Valid ItemOrden> items,
            @Schema(description = "Provoca un rechazo de pago durante la demo", defaultValue = "false")
            Boolean simularRechazoPago
    ) {
        public CheckoutSolicitud {
            simularRechazoPago = Objects.requireNonNullElse(simularRechazoPago, false);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CheckoutResultado(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Resultado resultado,
            @Schema(description = "Presente si se registró una orden") Long orderId,
            @Schema(description = "Presente si se registró un pago") Long pagoId,
            @Schema(description = "Código devuelto al crear el envío en Inventario", example = "GH-101")
            String codigoSeguimiento,
            @Schema(description = "Pasos ejecutados en orden, incluidos los intentos de compensación",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            List<PasoCheckout> pasos,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String mensaje
    ) {
    }

    public record PasoCheckout(
            @Schema(example = "RESERVAR_STOCK") String paso,
            Motor motor,
            Resultado resultado,
            String mensaje
    ) {
    }

    public enum Motor {
        MONGODB, ORACLE
    }

    public enum Resultado {
        EXITOSO, FALLIDO
    }
}
