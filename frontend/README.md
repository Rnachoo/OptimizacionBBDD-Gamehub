# Interfaz GameHub

Interfaz React para Inventario, Checkout, Órdenes, Pagos y Envíos. La consola PL/SQL conserva el texto del último reporte consultado.

## Cómo correrla
1. Desde la raíz, levanta Inventario (8005) con `.\msvc-inventory\mvnw.cmd -f .\msvc-inventory\pom.xml spring-boot:run "-Dspring-boot.run.profiles=dev"`. Levanta también Órdenes (8006) y el servicio de Pagos del equipo (8007).
2. Usa las URLs de `.env.example` si necesitas apuntar a puertos o servicios distintos.
3. En esta carpeta ejecuta `npm ci` y luego `npm run dev`. Abre [GameHub](http://localhost:5173).

El puerto 5173 es fijo porque el CORS del backend (`SecurityConfig`) solo permite 5173 y 3000.

## Nombres de producto
El inventario solo trae el `productId`. Los nombres salen de `src/catalogo/nombres-productos.js`;
si un id no está ahí, la tabla muestra "Producto #id".

El precio unitario del carrito se ingresa para la compra de prueba porque Inventario entrega stock sin precios.
