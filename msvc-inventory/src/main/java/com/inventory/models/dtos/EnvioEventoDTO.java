package com.inventory.models.dtos;

import com.inventory.models.EventoEnvio;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

@Getter
@Setter
@ToString
@NoArgsConstructor
public class EnvioEventoDTO {

    @NotBlank(message = "El código de seguimiento es obligatorio")
    private String codigo;

    @NotNull(message = "El evento es obligatorio")
    private EventoEnvio evento;
}