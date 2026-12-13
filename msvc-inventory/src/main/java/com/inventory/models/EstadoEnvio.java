package com.inventory.models;

// Estados logísticos de un envío
public enum EstadoEnvio {
    PENDIENTE_DESPACHO,
    EN_TRANSPORTE,
    ENTREGADO,
    CANCELADO,
    DEVOLUCION_SOLICITADA,
    EN_REVISION,
    REINTEGRADO,
    DESCARTADO
}