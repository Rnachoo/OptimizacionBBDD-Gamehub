-- =============================================================================
-- msvc_pagos  |  Tabla: pagos (+ auditoria_pagos)
-- =============================================================================

CREATE OR REPLACE PACKAGE pkg_msvc_pagos AS
    -- ---------------------- ELEMENTOS PUBLICOS ----------------------
    ex_pago_bloqueado EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_pago_bloqueado, -20030);

    ex_pago_eliminacion_bloqueada EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_pago_eliminacion_bloqueada, -20031);

    ex_metodo_pago_invalido EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_metodo_pago_invalido, -20032);

    -- Funcion CON parametros (usable en SQL): suma de montos segun estado
    FUNCTION fn_monto_por_estado(p_estado IN VARCHAR2) RETURN NUMBER;

    -- Funcion SIN parametros (usable en SQL): monto total pendiente de aprobacion
    FUNCTION fn_monto_total_pendiente RETURN NUMBER;

    -- Procedimiento SIN parametros
    PROCEDURE prc_reporte_pagos_pendientes;

    -- Procedimiento CON parametros, procesamiento MASIVO
    PROCEDURE prc_aprobar_pagos_lote(
        p_metodo_pago IN  VARCHAR2,
        p_aprobados   OUT NUMBER
    );

    PROCEDURE prc_registrar_pago(
        p_order_id IN NUMBER, p_monto IN NUMBER, p_metodo_pago IN VARCHAR2,
        p_pago_id OUT NUMBER
    );
    PROCEDURE prc_aprobar_pago(p_pago_id IN NUMBER);
    PROCEDURE prc_rechazar_pago(p_pago_id IN NUMBER);
END pkg_msvc_pagos;
/

CREATE OR REPLACE PACKAGE BODY pkg_msvc_pagos AS

    -- ---------------------- ELEMENTOS PRIVADOS ----------------------
    c_max_detalle CONSTANT PLS_INTEGER := 10;

    -- Funcion privada: valida el medio de pago contra el dominio del CHECK del DDL
    FUNCTION f_metodo_valido(p_metodo IN VARCHAR2) RETURN BOOLEAN IS
    BEGIN
        RETURN p_metodo IS NOT NULL
           AND p_metodo IN ('TARJETA_CREDITO', 'DEBITO', 'TRANSFERENCIA', 'PAYPAL');
    END f_metodo_valido;

    -- ---------------------- IMPLEMENTACION PUBLICA ----------------------
    FUNCTION fn_monto_por_estado(p_estado IN VARCHAR2) RETURN NUMBER IS
        v_monto NUMBER;
    BEGIN
        SELECT NVL(SUM(monto), 0)
          INTO v_monto
          FROM pagos
         WHERE estado = p_estado;

        RETURN v_monto;
    END fn_monto_por_estado;

    -- Funcion que reutiliza a otra funcion del mismo package
    FUNCTION fn_monto_total_pendiente RETURN NUMBER IS
    BEGIN
        RETURN fn_monto_por_estado('PENDIENTE');
    END fn_monto_total_pendiente;

    -- Cursor simple sin parametros
    PROCEDURE prc_reporte_pagos_pendientes IS
        CURSOR c_pendientes IS
            SELECT pago_id, order_id, monto, metodo_pago, fecha_pago
              FROM pagos
             WHERE estado = 'PENDIENTE'
             ORDER BY pago_id;

        v_total PLS_INTEGER := 0;
    BEGIN
        FOR r_pag IN c_pendientes LOOP
            v_total := v_total + 1;
            IF v_total <= c_max_detalle THEN
                DBMS_OUTPUT.PUT_LINE('PAGO PENDIENTE -> Pago ID: ' || r_pag.pago_id ||
                                     ' | Orden ID (Ref): ' || r_pag.order_id ||
                                     ' | Monto: $' || r_pag.monto ||
                                     ' | Metodo: ' || r_pag.metodo_pago);
            END IF;
        END LOOP;

        IF v_total > c_max_detalle THEN
            DBMS_OUTPUT.PUT_LINE('... y ' || (v_total - c_max_detalle) || ' pagos pendientes mas');
        END IF;
        DBMS_OUTPUT.PUT_LINE('Total pagos pendientes: ' || v_total ||
                             ' | Monto pendiente: $' || fn_monto_total_pendiente);
    END prc_reporte_pagos_pendientes;

    -- Aprueba, en una sola sentencia, todos los pagos PENDIENTES de un medio de pago.
    -- No hace COMMIT: la transaccion la controla quien invoca.
    PROCEDURE prc_aprobar_pagos_lote(
        p_metodo_pago IN  VARCHAR2,
        p_aprobados   OUT NUMBER
    ) IS
    BEGIN
        p_aprobados := 0;

        IF NOT f_metodo_valido(p_metodo_pago) THEN
            RAISE ex_metodo_pago_invalido;
        END IF;

        UPDATE pagos
           SET estado = 'APROBADO'
         WHERE estado = 'PENDIENTE'
           AND metodo_pago = p_metodo_pago;

        p_aprobados := SQL%ROWCOUNT;
        DBMS_OUTPUT.PUT_LINE('Pagos aprobados (' || p_metodo_pago || '): ' || p_aprobados);
    EXCEPTION
        WHEN ex_metodo_pago_invalido THEN
            p_aprobados := 0;
            RAISE_APPLICATION_ERROR(-20032,
                'Error en msvc_pagos: Medio de pago (' || NVL(p_metodo_pago, 'NULL') || ') no es valido.');
    END prc_aprobar_pagos_lote;


    PROCEDURE prc_registrar_pago(
        p_order_id IN NUMBER, p_monto IN NUMBER, p_metodo_pago IN VARCHAR2,
        p_pago_id OUT NUMBER
    ) IS
        v_total orders.total%TYPE;
    BEGIN
        IF NOT f_metodo_valido(p_metodo_pago) THEN
            RAISE_APPLICATION_ERROR(-20032, 'Medio de pago invalido.');
        END IF;
        IF p_monto IS NULL OR p_monto <= 0 OR p_monto <> ROUND(p_monto, 2) THEN
            RAISE_APPLICATION_ERROR(-20032, 'Monto de pago invalido.');
        END IF;

        SELECT total INTO v_total FROM orders WHERE order_id = p_order_id AND estado = 'PENDIENTE' FOR UPDATE;
        IF v_total <> p_monto THEN
            RAISE_APPLICATION_ERROR(-20032, 'El monto debe coincidir con el total de la orden.');
        END IF;

        INSERT INTO pagos (order_id, monto, metodo_pago)
        VALUES (p_order_id, p_monto, p_metodo_pago)
        RETURNING pago_id INTO p_pago_id;
    EXCEPTION
        WHEN NO_DATA_FOUND THEN
            RAISE_APPLICATION_ERROR(-20032, 'La orden no existe o no esta pendiente.');
        WHEN DUP_VAL_ON_INDEX THEN
            RAISE_APPLICATION_ERROR(-20030, 'La orden ya tiene un pago.');
    END prc_registrar_pago;

    PROCEDURE cambiar_estado(p_pago_id IN NUMBER, p_estado IN VARCHAR2) IS
        v_estado pagos.estado%TYPE;
    BEGIN
        SELECT estado INTO v_estado FROM pagos WHERE pago_id = p_pago_id FOR UPDATE;
        IF v_estado = p_estado THEN
            RETURN;
        END IF;
        IF v_estado = 'RECHAZADO' THEN
            RAISE_APPLICATION_ERROR(-20030, 'No se puede aprobar un pago rechazado.');
        END IF;

        UPDATE pagos SET estado = p_estado WHERE pago_id = p_pago_id;
    EXCEPTION
        WHEN NO_DATA_FOUND THEN
            RAISE_APPLICATION_ERROR(-20032, 'Pago no encontrado.');
    END cambiar_estado;

    PROCEDURE prc_aprobar_pago(p_pago_id IN NUMBER) IS
    BEGIN
        cambiar_estado(p_pago_id, 'APROBADO');
    END prc_aprobar_pago;

    PROCEDURE prc_rechazar_pago(p_pago_id IN NUMBER) IS
    BEGIN
        cambiar_estado(p_pago_id, 'RECHAZADO');
    END prc_rechazar_pago;
