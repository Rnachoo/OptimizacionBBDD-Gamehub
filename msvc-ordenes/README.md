# GameHub · Registro de órdenes en Oracle

Usa Java 21 y el esquema de desarrollo donde están compilados `PKG_MSVC_ORDENES` y su cuerpo. El servicio conecta con el esquema propietario del package y espera la firma pública de `PRC_REGISTRAR_ORDEN_BULK` que recibe usuario, código de promoción, VARRAY de ítems e ID de salida.

En PowerShell, con `JAVA_HOME` apuntando a un JDK 21, configura la conexión y ejecuta el módulo desde la raíz del proyecto:

```powershell
$env:ORDENES_ORACLE_URL = 'jdbc:oracle:thin:@TU_ALIAS?TNS_ADMIN=C:/ruta/wallet-gamehub'
$env:ORDENES_ORACLE_USER = Read-Host 'Usuario del esquema GameHub'
$claveOrdenes = Read-Host 'Clave de Oracle' -AsSecureString
$env:ORDENES_ORACLE_PASSWORD = [System.Net.NetworkCredential]::new('', $claveOrdenes).Password
$env:SERVER_ADDRESS = '127.0.0.1'
.\msvc-inventory\mvnw.cmd -f .\msvc-ordenes\pom.xml spring-boot:run
```

Para una conexión por servicio sin wallet, usa la URL JDBC de esa instancia en `ORDENES_ORACLE_URL`. En Autonomous con wallet, usa el alias de `tnsnames.ora` y la ruta de la carpeta descomprimida en `TNS_ADMIN`. [Conexión JDBC Thin con wallet](https://docs.oracle.com/en/cloud/paas/autonomous-database/serverless/adbsb/connect-jdbc-thin-wallet.html)

También puedes usar el lanzador de Windows desde la raíz. Primero empaqueta Órdenes con `.\msvc-inventory\mvnw.cmd -f .\msvc-ordenes\pom.xml -DskipTests package`. Después ejecuta `.\msvc-ordenes\Iniciar-SwaggerOracle.ps1`. El lanzador acepta `-JdbcUrl` y solicita el usuario y la contraseña en la terminal.

Abre [Swagger UI](http://localhost:8006/docs/swagger-ui.html), ejecuta `POST /api/v1/ordenes` y usa IDs que existan en la base de desarrollo:

```json
{
  "userId": 1,
  "items": [
    {"productId": 1, "cantidad": 1, "precioUnitario": 24990}
  ]
}
```

Con `201 Created`, usa el `orderId` devuelto para verificar la orden `PENDIENTE` y sus líneas desde otra sesión SQL:

```sql
SELECT order_id, user_id, estado, subtotal, total
FROM orders
WHERE order_id = :order_id;

SELECT product_id, cantidad, precio_unit
FROM order_items
WHERE order_id = :order_id;
```

El servicio arma el VARRAY en un bloque PL/SQL que llama al procedimiento existente. Si el package todavía no está instalado, usa el DDL vigente del equipo. El package que usa este registro espera, entre otras columnas, `orders.codigo_promo` y `order_items.precio_unit`.

## Cambio de estado y checkout

`PUT /api/v1/ordenes/{id}/estado` usa `PKG_MSVC_ORDENES.PRC_ACTUALIZAR_ESTADO_ORDEN` con el ID y el nuevo estado como parámetros posicionales. El package instalado debe incluir esa firma.

| Variable | Valor local por defecto |
| --- | --- |
| `INVENTARIO_API_URL` | `http://localhost:8005/api/v1/inventories` |
| `ENVIOS_API_URL` | `http://localhost:8005/api/v1/envios` |
| `PAGOS_API_URL` | `http://localhost:8007/api/v1/pagos` |

Para servicios autenticados, configura `INVENTARIO_API_TOKEN` o `PAGOS_API_TOKEN` en el proceso. `POST /api/v1/pagos` recibe `{orderId, monto, metodoPago}` y debe devolver `pagoId`. Inventario recibe `{cantidad, orderId}` al confirmar la venta y, con el módulo de envíos, devuelve `codigoSeguimiento`.

El checkout registra los pasos y ejecuta las compensaciones disponibles si una operación falla. Si un servicio pierde la respuesta de una operación, el resultado puede requerir revisión antes de repetir la compra. `simularRechazoPago` registra un pago de prueba y lo rechaza durante la compensación.

## Prueba con Inventario local

Levanta Inventario con el perfil `dev` y un MongoDB de prueba con replica set y productos 1 y 2 con stock. Usa una base descartable y un estado limpio para cada ejecución, porque la prueba usa IDs de orden fijos y modifica stock real de esa base.

```powershell
.\msvc-inventory\mvnw.cmd -f .\msvc-ordenes\pom.xml "-Dtest=CheckoutInventarioIT" "-Dgamehub.it.inventory-url=http://127.0.0.1:8005" test
```

La prueba simula Oracle y Pagos. Verifica la reserva al confirmar la compra y comprueba que, al retirar y entregar el envío, el historial de Inventario registra la salida con su `orderId`. También comprueba que el rechazo de pago devuelve el stock disponible.
