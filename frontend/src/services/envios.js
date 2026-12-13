import { pedir } from './inventario'

const URL_BASE = import.meta.env.VITE_ENVIOS_URL || 'http://localhost:8005/api/v1/envios'

// A diferencia del inventario, esta respuesta es una lista simple (no viene en formato HATEOAS)
export async function obtenerEnvios() {
  return (await pedir(URL_BASE)) ?? []
}

// Cambio manual: se envía el estado al que se quiere llegar y, si hay, una nota para el historial
export function cambiarEstadoEnvio(codigo, estado, nota) {
  return pedir(URL_BASE + '/' + encodeURIComponent(codigo) + '/estado', {
    method: 'PUT',
    body: JSON.stringify({ estado, nota: nota?.trim() || undefined })
  })
}

// Escaneo simulado del transportista: el backend aplica el evento con la misma tabla de transiciones
export function enviarEvento(codigo, evento) {
  return pedir(URL_BASE + '/eventos', {
    method: 'POST',
    body: JSON.stringify({ codigo, evento })
  })
}