END pkg_msvc_pagos;
/

-- Trigger de FILA: un pago APROBADO no puede cambiar de monto ni de medio de pago
CREATE OR REPLACE TRIGGER trg_pagos_bloquea_modificacion
BEFORE UPDATE ON pagos
FOR EACH ROW
BEGIN
    IF :OLD.estado = 'APROBADO'
       AND (:NEW.monto <> :OLD.monto OR :NEW.metodo_pago <> :OLD.metodo_pago) THEN
        RAISE_APPLICATION_ERROR(-20030,
            'Error en msvc_pagos: No se puede modificar el monto ni el metodo de un pago APROBADO.');
    END IF;
END trg_pagos_bloquea_modificacion;
/

-- Trigger de SENTENCIA (BEFORE, sin FOR EACH ROW): los pagos son registros contables
-- y no se eliminan. Se dispara UNA vez por sentencia DELETE, antes de tocar filas.
CREATE OR REPLACE TRIGGER trg_pagos_bloquea_delete
BEFORE DELETE ON pagos
BEGIN
    RAISE_APPLICATION_ERROR(-20031,
        'Error en msvc_pagos: Los pagos no se pueden eliminar; use el estado RECHAZADO.');
END trg_pagos_bloquea_delete;
/

-- Trigger de SENTENCIA (AFTER) que GENERA informacion: registra UNA fila de auditoria
-- por cada INSERT o UPDATE ejecutado sobre pagos, sin importar cuantas filas toque.
CREATE OR REPLACE TRIGGER trg_pagos_auditoria_sentencia
AFTER INSERT OR UPDATE ON pagos
DECLARE
    v_operacion VARCHAR2(10);
BEGIN
    IF INSERTING THEN
        v_operacion := 'INSERT';
    ELSE
        v_operacion := 'UPDATE';
    END IF;

    INSERT INTO auditoria_pagos (operacion, usuario)
    VALUES (v_operacion, SYS_CONTEXT('USERENV', 'SESSION_USER'));
END trg_pagos_auditoria_sentencia;
/
