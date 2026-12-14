# GameHub EFT

Integración local de la parte de Marthin con la revisión `f9f059f` de [OptimizacionBBDD-Gamehub](https://github.com/Rnachoo/OptimizacionBBDD-Gamehub). Los scripts Oracle derivan del DDL y los packages del Informe 2 en Drive.

## Requisitos

- Java 21 y Maven 3.9 para los servicios.
- Node.js 22.12+ o Node.js 24 y npm para el frontend.
- MongoDB local o Atlas. Para el flujo de envíos con transacciones, usar un replica set o Atlas.
- Oracle Autonomous con SQLcl, o SQL Developer en modo script, y un esquema dedicado vacío con cuota y permisos para crear tablas, procedimientos y triggers. Pagos y órdenes comparten el mismo esquema.

## 1. MongoDB e inventario

Usa la base de demostración `gamehub_inventario`, que el script selecciona por nombre. Conéctate con `mongosh` y ejecuta `load("database/mongo/esquema-inventario.js")` desde la raíz del proyecto. En una base existente, revisa la migración de stock en tránsito antes de aplicarla. El seeder del perfil `dev` carga los productos 1 a 8 al iniciar el servicio sobre inventario vacío.

En una terminal PowerShell en la raíz, carga la URI de Mongo en `MONGODB_URI`. Para Mongo local puedes usar `mongodb://localhost:27017/gamehub_inventario`. Luego inicia el servicio y verifica que el inventario devuelva ocho productos.

```powershell
$env:SPRING_PROFILES_ACTIVE = 'dev'
mvn -f msvc-inventory/pom.xml spring-boot:run
```

[Inventario en Swagger](http://localhost:8005/docs/swagger-ui.html)

El perfil `dev` es para la demostración local. Para ejecutar con JWT, configura `JWT_SECRET` según `msvc-inventory/.env.example` y arranca sin ese perfil.

## 2. Oracle

Conéctate al esquema asignado y ejecuta `@sql/instalar.sql` desde la raíz con SQLcl. El instalador crea las cuatro tablas, compila ambos packages y sus triggers, comprueba los ocho objetos programables y carga tres órdenes y tres pagos de ejemplo. Ejecútalo una sola vez por esquema. Para actualizar un esquema que ya tiene las cuatro tablas del Informe 2, revisa sus columnas y ejecuta `02_ordenes.sql`, `03_pagos.sql` y `04_validar_objetos.sql` en ese orden.

Los datos semilla cubren los productos 1 a 7 con los precios base del catálogo existente. El producto 8 existe en el inventario EP3 y queda pendiente confirmar su precio. Las órdenes de ejemplo sirven para probar pagos. Para probar la relación con el inventario, crea una orden nueva con el checkout cuando se integre.

## 3. Pagos y órdenes

Copia `msvc-pagos/.env.example` para usarlo como referencia. Configura las variables en la terminal que va a lanzar Maven. Spring toma las variables del proceso. Para Autonomous con mTLS, extrae el wallet fuera del repo y ajusta su alias TNS. `TNS_ADMIN` apunta al directorio extraído.

```powershell
$env:SPRING_PROFILES_ACTIVE = 'dev'
$env:TNS_ADMIN = Read-Host 'Ruta absoluta del directorio del wallet'
$aliasTns = Read-Host 'Alias de tnsnames.ora'
$walletPath = $env:TNS_ADMIN.Replace('\','/')
$env:ORACLE_JDBC_URL = "jdbc:oracle:thin:@${aliasTns}?TNS_ADMIN=$walletPath"
$env:ORACLE_USER = Read-Host 'Usuario del esquema'
$env:ORACLE_PASSWORD = Read-Host 'Contraseña de Oracle' -MaskInput
mvn -f msvc-pagos/pom.xml spring-boot:run
```

[Pagos en Swagger](http://localhost:8007/docs/swagger-ui.html)

| Método | Ruta bajo `/api/v1/pagos` | Contrato |
| --- | --- | --- |
| POST | raíz | `{"orderId":1,"monto":49990,"metodoPago":"DEBITO"}` → HTTP 201 con `pagoId` y `estado`. Usar una orden pendiente sin pago. |
| PUT | `/{id}/aprobar` | Devuelve `pagoId` y `estado`. |
| PUT | `/{id}/rechazar` | Devuelve `pagoId` y `estado`. Puede rechazar un pago previamente aprobado para compensar un checkout fallido. |
| GET | `/pendientes` | Devuelve `montoPendiente` y `salidaPlsql`. |
| POST | `/lote-aprobacion?metodo=DEBITO` | Devuelve `aprobados` y `salidaPlsql`. |

Métodos válidos según Oracle: `TARJETA_CREDITO`, `DEBITO`, `TRANSFERENCIA` y `PAYPAL`. Los errores de negocio llevan `{"mensaje":"..."}`. ORA-20032 devuelve 400 y ORA-20030/20031 devuelven 409. `mvn -f msvc-pagos/pom.xml test` ejecuta las pruebas HTTP con Mockito.

Servicio de órdenes en el puerto 8006. Configura `ORDENES_ORACLE_URL`, `ORDENES_ORACLE_USER` y `ORDENES_ORACLE_PASSWORD` con el mismo esquema que Pagos. Ejecuta `mvn -f msvc-ordenes/pom.xml spring-boot:run` en otra terminal.

- `pkg_msvc_ordenes.prc_registrar_orden_json(p_user_id, p_codigo_promo, p_items_json, p_order_id OUT, p_descuento_pct DEFAULT 0)`. Enviar `p_items_json` como CLOB. Cada objeto usa `productId`, `cantidad` y `precioUnitario`, con un máximo de 20 líneas.
- `pkg_msvc_ordenes.prc_actualizar_estado_orden(p_order_id, p_estado)`. Estados del CHECK: `PENDIENTE`, `PAGADA`, `ENVIADA`, `CANCELADA`. ORA-20013 indica orden inexistente, ORA-20014 estado inválido y ORA-20016 JSON o datos inválidos.
- `OracleOutput` se puede reutilizar desde órdenes. Invocar `capturar` dentro de una transacción del mismo `DataSource` para que la llamada PL/SQL y `DBMS_OUTPUT.GET_LINES` usen la misma sesión Oracle.
- Los procedimientos de negocio dejan COMMIT y ROLLBACK final al cliente. El instalador sí confirma los datos semilla.

## 4. Frontend

En una tercera terminal, configura `frontend/.env.local` desde `frontend/.env.example` si vas a cambiar la URL de inventario.

```powershell
Set-Location frontend
npm ci
npm run dev
```

[Frontend local](http://localhost:5173)

El frontend integra inventario, envíos, checkout, órdenes y pagos. La plantilla incluye las URLs locales de los tres servicios. La conciliación Oracle–Mongo del paquete I queda pendiente.

## Archivos locales

Guarda el wallet fuera del proyecto y las configuraciones locales en archivos ignorados. Usa las plantillas publicables para compartir los nombres de variables. Antes de integrar cambios, comprueba `git status --short` y los archivos que quedaron en staging.


La revisión del repositorio base detectó un valor JWT por defecto en revisiones anteriores. La copia actual no incluye ese valor ni el historial Git. Si la clave anterior se usó en algún entorno, rótala antes de reutilizar ese entorno.
