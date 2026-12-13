const ordenes = (import.meta.env.VITE_ORDENES_URL || 'http://localhost:8006/api/v1/ordenes').replace(/\/$/, '')
const checkout = import.meta.env.VITE_CHECKOUT_URL || 'http://localhost:8006/api/v1/checkout'
const pagos = (import.meta.env.VITE_PAGOS_URL || 'http://localhost:8007/api/v1/pagos').replace(/\/$/, '')

async function pedir(url, method = 'GET', datos) {
  const opciones = { method, headers: { Accept: 'application/json' } }
  if (datos !== undefined) {
    opciones.headers['Content-Type'] = 'application/json'
    opciones.body = JSON.stringify(datos)
  }
  const respuesta = await fetch(url, opciones)
  const cuerpo = await respuesta.json().catch(() => null)
  if (!respuesta.ok) {
    const error = new Error(cuerpo?.mensaje ?? 'El servicio respondió con código ' + respuesta.status + '.')
    error.respuesta = cuerpo
    throw error
  }
  return cuerpo
}

export const listarOrdenes = () => pedir(ordenes)
export const consultarOrden = (id) => pedir(ordenes + '/' + encodeURIComponent(id))
export const resumirOrdenes = () => pedir(ordenes + '/resumen')
export const procesarOrdenes = (userId) => pedir(ordenes + '/' + encodeURIComponent(userId) + '/proceso')
export const cancelarPendientes = (dias) => pedir(ordenes + '/cancelar-pendientes?' + new URLSearchParams({ dias }), 'POST')
export const completarCheckout = (datos) => pedir(checkout, 'POST', datos)
export const consultarPagosPendientes = () => pedir(pagos + '/pendientes')
export const aprobarPagos = (metodo) => pedir(pagos + '/lote-aprobacion?' + new URLSearchParams({ metodo }), 'POST')
