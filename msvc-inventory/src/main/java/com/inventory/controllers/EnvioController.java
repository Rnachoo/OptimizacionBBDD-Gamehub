package com.inventory.controllers;

import com.inventory.models.EstadoEnvio;
import com.inventory.models.dtos.EnvioCambioEstadoDTO;
import com.inventory.models.dtos.EnvioDetalleDTO;
import com.inventory.models.dtos.EnvioEventoDTO;
import com.inventory.services.EnvioService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/envios")
@Validated
@Tag(name = "Envíos V1", description = "Ciclo de vida del envío de cada orden: seguimiento por código, cambio manual de estado y escaneo simulado del transportista")
public class EnvioController {

    @Autowired
    private EnvioService envioService;

    @GetMapping
    @Operation(summary = "Listar envíos", description = "Devuelve los envíos, del más reciente al más antiguo. Se puede filtrar por estado")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Operación exitosa"),
            @ApiResponse(responseCode = "400", description = "Estado inexistente")
    })
    public ResponseEntity<List<EnvioDetalleDTO>> listar(
            @Parameter(description = "Estado por el que se filtra (opcional)", example = "EN_TRANSPORTE")
            @RequestParam(required = false) EstadoEnvio estado
    ) {
        return ResponseEntity.ok(envioService.listar(estado));
    }

    @GetMapping("/{codigo}")
    @Operation(summary = "Buscar envío por código", description = "Devuelve el envío con su historial de estados y las transiciones permitidas desde el estado actual")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Envío encontrado"),
            @ApiResponse(responseCode = "404", description = "Envío no encontrado")
    })
    public ResponseEntity<EnvioDetalleDTO> buscarPorCodigo(
            @Parameter(description = "Código de seguimiento", required = true, example = "GH-ABCDEFGHJK")
            @PathVariable String codigo
    ) {
        return ResponseEntity.ok(envioService.buscarPorCodigo(codigo));
    }

    @PutMapping("/{codigo}/estado")
    @Operation(summary = "Cambiar el estado a mano", description = "Cambio manual (panel o Swagger). Mueve el stock según la transición y deja la nota en el historial")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Estado cambiado"),
            @ApiResponse(responseCode = "400", description = "Estado inexistente o datos inválidos"),
            @ApiResponse(responseCode = "404", description = "Envío no encontrado"),
            @ApiResponse(responseCode = "409", description = "Transición no permitida desde el estado actual")
    })
    public ResponseEntity<EnvioDetalleDTO> cambiarEstado(
            @Parameter(description = "Código de seguimiento", required = true, example = "GH-ABCDEFGHJK")
            @PathVariable String codigo,
            @Valid @RequestBody EnvioCambioEstadoDTO dto
    ) {
        return ResponseEntity.ok(envioService.cambiarEstadoManual(codigo, dto.getEstado(), dto.getNota()));
    }

    @PostMapping("/eventos")
    @Operation(summary = "Registrar un evento por código", description = "Simula el escaneo del transportista (RETIRADO o ENTREGADO). Repetir un evento ya aplicado devuelve 409 y no duplica nada")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Evento aplicado"),
            @ApiResponse(responseCode = "400", description = "Evento inexistente, o que solo se puede aplicar a mano"),
            @ApiResponse(responseCode = "404", description = "Código de seguimiento desconocido"),
            @ApiResponse(responseCode = "409", description = "Transición no permitida desde el estado actual")
    })
    public ResponseEntity<EnvioDetalleDTO> registrarEvento(@Valid @RequestBody EnvioEventoDTO dto) {
        return ResponseEntity.ok(envioService.aplicarEvento(dto.getCodigo(), dto.getEvento()));
    }
}