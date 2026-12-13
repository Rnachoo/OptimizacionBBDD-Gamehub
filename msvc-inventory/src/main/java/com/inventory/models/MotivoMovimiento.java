package com.inventory.models;

// Por qué se movió el stock. Es opcional: los movimientos anteriores a N2 no lo tienen
public enum MotivoMovimiento {
    VENTA,
    DEVOLUCION,
    MERMA,
    AJUSTE,
    REPOSICION
}