package com.gamehub.ordenes.api;

import com.gamehub.ordenes.api.dto.ErrorRespuesta;
import com.gamehub.ordenes.api.dto.OrdenDtos.CambiarEstadoSolicitud;
import com.gamehub.ordenes.api.dto.OrdenDtos.CrearOrdenSolicitud;
import com.gamehub.ordenes.api.dto.OrdenDtos.OrdenCreada;
import com.gamehub.ordenes.api.dto.OrdenDtos.OrdenDetalle;
import com.gamehub.ordenes.api.dto.OrdenDtos.OrdenResumen;
import com.gamehub.ordenes.api.dto.OrdenDtos.ReportePlSql;
import com.gamehub.ordenes.api.dto.OrdenDtos.ResumenOrdenes;
import com.gamehub.ordenes.oracle.OrdenesOracle;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping(value = "/api/v1/ordenes", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Órdenes")
@ApiResponse(responseCode = "400", description = "Solicitud o regla de orden inválida",
        content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
public class OrdenController {

    private final OrdenesOracle ordenes;

    public OrdenController(OrdenesOracle ordenes) {
        this.ordenes = ordenes;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Registrar una orden",
            description = "Convierte hasta 20 ítems en el VARRAY de Oracle y registra la orden en estado PENDIENTE.")
    @ApiResponse(responseCode = "201", description = "Orden registrada", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "500", description = "No se pudo confirmar el registro",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "503", description = "No se pudo conectar con Oracle",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    public ResponseEntity<OrdenCreada> crearOrden(@Valid @RequestBody CrearOrdenSolicitud solicitud) {
        long id = ordenes.registrar(solicitud);
        return ResponseEntity.created(URI.create("/api/v1/ordenes/" + id)).body(new OrdenCreada(id));
    }

    @GetMapping
    @Operation(summary = "Listar las últimas 50 órdenes",
            description = "Ordenadas por fecha y luego por ID, ambos de mayor a menor.")
    @ApiResponse(responseCode = "200", description = "Lista de hasta 50 órdenes", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "500", description = "No se pudo consultar el listado",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "503", description = "No se pudo conectar con Oracle",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    public ResponseEntity<List<OrdenResumen>> listarOrdenes() {
        return ResponseEntity.ok(ordenes.listarRecientes());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar el detalle de una orden")
    @ApiResponse(responseCode = "200", description = "Orden, ítems y total", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "Orden no encontrada",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "500", description = "No se pudo consultar la orden",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "503", description = "No se pudo conectar con Oracle",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    public ResponseEntity<OrdenDetalle> obtenerOrden(
            @Parameter(schema = @Schema(minimum = "1")) @PathVariable @Positive long id
    ) {
        OrdenDetalle detalle = ordenes.buscarDetalle(id).orElseThrow(() -> new OrdenNoEncontradaException(id));
        return ResponseEntity.ok(detalle);
    }

    @GetMapping({"/{idUsuario}/proceso", "/usuario/{idUsuario}/proceso"})
    @Operation(summary = "Procesar las órdenes de un usuario",
            description = "Devuelve el DBMS_OUTPUT de prc_procesar_ordenes_usuario. Si no emite líneas, salidaPlSql es un texto vacío.")
    @ApiResponse(responseCode = "200", description = "Salida del procedimiento", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "500", description = "No se pudo obtener la salida del procedimiento",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "503", description = "No se pudo conectar con Oracle",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    public ResponseEntity<ReportePlSql> procesarOrdenesUsuario(
            @Parameter(schema = @Schema(minimum = "1")) @PathVariable @Positive long idUsuario
    ) {
        return ResponseEntity.ok(new ReportePlSql(ordenes.procesarOrdenesUsuario(idUsuario)));
    }

    @GetMapping("/resumen")
    @Operation(summary = "Consultar el resumen de órdenes por estado",
            description = "Devuelve la cantidad de órdenes por estado y la salida de prc_reporte_resumen_ordenes.")
    @ApiResponse(responseCode = "200", description = "Resumen y salida del procedimiento", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "500", description = "No se pudo obtener el resumen",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "503", description = "No se pudo conectar con Oracle",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    public ResponseEntity<ResumenOrdenes> resumirOrdenes() {
        return ResponseEntity.ok(ordenes.resumirOrdenes());
    }

    @PostMapping("/cancelar-pendientes")
    @Operation(summary = "Cancelar órdenes pendientes por antigüedad",
            description = "Cancela las órdenes PENDIENTES que superan la antigüedad indicada y devuelve la salida de prc_cancelar_ordenes_pendientes.")
    @ApiResponse(responseCode = "200", description = "Salida del procedimiento", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "500", description = "No se pudo completar la cancelación",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "503", description = "No se pudo conectar con Oracle",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    public ResponseEntity<ReportePlSql> cancelarPendientes(
            @Parameter(description = "Antigüedad en días", example = "7",
                    schema = @Schema(type = "integer", format = "int32", minimum = "1"))
            @RequestParam @Positive int dias
    ) {
        return ResponseEntity.ok(new ReportePlSql(ordenes.cancelarPendientes(dias)));
    }

    @PutMapping(value = "/{id}/estado", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Actualizar el estado de una orden")
    @ApiResponse(responseCode = "200", description = "Orden con el estado actualizado", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "Orden no encontrada",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "500", description = "No se pudo completar la actualización",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    @ApiResponse(responseCode = "503", description = "No se pudo conectar con Oracle",
            content = @Content(schema = @Schema(implementation = ErrorRespuesta.class)))
    public ResponseEntity<OrdenResumen> cambiarEstado(
            @Parameter(schema = @Schema(type = "integer", format = "int64", minimum = "1"))
            @PathVariable @Positive long id,
            @Valid @RequestBody CambiarEstadoSolicitud solicitud
    ) {
        return ResponseEntity.ok(ordenes.cambiarEstado(id, solicitud.estado())
                .orElseThrow(() -> new OrdenNoEncontradaException(id)));
    }
}
