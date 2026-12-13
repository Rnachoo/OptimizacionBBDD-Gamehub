// Deja stockEnRevision en 0 en los inventarios que existían antes de las devoluciones.
// Es idempotente: solo toca los documentos que todavía no tienen el campo.
// Uso: mongosh "<MONGODB_URI>" mongo/migracion-stock-en-revision.js

db = db.getSiblingDB("gamehub_inventario");

const resultado = db.inventarios.updateMany(
  { stockEnRevision: { $exists: false } },
  { $set: { stockEnRevision: NumberLong(0) } }
);

print("Inventarios migrados: " + resultado.modifiedCount);