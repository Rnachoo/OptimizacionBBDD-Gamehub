CREATE TABLE orders (
    order_id     NUMBER GENERATED ALWAYS AS IDENTITY,
    user_id      NUMBER NOT NULL, -- Referencia lógica a msvc_usuarios
    fecha        TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    estado       VARCHAR2(20) DEFAULT 'PENDIENTE' NOT NULL,
    subtotal     NUMBER(10,2) DEFAULT 0 NOT NULL,
    total        NUMBER(10,2) DEFAULT 0 NOT NULL,
    codigo_promo VARCHAR2(30), -- Referencia lógica opcional a msvc_promociones
    CONSTRAINT pk_msvc_ord_orders PRIMARY KEY (order_id),
    CONSTRAINT chk_msvc_ord_estado CHECK (estado IN ('PENDIENTE', 'PAGADA', 'ENVIADA', 'CANCELADA'))
);

CREATE TABLE order_items (
    order_item_id NUMBER GENERATED ALWAYS AS IDENTITY,
    order_id      NUMBER NOT NULL, -- FK Local
    product_id    NUMBER NOT NULL, -- Referencia lógica a msvc_catalogo
    cantidad      NUMBER(5) NOT NULL,
    precio_unit   NUMBER(10,2) NOT NULL,
    CONSTRAINT pk_msvc_ord_items PRIMARY KEY (order_item_id),
    CONSTRAINT fk_msvc_ord_items_ord FOREIGN KEY (order_id) REFERENCES orders(order_id),
    CONSTRAINT chk_msvc_ord_items_cant CHECK (cantidad > 0),
    CONSTRAINT chk_msvc_ord_items_precio CHECK (precio_unit >= 0)
);

CREATE TABLE pagos (
    pago_id     NUMBER GENERATED ALWAYS AS IDENTITY,
    order_id    NUMBER NOT NULL UNIQUE, -- Referencia lógica a msvc_ordenes
    monto       NUMBER(10,2) NOT NULL,
    metodo_pago VARCHAR2(30) NOT NULL,
    estado      VARCHAR2(20) DEFAULT 'PENDIENTE' NOT NULL,
    fecha_pago  TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT pk_msvc_pag_pagos PRIMARY KEY (pago_id),
    CONSTRAINT chk_msvc_pag_monto CHECK (monto > 0),
    CONSTRAINT chk_msvc_pag_metodo CHECK (metodo_pago IN ('TARJETA_CREDITO', 'DEBITO', 'TRANSFERENCIA', 'PAYPAL')),
    CONSTRAINT chk_msvc_pag_estado CHECK (estado IN ('PENDIENTE', 'APROBADO', 'RECHAZADO'))
);

CREATE TABLE auditoria_pagos (
    aud_id    NUMBER GENERATED ALWAYS AS IDENTITY,
    operacion VARCHAR2(10) NOT NULL,
    usuario   VARCHAR2(60) NOT NULL,
    fecha     TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT pk_msvc_pag_auditoria PRIMARY KEY (aud_id),
    CONSTRAINT chk_msvc_pag_aud_oper CHECK (operacion IN ('INSERT', 'UPDATE'))
);
