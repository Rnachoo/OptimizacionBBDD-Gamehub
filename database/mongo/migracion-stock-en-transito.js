db = db.getSiblingDB("gamehub_inventario");

const resultado = db.inventarios.updateMany(
  { stockEnTransito: { $exists: false } },
  { $set: { stockEnTransito: NumberLong(0) } }
);

print("Inventarios migrados: " + resultado.modifiedCount);