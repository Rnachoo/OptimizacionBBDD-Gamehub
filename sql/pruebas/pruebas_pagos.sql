-- K: pruebas de PKG_MSVC_PAGOS y triggers de pagos
-- Requiere 01 a 04 instalados. Termina con ROLLBACK: no deja datos.
SET SERVEROUTPUT ON SIZE UNLIMITED
SET DEFINE OFF

DECLARE
    TYPE t_log IS TABLE OF VARCHAR2(32767) INDEX BY PLS_INTEGER;
    v_log    t_log;
    v_ok     PLS_INTEGER := 0;
    v_falla  PLS_INTEGER := 0;

    v_orden  NUMBER;
    v_pago   NUMBER;
    v_otro   NUMBER;
    v_num    NUMBER;
    v_antes  NUMBER;
    v_aud    NUMBER;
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

    FUNCTION nueva_orden(p_monto IN NUMBER) RETURN NUMBER IS
        v_id NUMBER;
    BEGIN
        pkg_msvc_ordenes.prc_registrar_orden_json(999999, NULL,
            '[{"productId":1,"cantidad":1,"precioUnitario":' ||
            TO_CHAR(p_monto, 'FM99999990.00', 'NLS_NUMERIC_CHARACTERS=''.,''') || '}]', v_id);
        RETURN v_id;
    END;

    FUNCTION nuevo_pago(p_metodo IN VARCHAR2) RETURN NUMBER IS
        v_id NUMBER;
    BEGIN
        pkg_msvc_pagos.prc_registrar_pago(nueva_orden(1000), 1000, p_metodo, v_id);
        RETURN v_id;
    END;

    FUNCTION estado_pago(p_id IN NUMBER) RETURN VARCHAR2 IS
        v_estado pagos.estado%TYPE;
    BEGIN
        SELECT estado INTO v_estado FROM pagos WHERE pago_id = p_id;
        RETURN v_estado;
    END;

    FUNCTION filas_auditoria RETURN NUMBER IS
        v_n NUMBER;
    BEGIN
        SELECT COUNT(*) INTO v_n FROM auditoria_pagos;
        RETURN v_n;
    END;

    FUNCTION pendientes RETURN NUMBER IS
        v_n NUMBER;
    BEGIN
        SELECT COUNT(*) INTO v_n FROM pagos WHERE estado = 'PENDIENTE';
        RETURN v_n;
    END;

    PROCEDURE probar_registro(p_caso IN VARCHAR2, p_orden IN NUMBER, p_monto IN NUMBER,
                              p_metodo IN VARCHAR2, p_esperado IN VARCHAR2) IS
        v_id NUMBER;
    BEGIN
        pkg_msvc_pagos.prc_registrar_pago(p_orden, p_monto, p_metodo, v_id);
        verificar(p_caso, p_esperado, 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar(p_caso, p_esperado, TO_CHAR(SQLCODE));
    END;

    PROCEDURE probar_aprobar(p_caso IN VARCHAR2, p_id IN NUMBER, p_esperado IN VARCHAR2) IS
    BEGIN
        pkg_msvc_pagos.prc_aprobar_pago(p_id);
        verificar(p_caso, p_esperado, 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar(p_caso, p_esperado, TO_CHAR(SQLCODE));
    END;

    PROCEDURE probar_rechazar(p_caso IN VARCHAR2, p_id IN NUMBER, p_esperado IN VARCHAR2) IS
    BEGIN
        pkg_msvc_pagos.prc_rechazar_pago(p_id);
        verificar(p_caso, p_esperado, 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar(p_caso, p_esperado, TO_CHAR(SQLCODE));
    END;

    PROCEDURE probar_lote(p_caso IN VARCHAR2, p_metodo IN VARCHAR2, p_esperado IN VARCHAR2) IS
        v_n NUMBER;
    BEGIN
        pkg_msvc_pagos.prc_aprobar_pagos_lote(p_metodo, v_n);
        verificar(p_caso, p_esperado, TO_CHAR(v_n));
    EXCEPTION
        WHEN OTHERS THEN verificar(p_caso, p_esperado, TO_CHAR(SQLCODE));
    END;

    PROCEDURE probar_sql(p_caso IN VARCHAR2, p_sql IN VARCHAR2, p_id IN NUMBER, p_esperado IN VARCHAR2) IS
    BEGIN
        EXECUTE IMMEDIATE p_sql USING p_id;
        verificar(p_caso, p_esperado, 'sin error');
    EXCEPTION
        WHEN OTHERS THEN verificar(p_caso, p_esperado, TO_CHAR(SQLCODE));
    END;
BEGIN
    anotar('===== PKG_MSVC_PAGOS =====');

    -- 1. prc_registrar_pago
    BEGIN
        v_orden := nueva_orden(1000);
        v_antes := pkg_msvc_pagos.fn_monto_total_pendiente;
        v_aud := filas_auditoria;
        pkg_msvc_pagos.prc_registrar_pago(v_orden, 1000, 'DEBITO', v_pago);
        verificar('registro valido: estado', 'PENDIENTE', estado_pago(v_pago));
        verificar('registro valido: auditoria suma 1', TO_CHAR(v_aud + 1), TO_CHAR(filas_auditoria));
        verificar('fn_monto_total_pendiente suma 1000', TO_CHAR(v_antes + 1000),
                  TO_CHAR(pkg_msvc_pagos.fn_monto_total_pendiente));
    EXCEPTION
        WHEN OTHERS THEN verificar('registro valido', 'sin error', SQLERRM);
    END;

    probar_registro('registro invalido: pago duplicado', v_orden, 1000, 'DEBITO', '-20030');
    probar_registro('registro invalido: medio EFECTIVO', v_orden, 1000, 'EFECTIVO', '-20032');
    probar_registro('registro invalido: monto distinto', v_orden, 999, 'DEBITO', '-20032');
    probar_registro('registro invalido: monto 0', v_orden, 0, 'DEBITO', '-20032');
    probar_registro('registro invalido: monto nulo', v_orden, NULL, 'DEBITO', '-20032');
    probar_registro('registro invalido: 3 decimales', v_orden, 10.001, 'DEBITO', '-20032');
    probar_registro('registro invalido: orden inexistente', -1, 1000, 'DEBITO', '-20032');
    probar_registro('registro borde: monto 0.01', nueva_orden(0.01), 0.01, 'PAYPAL', 'sin error');

    -- 2. Funciones, usadas dentro de un SELECT
    BEGIN
        SELECT NVL(SUM(monto), 0) INTO v_antes FROM pagos WHERE estado = 'PENDIENTE';
        SELECT pkg_msvc_pagos.fn_monto_por_estado('PENDIENTE') INTO v_num FROM dual;
        verificar('fn_monto_por_estado valido en SELECT', TO_CHAR(v_antes), TO_CHAR(v_num));
        SELECT pkg_msvc_pagos.fn_monto_total_pendiente() INTO v_num FROM dual;
        verificar('fn_monto_total_pendiente en SELECT', TO_CHAR(v_antes), TO_CHAR(v_num));
        verificar('fn_monto_por_estado invalido', '0',
                  TO_CHAR(pkg_msvc_pagos.fn_monto_por_estado('NO_EXISTE')));
        verificar('fn_monto_por_estado borde: nulo', '0',
                  TO_CHAR(pkg_msvc_pagos.fn_monto_por_estado(NULL)));
    EXCEPTION
        WHEN OTHERS THEN verificar('funciones de monto', 'sin error', SQLERRM);
    END;

    -- 3. prc_aprobar_pago y prc_rechazar_pago
    probar_aprobar('aprobar valido', v_pago, 'sin error');
    verificar('aprobar valido: estado', 'APROBADO', estado_pago(v_pago));
    v_aud := filas_auditoria;
    probar_aprobar('aprobar borde: ya aprobado', v_pago, 'sin error');
    verificar('aprobar repetido no audita', TO_CHAR(v_aud), TO_CHAR(filas_auditoria));
    probar_aprobar('aprobar invalido: inexistente', -1, '-20032');

    v_otro := nuevo_pago('DEBITO');
    probar_rechazar('rechazar valido', v_otro, 'sin error');
    verificar('rechazar valido: estado', 'RECHAZADO', estado_pago(v_otro));
    probar_rechazar('rechazar borde: ya rechazado', v_otro, 'sin error');
    probar_aprobar('aprobar invalido: rechazado', v_otro, '-20030');
    probar_rechazar('rechazar invalido: inexistente', -1, '-20032');

    v_otro := nuevo_pago('DEBITO');
    pkg_msvc_pagos.prc_aprobar_pago(v_otro);
    probar_rechazar('rechazar borde: compensa un aprobado', v_otro, 'sin error');

    -- 4. Triggers de fila y de sentencia
    probar_sql('trigger: cambiar monto de un APROBADO',
               'UPDATE pagos SET monto = monto + 1 WHERE pago_id = :id', v_pago, '-20030');
    probar_sql('trigger: cambiar medio de un APROBADO',
               'UPDATE pagos SET metodo_pago = ''PAYPAL'' WHERE pago_id = :id', v_pago, '-20030');
    probar_sql('trigger: DELETE de un pago',
               'DELETE FROM pagos WHERE pago_id = :id', v_pago, '-20031');
    probar_sql('trigger borde: DELETE sin filas',
               'DELETE FROM pagos WHERE pago_id = :id', -1, '-20031');

    -- 5. prc_aprobar_pagos_lote y auditoria de sentencia
    FOR i IN 1..3 LOOP
        v_otro := nuevo_pago('DEBITO');
    END LOOP;
    SELECT COUNT(*) INTO v_num FROM pagos WHERE estado = 'PENDIENTE' AND metodo_pago = 'DEBITO';
    v_aud := filas_auditoria;
    probar_lote('lote valido: aprueba los pendientes', 'DEBITO', TO_CHAR(v_num));
    verificar('auditoria: 1 fila aunque cambien varias', TO_CHAR(v_aud + 1), TO_CHAR(filas_auditoria));
    probar_lote('lote borde: sin pendientes', 'DEBITO', '0');
    probar_lote('lote invalido: medio EFECTIVO', 'EFECTIVO', '-20032');
    probar_lote('lote invalido: medio nulo', NULL, '-20032');

    -- 6. prc_reporte_pagos_pendientes (sin parametros, cursor)
    FOR i IN 1..11 LOOP
        v_otro := nuevo_pago('TRANSFERENCIA');
    END LOOP;
    v_num := pendientes;
    v_texto := salida;
    pkg_msvc_pagos.prc_reporte_pagos_pendientes;
    v_texto := salida;
    verificar('reporte valido: total', 'si',
              CASE WHEN INSTR(v_texto, 'Total pagos pendientes: ' || v_num || ' |') > 0 THEN 'si' ELSE 'no' END);
    verificar('reporte borde: mas de 10 pendientes', 'si',
              CASE WHEN INSTR(v_texto, '... y ' || (v_num - 10) || ' pagos') > 0 THEN 'si' ELSE 'no' END);
    anotar(v_texto);

    UPDATE pagos SET estado = 'APROBADO' WHERE estado = 'PENDIENTE';
    v_texto := salida;
    pkg_msvc_pagos.prc_reporte_pagos_pendientes;
    v_texto := salida;
    verificar('reporte borde: sin pendientes', 'si',
              CASE WHEN INSTR(v_texto, 'Total pagos pendientes: 0 |') > 0 THEN 'si' ELSE 'no' END);

    ROLLBACK;

    v_texto := salida;
    FOR i IN 1..v_log.COUNT LOOP
        DBMS_OUTPUT.PUT_LINE(v_log(i));
    END LOOP;
    DBMS_OUTPUT.PUT_LINE('RESUMEN PAGOS -> OK: ' || v_ok || ' | FALLA: ' || v_falla);
END;
/