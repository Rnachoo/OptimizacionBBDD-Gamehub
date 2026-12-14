WHENEVER SQLERROR EXIT SQL.SQLCODE ROLLBACK
SET DEFINE OFF
SET SERVEROUTPUT ON
@@01_esquema.sql
@@02_ordenes.sql
@@03_pagos.sql
@@04_validar_objetos.sql
@@05_semillas.sql
