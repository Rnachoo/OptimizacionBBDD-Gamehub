// Crea las colecciones del microservicio de inventario con validación e índices.
// Es idempotente: se puede volver a correr para actualizar las validaciones.
// Uso: mongosh "<MONGODB_URI>" mongo/esquema-inventario.js

db = db.getSiblingDB("gamehub_inventario");

const ESTADOS_ENVIO = [
  "PENDIENTE_DESPACHO", "EN_TRANSPORTE", "ENTREGADO", "CANCELADO",
  "DEVOLUCION_SOLICITADA", "EN_REVISION", "REINTEGRADO", "DESCARTADO"
];
const MOTIVOS_MOVIMIENTO = ["VENTA", "DEVOLUCION", "MERMA", "AJUSTE", "REPOSICION"];

const reglasInventarios = {
  $jsonSchema: {
    bsonType: "object",
    required: ["productId", "stockDisponible", "stockReservado", "stockMinimo", "ubicacion"],
    properties: {
      productId:       { bsonType: ["long", "int"], minimum: 1, description: "Id del producto, obligatorio y positivo" },
      stockDisponible: { bsonType: ["long", "int"], minimum: 0, description: "No puede ser negativo" },
      stockReservado:  { bsonType: ["long", "int"], minimum: 0, description: "No puede ser negativo" },
      stockEnTransito: { bsonType: ["long", "int"], minimum: 0, description: "Unidades despachadas sin entregar (opcional)" },
      stockEnRevision: { bsonType: ["long", "int"], minimum: 0, description: "Unidades devueltas en inspección (opcional)" },
      stockMinimo:     { bsonType: ["long", "int"], minimum: 0, description: "No puede ser negativo" },
      ubicacion:       { bsonType: "string", minLength: 1, description: "Ubicación en bodega, obligatoria" },
      fechaUltimaActualizacion: { bsonType: "date" }
    }
  }
};

const reglasMovimientos = {
  $jsonSchema: {
    bsonType: "object",
    required: ["inventoryId", "productId", "tipo", "cantidad", "fecha"],
    properties: {
      inventoryId: { bsonType: "string", minLength: 1, description: "Referencia al _id del inventario" },
      productId:   { bsonType: ["long", "int"], minimum: 1 },
      tipo:        { enum: ["ENTRADA", "SALIDA"], description: "Solo ENTRADA o SALIDA" },
      cantidad:    { bsonType: ["long", "int"], minimum: 1, description: "Mayor que cero" },
      fecha:       { bsonType: "date" },
      orderId:     { bsonType: ["long", "int"], minimum: 1, description: "Orden de Oracle que originó el movimiento (opcional)" },
      motivo:      { enum: MOTIVOS_MOVIMIENTO, description: "Por qué se movió el stock (opcional)" }
    }
  }
};

// Un documento por orden. Items e historial de estados van embebidos porque son pocos (acotados);
// los movimientos de stock siguen referenciados porque crecen sin límite.
const reglasEnvios = {
  $jsonSchema: {
    bsonType: "object",
    required: ["orderId", "codigoSeguimiento", "items", "estado", "historialEstados", "fechaCreacion"],
    properties: {
      orderId:           { bsonType: ["long", "int"], minimum: 1, description: "Orden de Oracle, un envío por orden" },
      codigoSeguimiento: { bsonType: "string", minLength: 1, description: "Código único para rastrear el envío" },
      items: {
        bsonType: "array",
        minItems: 1,
        items: {
          bsonType: "object",
          required: ["productId", "cantidad"],
          properties: {
            productId: { bsonType: ["long", "int"], minimum: 1 },
            cantidad:  { bsonType: ["long", "int"], minimum: 1 }
          }
        }
      },
      estado: { enum: ESTADOS_ENVIO, description: "Estado logístico actual" },
      historialEstados: {
        bsonType: "array",
        minItems: 1,
        maxItems: 10,
        description: "Embebido y acotado (como máximo 6 estados por envío): por eso no va en otra colección",
        items: {
          bsonType: "object",
          required: ["fecha", "estado", "origen"],
          properties: {
            fecha:  { bsonType: "date" },
            estado: { enum: ESTADOS_ENVIO },
            origen: { enum: ["MANUAL", "CODIGO"] },
            nota:   { bsonType: "string" }
          }
        }
      },
      fechaCreacion:            { bsonType: "date" },
      fechaUltimaActualizacion: { bsonType: "date" }
    }
  }
};

function crearOActualizar(nombre, reglas) {
  const existe = db.getCollectionNames().includes(nombre);
  if (existe) {
    db.runCommand({ collMod: nombre, validator: reglas, validationLevel: "strict", validationAction: "error" });
  } else {
    db.createCollection(nombre, { validator: reglas, validationLevel: "strict", validationAction: "error" });
  }
}

crearOActualizar("inventarios", reglasInventarios);
crearOActualizar("movimientos_inv", reglasMovimientos);
crearOActualizar("envios", reglasEnvios);

db.inventarios.createIndex({ productId: 1 }, { unique: true, name: "productId" });
db.movimientos_inv.createIndex({ inventoryId: 1, fecha: -1 }, { name: "inventario_fecha" });
db.envios.createIndex({ orderId: 1 }, { unique: true, name: "orderId" });
db.envios.createIndex({ codigoSeguimiento: 1 }, { unique: true, name: "codigoSeguimiento" });
db.envios.createIndex({ estado: 1 }, { name: "estado" });

print("Colecciones, validaciones e índices listos");