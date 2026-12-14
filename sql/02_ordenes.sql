-- =============================================================================
-- msvc_ordenes  |  Tablas: orders, order_items
-- =============================================================================

CREATE OR REPLACE PACKAGE pkg_msvc_ordenes AS
    -- ---------------------- ELEMENTOS PUBLICOS ----------------------
    -- RECORD: una linea del carro de compras
    TYPE t_item_rec IS RECORD (
        product_id  NUMBER,          -- referencia logica a msvc_catalogo
        cantidad    NUMBER,
        precio_unit NUMBER(10,2)     -- snapshot del precio al momento de comprar
    );

    -- VARRAY: carro completo
    TYPE t_items_varray IS VARRAY(20) OF t_item_rec;

    ex_orden_sin_items EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_orden_sin_items, -20011);

    ex_cantidad_invalida EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_cantidad_invalida, -20012);

    ex_dias_invalidos EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_dias_invalidos, -20015);

    ex_descuadre_orden EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_descuadre_orden, -20017);

    -- Procedimiento CON parametros: crea la orden (PENDIENTE) y todas sus lineas de forma atomica.
    PROCEDURE prc_registrar_orden_bulk(
        p_user_id       IN  NUMBER,
        p_codigo_promo  IN  VARCHAR2,
        p_items         IN  t_items_varray,
        p_order_id      OUT NUMBER,
        p_descuento_pct IN  NUMBER DEFAULT 0
    );

    -- Funcion CON parametros (usable en SQL)
    FUNCTION fn_calcular_total_orden(p_order_id IN NUMBER) RETURN NUMBER;

    -- Funcion SIN parametros (usable en SQL)
    FUNCTION fn_total_ordenes_pendientes RETURN NUMBER;

    -- Procedimiento CON parametros (cursores anidados orden -> items)
    PROCEDURE prc_procesar_ordenes_usuario(p_user_id IN NUMBER);

    -- Procedimiento SIN parametros (reporte agregado de todas las ordenes)
    PROCEDURE prc_reporte_resumen_ordenes;

    -- Procedimiento CON parametros, procesamiento MASIVO
    PROCEDURE prc_cancelar_ordenes_pendientes(
        p_dias       IN  NUMBER,
        p_canceladas OUT NUMBER
    );

    ex_orden_no_encontrada EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_orden_no_encontrada, -20013);
    ex_estado_orden_invalido EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_estado_orden_invalido, -20014);
    ex_carro_json_invalido EXCEPTION;
    PRAGMA EXCEPTION_INIT(ex_carro_json_invalido, -20016);

    PROCEDURE prc_actualizar_estado_orden(p_order_id IN NUMBER, p_estado IN VARCHAR2);
    PROCEDURE prc_registrar_orden_json(
        p_user_id IN NUMBER, p_codigo_promo IN VARCHAR2, p_items_json IN CLOB,
        p_order_id OUT NUMBER, p_descuento_pct IN NUMBER DEFAULT 0
    );
END pkg_msvc_ordenes;
/

