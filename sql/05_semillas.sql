-- Ejecutar una vez en un esquema de demostracion recien instalado.
-- Productos 1 a 7 del catalogo GameHub con su precio base.
DECLARE
    v_orden NUMBER;
    v_pago NUMBER;
BEGIN
    pkg_msvc_ordenes.prc_registrar_orden_json(1, NULL,
        '[{"productId":1,"cantidad":1,"precioUnitario":49990}]', v_orden);
    pkg_msvc_pagos.prc_registrar_pago(v_orden, 49990, 'DEBITO', v_pago);

    pkg_msvc_ordenes.prc_registrar_orden_json(1, NULL,
        '[{"productId":2,"cantidad":1,"precioUnitario":999990},{"productId":3,"cantidad":1,"precioUnitario":429990}]',
        v_orden);
    pkg_msvc_pagos.prc_registrar_pago(v_orden, 1429980, 'TRANSFERENCIA', v_pago);
    pkg_msvc_pagos.prc_aprobar_pago(v_pago);
    pkg_msvc_ordenes.prc_actualizar_estado_orden(v_orden, 'PAGADA');

    pkg_msvc_ordenes.prc_registrar_orden_json(2, NULL,
        '[{"productId":4,"cantidad":1,"precioUnitario":219990},{"productId":5,"cantidad":1,"precioUnitario":599990},'
        || '{"productId":6,"cantidad":1,"precioUnitario":199990},{"productId":7,"cantidad":1,"precioUnitario":74990}]',
        v_orden);
    pkg_msvc_pagos.prc_registrar_pago(v_orden, 1094960, 'TARJETA_CREDITO', v_pago);
    pkg_msvc_pagos.prc_rechazar_pago(v_pago);
    pkg_msvc_ordenes.prc_actualizar_estado_orden(v_orden, 'CANCELADA');
END;
/
COMMIT;
