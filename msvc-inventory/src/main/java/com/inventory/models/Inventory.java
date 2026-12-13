package com.inventory.models;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

@Document(collection = "inventarios")
@Getter
@Setter
@ToString
@NoArgsConstructor
public class Inventory {

    @Id
    private String id;

    @Indexed(unique = true)
    private Long productId;

    private Long stockDisponible;
    private Long stockReservado;

    // Unidades despachadas que aún no se entregan. Con 0 por defecto, los documentos
    // anteriores no dan null en Java (igual se corre la migración para los filtros de Mongo)
    private Long stockEnTransito = 0L;

    // Unidades devueltas que están en inspección, antes de reintegrarse o descartarse
    private Long stockEnRevision = 0L;

    private Long stockMinimo;
    private String ubicacion;
    private LocalDateTime fechaUltimaActualizacion;
}