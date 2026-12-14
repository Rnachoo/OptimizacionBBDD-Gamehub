package com.gamehub.pagos;

import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/pagos")
@CrossOrigin(origins = "${gamehub.frontend-origin}")
@Profile("dev")
public class PagosController {
    private final PagosService pagos;

    public PagosController(PagosService pagos) {
        this.pagos = pagos;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PagosService.Pago registrar(@Valid @RequestBody Solicitud solicitud) {
        return pagos.registrar(solicitud.orderId(), solicitud.monto(), solicitud.metodoPago());
    }

    @PutMapping("/{id}/aprobar")
    public PagosService.Pago aprobar(@PathVariable @Positive long id) {
        return pagos.aprobar(id);
    }

    @PutMapping("/{id}/rechazar")
    public PagosService.Pago rechazar(@PathVariable @Positive long id) {
        return pagos.rechazar(id);
    }

    @GetMapping("/pendientes")
    public PagosService.Pendientes pendientes() {
        return pagos.pendientes();
    }

    @PostMapping("/lote-aprobacion")
    public PagosService.Lote lote(@RequestParam @NotBlank String metodo) {
        return pagos.aprobarLote(metodo);
    }

    public record Solicitud(
        @NotNull @Positive Long orderId,
        @NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal monto,
        @NotBlank String metodoPago
    ) {}
}