CREATE OR REPLACE PACKAGE BODY pkg_msvc_ordenes AS

    -- ---------------------- ELEMENTOS PRIVADOS ----------------------
    c_estado_pendiente CONSTANT VARCHAR2(20) := 'PENDIENTE';

    -- Funcion privada: valida las lineas del carro y calcula el subtotal
    FUNCTION f_calcular_subtotal(p_items IN t_items_varray) RETURN NUMBER IS
        v_subtotal NUMBER := 0;
    BEGIN
        IF p_items IS NULL OR p_items.COUNT = 0 THEN
            RAISE ex_orden_sin_items;
        END IF;

        FOR i IN 1..p_items.COUNT LOOP
            IF p_items(i).cantidad IS NULL OR p_items(i).cantidad <= 0 THEN
                RAISE ex_cantidad_invalida;
            END IF;
            v_subtotal := v_subtotal + p_items(i).cantidad * p_items(i).precio_unit;
        END LOOP;

        RETURN v_subtotal;
    END f_calcular_subtotal;

    -- ---------------------- IMPLEMENTACION PUBLICA ----------------------
    PROCEDURE prc_registrar_orden_bulk(
        p_user_id       IN  NUMBER,
        p_codigo_promo  IN  VARCHAR2,
        p_items         IN  t_items_varray,
        p_order_id      OUT NUMBER,
        p_descuento_pct IN  NUMBER DEFAULT 0
    ) IS
        v_subtotal NUMBER;
        v_total    NUMBER;
    BEGIN
        SAVEPOINT sp_registrar_orden;

        -- Valida todas las lineas antes de escribir nada
        v_subtotal := f_calcular_subtotal(p_items);
        v_total    := ROUND(v_subtotal * (1 - NVL(p_descuento_pct, 0) / 100), 2);

        INSERT INTO orders (user_id, estado, subtotal, total, codigo_promo)
        VALUES (p_user_id, c_estado_pendiente, v_subtotal, v_total, p_codigo_promo)
        RETURNING order_id INTO p_order_id;

        FOR i IN 1..p_items.COUNT LOOP
            INSERT INTO order_items (order_id, product_id, cantidad, precio_unit)
            VALUES (p_order_id, p_items(i).product_id, p_items(i).cantidad, p_items(i).precio_unit);
        END LOOP;

        -- Verificacion cruzada: la funcion publica debe coincidir con lo calculado
        IF fn_calcular_total_orden(p_order_id) <> v_subtotal THEN
            RAISE ex_descuadre_orden;
        END IF;
    EXCEPTION
        WHEN ex_orden_sin_items THEN
            ROLLBACK TO sp_registrar_orden;
            p_order_id := NULL;
            RAISE_APPLICATION_ERROR(-20011,
                'Error en msvc_ordenes: No se puede registrar una orden sin items.');
        WHEN ex_cantidad_invalida THEN
            ROLLBACK TO sp_registrar_orden;
            p_order_id := NULL;
            RAISE_APPLICATION_ERROR(-20012,
                'Error en msvc_ordenes: La cantidad de items debe ser mayor a 0.');
        WHEN ex_descuadre_orden THEN
            ROLLBACK TO sp_registrar_orden;
            p_order_id := NULL;
            RAISE_APPLICATION_ERROR(-20017,
                'Error en msvc_ordenes: El total de los items no coincide con el subtotal de la orden.');
        WHEN OTHERS THEN
            ROLLBACK TO sp_registrar_orden;
            p_order_id := NULL;
            RAISE;
    END prc_registrar_orden_bulk;

    FUNCTION fn_calcular_total_orden(p_order_id IN NUMBER) RETURN NUMBER IS
        v_lineas NUMBER;
        v_total  NUMBER;
    BEGIN
        SELECT COUNT(*), NVL(SUM(cantidad * precio_unit), 0)
          INTO v_lineas, v_total
          FROM order_items
         WHERE order_id = p_order_id;

        IF v_lineas = 0 THEN
            RAISE ex_orden_sin_items;
        END IF;

        RETURN v_total;
    EXCEPTION
        WHEN ex_orden_sin_items THEN
            RAISE_APPLICATION_ERROR(-20011,
                'Error en msvc_ordenes: La orden ID ' || p_order_id || ' no tiene items.');
    END fn_calcular_total_orden;

    FUNCTION fn_total_ordenes_pendientes RETURN NUMBER IS
        v_total NUMBER;
    BEGIN
        SELECT COUNT(*)
          INTO v_total
          FROM orders
         WHERE estado = c_estado_pendiente;

        RETURN v_total;
    END fn_total_ordenes_pendientes;

    -- Cursor complejo parametrizado con loop anidado (orden -> items)
    PROCEDURE prc_procesar_ordenes_usuario(p_user_id IN NUMBER) IS
        CURSOR c_ordenes(p_user NUMBER) IS
            SELECT order_id, fecha, estado, subtotal, total
              FROM orders
             WHERE user_id = p_user
             ORDER BY order_id;

        CURSOR c_items(p_order NUMBER) IS
            SELECT order_item_id, product_id, cantidad, precio_unit
              FROM order_items
             WHERE order_id = p_order;

        v_subtotal_calculado NUMBER;
    BEGIN
        FOR r_ord IN c_ordenes(p_user_id) LOOP
            v_subtotal_calculado := 0;
            DBMS_OUTPUT.PUT_LINE('Procesando Orden ID: ' || r_ord.order_id ||
                                 ' | Estado: ' || r_ord.estado);

            FOR r_item IN c_items(r_ord.order_id) LOOP
                v_subtotal_calculado := v_subtotal_calculado + (r_item.cantidad * r_item.precio_unit);
                DBMS_OUTPUT.PUT_LINE('   Item ID: ' || r_item.order_item_id ||
                                     ' | Producto ID (Ref): ' || r_item.product_id ||
                                     ' | Cantidad: ' || r_item.cantidad);
            END LOOP;

            IF v_subtotal_calculado = r_ord.subtotal THEN
                DBMS_OUTPUT.PUT_LINE('   Subtotal OK: $' || v_subtotal_calculado ||
                                     ' | Total: $' || r_ord.total);
            ELSE
                DBMS_OUTPUT.PUT_LINE('   DESCUADRE: items suman $' || v_subtotal_calculado ||
                                     ' y la orden registra $' || r_ord.subtotal);
            END IF;
        END LOOP;
    END prc_procesar_ordenes_usuario;

    -- Reporte agregado sobre TODAS las ordenes; usa la funcion sin parametros
    PROCEDURE prc_reporte_resumen_ordenes IS
        CURSOR c_resumen IS
            SELECT estado, COUNT(*) AS cantidad, SUM(total) AS monto
              FROM orders
             GROUP BY estado
             ORDER BY estado;
    BEGIN
        FOR r_res IN c_resumen LOOP
            DBMS_OUTPUT.PUT_LINE('Estado: ' || RPAD(r_res.estado, 10) ||
                                 ' | Ordenes: ' || r_res.cantidad ||
                                 ' | Monto total: $' || r_res.monto);
        END LOOP;
        DBMS_OUTPUT.PUT_LINE('Ordenes pendientes (fn_total_ordenes_pendientes): ' ||
                             fn_total_ordenes_pendientes);
    END prc_reporte_resumen_ordenes;

    -- Cancela, en una sola sentencia, las ordenes PENDIENTES mas antiguas que p_dias.
    -- No hace COMMIT: la transaccion la controla quien invoca.
    PROCEDURE prc_cancelar_ordenes_pendientes(
        p_dias       IN  NUMBER,
        p_canceladas OUT NUMBER
    ) IS
    BEGIN
        p_canceladas := 0;

        IF p_dias IS NULL OR p_dias < 0 THEN
            RAISE ex_dias_invalidos;
        END IF;

        UPDATE orders
           SET estado = 'CANCELADA'
         WHERE estado = c_estado_pendiente
           AND fecha < SYSTIMESTAMP - NUMTODSINTERVAL(p_dias, 'DAY');

        p_canceladas := SQL%ROWCOUNT;
        DBMS_OUTPUT.PUT_LINE('Ordenes pendientes canceladas (mas de ' || p_dias ||
                             ' dias): ' || p_canceladas);
    EXCEPTION
        WHEN ex_dias_invalidos THEN
            p_canceladas := 0;
            RAISE_APPLICATION_ERROR(-20015,
                'Error en msvc_ordenes: El numero de dias debe ser un valor mayor o igual a 0.');
    END prc_cancelar_ordenes_pendientes;


    PROCEDURE prc_actualizar_estado_orden(p_order_id IN NUMBER, p_estado IN VARCHAR2) IS
    BEGIN
        IF p_estado IS NULL OR p_estado NOT IN ('PENDIENTE', 'PAGADA', 'ENVIADA', 'CANCELADA') THEN
            RAISE_APPLICATION_ERROR(-20014, 'Estado de orden invalido.');
        END IF;

        UPDATE orders SET estado = p_estado WHERE order_id = p_order_id;
        IF SQL%ROWCOUNT = 0 THEN
            RAISE_APPLICATION_ERROR(-20013, 'Orden no encontrada.');
        END IF;
    END prc_actualizar_estado_orden;

    PROCEDURE prc_registrar_orden_json(
        p_user_id IN NUMBER, p_codigo_promo IN VARCHAR2, p_items_json IN CLOB,
        p_order_id OUT NUMBER, p_descuento_pct IN NUMBER DEFAULT 0
    ) IS
        v_items t_items_varray := t_items_varray();
        v_array JSON_ARRAY_T;
        v_subtotal NUMBER := 0;
    BEGIN
        IF p_items_json IS NULL THEN
            RAISE_APPLICATION_ERROR(-20011, 'No se puede registrar una orden sin items.');
        END IF;

        BEGIN
            v_array := JSON_ARRAY_T.parse(p_items_json);
        EXCEPTION
            WHEN OTHERS THEN
                RAISE_APPLICATION_ERROR(-20016, 'Los items deben ser un arreglo JSON valido.');
        END;

        IF v_array.get_size() > v_items.LIMIT THEN
            RAISE_APPLICATION_ERROR(-20016, 'El carro admite hasta 20 items.');
        END IF;
        IF p_user_id IS NULL OR p_user_id <= 0 OR p_user_id <> TRUNC(p_user_id)
           OR NVL(p_descuento_pct, 0) NOT BETWEEN 0 AND 100 OR LENGTH(p_codigo_promo) > 30 THEN
            RAISE_APPLICATION_ERROR(-20016, 'Datos de cabecera de la orden invalidos.');
        END IF;

        FOR item IN (
            SELECT product_id, cantidad,
                   COALESCE(precio_unitario, precio_unit_legacy) AS precio_unit
              FROM JSON_TABLE(p_items_json, '$[*]' COLUMNS (
                  posicion FOR ORDINALITY,
                  product_id NUMBER PATH '$.productId',
                  cantidad NUMBER PATH '$.cantidad',
                  precio_unitario NUMBER PATH '$.precioUnitario',
                  precio_unit_legacy NUMBER PATH '$.precioUnit'
              ))
             ORDER BY posicion
        ) LOOP
            IF item.cantidad IS NULL OR item.cantidad NOT BETWEEN 1 AND 99999
               OR item.cantidad <> TRUNC(item.cantidad) THEN
                RAISE_APPLICATION_ERROR(-20012, 'La cantidad debe ser un entero entre 1 y 99999.');
            END IF;
            IF item.product_id IS NULL OR item.product_id <= 0
               OR item.product_id <> TRUNC(item.product_id) OR item.precio_unit IS NULL
               OR item.precio_unit NOT BETWEEN 0 AND 99999999.99
               OR item.precio_unit <> ROUND(item.precio_unit, 2) THEN
                RAISE_APPLICATION_ERROR(-20016, 'Producto o precio unitario invalido.');
            END IF;

            v_subtotal := v_subtotal + item.cantidad * item.precio_unit;
            IF v_subtotal > 99999999.99 THEN
                RAISE_APPLICATION_ERROR(-20016, 'El subtotal supera la precision admitida.');
            END IF;

            v_items.EXTEND;
            v_items(v_items.LAST).product_id := item.product_id;
            v_items(v_items.LAST).cantidad := item.cantidad;
            v_items(v_items.LAST).precio_unit := item.precio_unit;
        END LOOP;

        prc_registrar_orden_bulk(p_user_id, p_codigo_promo, v_items, p_order_id, p_descuento_pct);
    EXCEPTION
        WHEN VALUE_ERROR THEN
            RAISE_APPLICATION_ERROR(-20016, 'El monto de la orden supera la precision admitida.');
    END prc_registrar_orden_json;
END pkg_msvc_ordenes;
/

-- Trigger de FILA: cantidad estrictamente mayor a 0
CREATE OR REPLACE TRIGGER trg_order_items_valida_cantidad
BEFORE INSERT OR UPDATE ON order_items
FOR EACH ROW
BEGIN
    IF :NEW.cantidad <= 0 THEN
        RAISE_APPLICATION_ERROR(-20012,
            'Error en msvc_ordenes: La cantidad de items debe ser mayor a 0.');
    END IF;
END trg_order_items_valida_cantidad;
/
