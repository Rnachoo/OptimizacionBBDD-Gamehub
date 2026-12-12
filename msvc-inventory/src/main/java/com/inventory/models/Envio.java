package com.inventory.models;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

// Un documento por orden. Los items y el historial de estados se embeben (acotados);
// los movimientos de stock siguen referenciados porque crecen sin límite.
@Document(collection = "envios")
@Getter
@Setter
@ToString
@NoArgsConstructor
public class Envio {

    @Id
    private String id;

    @Indexed(unique = true)
    private Long orderId;

    @Indexed(unique = true)
    private String codigoSeguimiento;

    private List<ItemEnvio> items = new ArrayList<>();

    @Indexed
    private EstadoEnvio estado;

    private List<HistorialEstado> historialEstados = new ArrayList<>();

    private LocalDateTime fechaCreacion;
    private LocalDateTime fechaUltimaActualizacion;
}