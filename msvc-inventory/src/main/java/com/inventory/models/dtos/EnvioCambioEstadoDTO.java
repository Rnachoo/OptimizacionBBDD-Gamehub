package com.inventory.models.dtos;

import com.inventory.models.EstadoEnvio;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

@Getter
@Setter
@ToString
@NoArgsConstructor
public class EnvioCambioEstadoDTO {

    @NotNull(message = "El estado es obligatorio")
    private EstadoEnvio estado;

    @Size(max = 200, message = "La nota no puede superar los 200 caracteres")
    private String nota;
}