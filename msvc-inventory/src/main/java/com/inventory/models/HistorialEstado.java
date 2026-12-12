package com.inventory.models;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.time.LocalDateTime;

// Embebido dentro del envío: son pocas entradas por envío (acotado), por eso no va en otra colección
@Getter
@Setter
@ToString
@NoArgsConstructor
@AllArgsConstructor
public class HistorialEstado {

    public enum Origen { MANUAL, CODIGO }

    private LocalDateTime fecha;
    private EstadoEnvio estado;
    private Origen origen;
    private String nota;
}