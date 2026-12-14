-- K: pruebas de PKG_MSVC_ORDENES y TRG_ORDER_ITEMS_VALIDA_CANTIDAD
-- Requiere 01 a 04 instalados. Termina con ROLLBACK: no deja datos.
SET SERVEROUTPUT ON SIZE UNLIMITED
SET DEFINE OFF

DECLARE
    c_usuario CONSTANT NUMBER := 999999; -- usuario exclusivo de pruebas

    TYPE t_log IS TABLE OF VARCHAR2(32767) INDEX BY PLS_INTEGER;
    v_log    t_log;
    v_ok     PLS_INTEGER := 0;
    v_falla  PLS_INTEGER := 0;

    v_item   pkg_msvc_ordenes.t_item_rec;              -- RECORD
    v_items  pkg_msvc_ordenes.t_items_varray;          -- VARRAY
    v_vacio  pkg_msvc_ordenes.t_items_varray := pkg_msvc_ordenes.t_items_varray();
    v_nulo   pkg_msvc_ordenes.t_items_varray;

    v_id     NUMBER;
    v_nueva  NUMBER;
    v_num    NUMBER;
    v_antes  NUMBER;
    v_texto  VARCHAR2(32767);

    PROCEDURE anotar(p_linea IN VARCHAR2) IS
    BEGIN
        v_log(v_log.COUNT + 1) := p_linea;
    END;

    PROCEDURE verificar(p_caso IN VARCHAR2, p_esperado IN VARCHAR2, p_obtenido IN VARCHAR2) IS
        v_res VARCHAR2(5);
    BEGIN
        IF p_esperado = p_obtenido THEN
            v_res := 'OK';
            v_ok := v_ok + 1;
        ELSE
            v_res := 'FALLA';
            v_falla := v_falla + 1;
        END IF;
        anotar(RPAD(v_res, 6) || '| ' || p_caso || ' | esperado: ' || p_esperado ||
               ' | obtenido: ' || NVL(p_obtenido, 'NULL'));
    END;

    -- Lee y vacia el buffer de DBMS_OUTPUT para revisar lo que imprime el package
    FUNCTION salida RETURN VARCHAR2 IS
        v_lineas DBMS_OUTPUT.CHARARR;
        v_n      INTEGER := 1000;
        v_res    VARCHAR2(32767);
    BEGIN
        DBMS_OUTPUT.GET_LINES(v_lineas, v_n);
        FOR i IN 1..v_n LOOP
            v_res := SUBSTR(v_res || v_lineas(i) || CHR(10), 1, 32000);
        END LOOP;
        RETURN v_res;
    END;

    FUNCTION estado_orden(p_id IN NUMBER) RETURN VARCHAR2 IS
        v_estado orders.estado%TYPE;
    BEGIN
        SELECT estado INTO v_estado FROM orders WHERE order_id = p_id;
        RETURN v_estado;
    END;

    FUNCTION ordenes_usuario RETURN NUMBER IS
        v_n NUMBER;
    BEGIN
        SELECT COUNT(*) INTO v_n FROM orders WHERE user_id = c_usuario;
        RETURN v_n;
    END;

    FUNCTION json_items(p_n IN NUMBER) RETURN VARCHAR2 IS
        v_json VARCHAR2(4000);
    BEGIN
        FOR i IN 1..p_n LOOP
            v_json := v_json || CASE WHEN i > 1 THEN ',' END ||
                      '{"productId":1,"cantidad":1,"precioUnitario":100}';
        END LOOP;
        RETURN '[' || v_json || ']';
    END;

    PROCEDURE probar_json(p_caso IN VARCHAR2, p_json IN VARCHAR2, p_esperado IN VARCHAR2,
                          p_descuento IN NUMBER DEFAULT 0) IS
        v_orden NUMBER;
    BEGIN
        pkg_msvc_ordenes.prc_registrar_orden_json(c_usuario, NULL, p_json, v_orden, p_descuento);
        verificar(p_caso, p_esperado, 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar(p_caso, p_esperado, TO_CHAR(SQLCODE));
    END;

    PROCEDURE probar_bulk(p_caso IN VARCHAR2, p_carro IN pkg_msvc_ordenes.t_items_varray,
                          p_esperado IN VARCHAR2) IS
        v_orden NUMBER;
    BEGIN
        pkg_msvc_ordenes.prc_registrar_orden_bulk(c_usuario, NULL, p_carro, v_orden);
        verificar(p_caso, p_esperado, 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar(p_caso, p_esperado, TO_CHAR(SQLCODE));
    END;

    PROCEDURE probar_estado(p_caso IN VARCHAR2, p_id IN NUMBER, p_estado IN VARCHAR2,
                            p_esperado IN VARCHAR2) IS
    BEGIN
        pkg_msvc_ordenes.prc_actualizar_estado_orden(p_id, p_estado);
        verificar(p_caso, p_esperado, 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar(p_caso, p_esperado, TO_CHAR(SQLCODE));
    END;

    PROCEDURE probar_cancelar(p_caso IN VARCHAR2, p_dias IN NUMBER, p_esperado IN VARCHAR2) IS
        v_n NUMBER;
    BEGIN
        pkg_msvc_ordenes.prc_cancelar_ordenes_pendientes(p_dias, v_n);
        verificar(p_caso, p_esperado, 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar(p_caso, p_esperado, TO_CHAR(SQLCODE));
    END;
BEGIN
    anotar('===== PKG_MSVC_ORDENES =====');

    -- 1. prc_registrar_orden_bulk con RECORD y VARRAY armados a mano
    BEGIN
        v_items := pkg_msvc_ordenes.t_items_varray();

        v_item.product_id := 1;
        v_item.cantidad := 2;
        v_item.precio_unit := 1000;
        v_items.EXTEND;
        v_items(1) := v_item;

        v_item.product_id := 2;
        v_item.cantidad := 1;
        v_item.precio_unit := 500;
        v_items.EXTEND;
        v_items(2) := v_item;

        v_antes := pkg_msvc_ordenes.fn_total_ordenes_pendientes;
        pkg_msvc_ordenes.prc_registrar_orden_bulk(c_usuario, 'PRUEBA', v_items, v_id, 10);

        SELECT subtotal INTO v_num FROM orders WHERE order_id = v_id;
        verificar('bulk valido: subtotal', '2500', TO_CHAR(v_num));
        SELECT total INTO v_num FROM orders WHERE order_id = v_id;
        verificar('bulk valido: total con 10% de descuento', '2250', TO_CHAR(v_num));
        verificar('bulk valido: estado inicial', 'PENDIENTE', estado_orden(v_id));
        verificar('fn_total_ordenes_pendientes suma 1', TO_CHAR(v_antes + 1),
                  TO_CHAR(pkg_msvc_ordenes.fn_total_ordenes_pendientes));
    EXCEPTION
        WHEN OTHERS THEN verificar('bulk valido', 'sin error', SQLERRM);
    END;

    v_antes := ordenes_usuario;
    probar_bulk('bulk invalido: VARRAY vacio', v_vacio, '-20011');
    probar_bulk('bulk borde: VARRAY nulo', v_nulo, '-20011');
    v_items(1).cantidad := 0;
    probar_bulk('bulk invalido: cantidad 0', v_items, '-20012');
    verificar('bulk atomico: los errores no dejan ordenes', TO_CHAR(v_antes), TO_CHAR(ordenes_usuario));

    BEGIN
        v_items := pkg_msvc_ordenes.t_items_varray();
        FOR i IN 1..21 LOOP
            v_items.EXTEND;
        END LOOP;
        verificar('VARRAY borde: item 21', '-6532', 'sin error');
    EXCEPTION
        WHEN SUBSCRIPT_OUTSIDE_LIMIT THEN verificar('VARRAY borde: item 21', '-6532', TO_CHAR(SQLCODE));
    END;

    -- 2. prc_registrar_orden_json
    probar_json('json valido', json_items(2), 'sin error');
    probar_json('json valido: clave precioUnit', '[{"productId":1,"cantidad":1,"precioUnit":100}]', 'sin error');
    probar_json('json borde: 20 items', json_items(20), 'sin error');
    probar_json('json borde: 21 items', json_items(21), '-20016');
    probar_json('json invalido: nulo', NULL, '-20011');
    probar_json('json invalido: carro vacio', '[]', '-20011');
    probar_json('json invalido: texto', 'esto no es json', '-20016');
    probar_json('json invalido: cantidad 0', '[{"productId":1,"cantidad":0,"precioUnitario":100}]', '-20012');
    probar_json('json invalido: cantidad decimal', '[{"productId":1,"cantidad":1.5,"precioUnitario":100}]', '-20012');
    probar_json('json invalido: precio negativo', '[{"productId":1,"cantidad":1,"precioUnitario":-1}]', '-20016');
    probar_json('json invalido: descuento 101', json_items(1), '-20016', 101);

    -- 3. fn_calcular_total_orden, usada dentro de un SELECT
    BEGIN
        SELECT pkg_msvc_ordenes.fn_calcular_total_orden(v_id) INTO v_num FROM dual;
        verificar('fn_calcular_total_orden en SELECT', '2500', TO_CHAR(v_num));
    EXCEPTION
        WHEN OTHERS THEN verificar('fn_calcular_total_orden en SELECT', '2500', SQLERRM);
    END;

    BEGIN
        v_num := pkg_msvc_ordenes.fn_calcular_total_orden(-1);
        verificar('fn_calcular_total_orden invalido: sin items', '-20011', 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar('fn_calcular_total_orden invalido: sin items', '-20011', TO_CHAR(SQLCODE));
    END;

    BEGIN
        pkg_msvc_ordenes.prc_registrar_orden_json(c_usuario, NULL,
            '[{"productId":1,"cantidad":1,"precioUnitario":0}]', v_nueva);
        verificar('fn_calcular_total_orden borde: precio 0', '0',
                  TO_CHAR(pkg_msvc_ordenes.fn_calcular_total_orden(v_nueva)));
    EXCEPTION
        WHEN OTHERS THEN verificar('fn_calcular_total_orden borde: precio 0', '0', SQLERRM);
    END;

    -- 4. prc_actualizar_estado_orden
    probar_estado('estado valido: PAGADA', v_id, 'PAGADA', 'sin error');
    verificar('estado guardado', 'PAGADA', estado_orden(v_id));
    probar_estado('estado borde: repetir PAGADA', v_id, 'PAGADA', 'sin error');
    probar_estado('estado invalido: XXX', v_id, 'XXX', '-20014');
    probar_estado('estado invalido: nulo', v_id, NULL, '-20014');
    probar_estado('estado: orden inexistente', -1, 'PAGADA', '-20013');

    -- 5. prc_procesar_ordenes_usuario (cursor anidado orden -> items)
    v_texto := salida;
    pkg_msvc_ordenes.prc_procesar_ordenes_usuario(c_usuario);
    v_texto := salida;
    verificar('proceso valido: recorre todas las ordenes', TO_CHAR(ordenes_usuario),
              TO_CHAR(REGEXP_COUNT(v_texto, 'Procesando Orden ID')));
    verificar('proceso valido: sin descuadres', '0', TO_CHAR(NVL(REGEXP_COUNT(v_texto, 'DESCUADRE'), 0)));
    anotar(v_texto);

    pkg_msvc_ordenes.prc_procesar_ordenes_usuario(-1);
    v_texto := salida;
    verificar('proceso invalido: usuario sin ordenes', '0', TO_CHAR(NVL(LENGTH(v_texto), 0)));

    UPDATE orders SET subtotal = subtotal + 1 WHERE order_id = v_id;
    pkg_msvc_ordenes.prc_procesar_ordenes_usuario(c_usuario);
    v_texto := salida;
    verificar('proceso borde: detecta un descuadre', '1', TO_CHAR(REGEXP_COUNT(v_texto, 'DESCUADRE')));
    UPDATE orders SET subtotal = subtotal - 1 WHERE order_id = v_id;

    -- 6. prc_reporte_resumen_ordenes (sin parametros)
    pkg_msvc_ordenes.prc_reporte_resumen_ordenes;
    v_texto := salida;
    verificar('reporte resumen: informa los pendientes', 'si',
              CASE WHEN INSTR(v_texto, 'Ordenes pendientes (fn_total_ordenes_pendientes): ' ||
                   pkg_msvc_ordenes.fn_total_ordenes_pendientes) > 0 THEN 'si' ELSE 'no' END);
    anotar(v_texto);

    -- 7. prc_cancelar_ordenes_pendientes
    BEGIN
        pkg_msvc_ordenes.prc_registrar_orden_json(c_usuario, NULL, json_items(1), v_id);
        pkg_msvc_ordenes.prc_registrar_orden_json(c_usuario, NULL, json_items(1), v_nueva);
        UPDATE orders SET fecha = LOCALTIMESTAMP - INTERVAL '40' DAY WHERE order_id = v_id;

        SELECT COUNT(*) INTO v_antes FROM orders
         WHERE estado = 'PENDIENTE' AND fecha < SYSTIMESTAMP - NUMTODSINTERVAL(30, 'DAY');

        pkg_msvc_ordenes.prc_cancelar_ordenes_pendientes(30, v_num);
        verificar('cancelar valido: cantidad', TO_CHAR(v_antes), TO_CHAR(v_num));
        verificar('cancelar valido: la antigua queda cancelada', 'CANCELADA', estado_orden(v_id));
        verificar('cancelar valido: la reciente sigue pendiente', 'PENDIENTE', estado_orden(v_nueva));
    EXCEPTION
        WHEN OTHERS THEN verificar('cancelar valido', 'sin error', SQLERRM);
    END;

    probar_cancelar('cancelar invalido: dias -1', -1, '-20015');
    probar_cancelar('cancelar invalido: dias nulo', NULL, '-20015');
    probar_cancelar('cancelar borde: dias 0', 0, 'sin error');
    verificar('fn_total_ordenes_pendientes borde: sin pendientes', '0',
              TO_CHAR(pkg_msvc_ordenes.fn_total_ordenes_pendientes));

    -- 8. Trigger de fila sobre order_items
    BEGIN
        INSERT INTO order_items (order_id, product_id, cantidad, precio_unit) VALUES (v_nueva, 1, 0, 100);
        verificar('trigger items: INSERT cantidad 0', '-20012', 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar('trigger items: INSERT cantidad 0', '-20012', TO_CHAR(SQLCODE));
    END;

    BEGIN
        UPDATE order_items SET cantidad = -1 WHERE order_id = v_nueva;
        verificar('trigger items: UPDATE cantidad -1', '-20012', 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar('trigger items: UPDATE cantidad -1', '-20012', TO_CHAR(SQLCODE));
    END;

    ROLLBACK;

    v_texto := salida; -- descarta mensajes sueltos de los procedimientos
    FOR i IN 1..v_log.COUNT LOOP
        DBMS_OUTPUT.PUT_LINE(v_log(i));
    END LOOP;
    DBMS_OUTPUT.PUT_LINE('RESUMEN ORDENES -> OK: ' || v_ok || ' | FALLA: ' || v_falla);
END;
/