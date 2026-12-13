package com.gamehub.ordenes.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record ErrorRespuesta(
        @Schema(example = "El carrito debe tener entre 1 y 20 ítems.") String mensaje
) {
}
