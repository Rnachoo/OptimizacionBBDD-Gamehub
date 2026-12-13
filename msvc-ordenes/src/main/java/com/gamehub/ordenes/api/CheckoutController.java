package com.gamehub.ordenes.api;

import com.gamehub.ordenes.api.dto.CheckoutDtos.CheckoutResultado;
import com.gamehub.ordenes.api.dto.CheckoutDtos.CheckoutSolicitud;
import com.gamehub.ordenes.api.dto.ErrorRespuesta;
import com.gamehub.ordenes.checkout.CheckoutService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Checkout")
public class CheckoutController {

    private final CheckoutService servicio;

    public CheckoutController(CheckoutService servicio) {
        this.servicio = servicio;
    }

    @PostMapping(value = "/api/v1/checkout", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Completar una compra con compensación",
            description = """
                    Reserva el stock, registra la orden, registra y aprueba el pago, confirma la venta
                    y marca la orden como PAGADA. Si un paso falla, la respuesta incluye los pasos
                    ejecutados e intentos de liberar el stock, rechazar el pago y cancelar la orden,
                    según cuáles se hayan registrado.
                    """)
    @ApiResponse(responseCode = "201", description = "Compra completada", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Solicitud inválida",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "409", description = "Stock insuficiente o pago rechazado",
            useReturnTypeSchema = true)
    @ApiResponse(responseCode = "503", description = "Dependencia no disponible durante la compra",
            useReturnTypeSchema = true)
    public ResponseEntity<CheckoutResultado> checkout(@Valid @RequestBody CheckoutSolicitud solicitud) {
        var ejecucion = servicio.checkout(solicitud);
        return ResponseEntity.status(ejecucion.estado()).body(ejecucion.resultado());
    }
}
