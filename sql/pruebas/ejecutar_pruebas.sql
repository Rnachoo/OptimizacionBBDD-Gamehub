SET SERVEROUTPUT ON SIZE UNLIMITED
SET DEFINE OFF
SPOOL sql/pruebas/resultado_pruebas.txt
@@pruebas_ordenes.sql
@@pruebas_pagos.sql
SPOOL OFF