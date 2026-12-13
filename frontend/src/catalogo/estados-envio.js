// Textos y colores para mostrar los estados y eventos de un envío.
// Las reglas de qué cambios se permiten viven en el microservicio: el panel solo muestra
// los botones que el backend informa en "transicionesPermitidas".

// clase: color de la insignia (ver estilos de envios.css y componentes-gamehub.css)
export const ESTADOS_ENVIO = {
  PENDIENTE_DESPACHO: { texto: 'Pendiente de despacho', clase: 'estado-envio-pendiente' },
  EN_TRANSPORTE: { texto: 'En transporte', clase: 'estado-envio-transporte' },
  ENTREGADO: { texto: 'Entregado', clase: 'estado-entregado' },
  CANCELADO: { texto: 'Cancelado', clase: 'estado-envio-cancelado' },
  DEVOLUCION_SOLICITADA: { texto: 'Devolución solicitada', clase: 'estado-envio-devolucion' },
  EN_REVISION: { texto: 'En revisión', clase: 'estado-envio-devolucion' },
  REINTEGRADO: { texto: 'Reintegrado', clase: 'estado-entregado' },
  DESCARTADO: { texto: 'Descartado', clase: 'estado-envio-cancelado' }
}

// destino: estado al que lleva el evento (el cambio manual envía el estado, no el evento)
// boton: texto del botón de cambio manual
// escaneo: texto en el selector del escaneo simulado (solo los eventos que puede disparar un código)
// peligro: acciones que no se pueden deshacer, piden confirmación
export const EVENTOS_ENVIO = {
  RETIRADO: { destino: 'EN_TRANSPORTE', boton: 'Marcar en transporte', escaneo: 'Retirado por el transportista' },
  ENTREGADO: { destino: 'ENTREGADO', boton: 'Marcar entregado', escaneo: 'Entregado al cliente' },
  CANCELADO: { destino: 'CANCELADO', boton: 'Cancelar envío', peligro: true },
  DEVOLUCION_INICIADA: {
    destino: 'DEVOLUCION_SOLICITADA',
    boton: 'Solicitar devolución',
    escaneo: 'Devolución iniciada por el cliente'
  },
  DEVOLUCION_RECIBIDA: {
    destino: 'EN_REVISION',
    boton: 'Recibir devolución',
    escaneo: 'Devolución recibida en bodega'
  },
  REINTEGRADO: { destino: 'REINTEGRADO', boton: 'Reintegrar al stock' },
  DESCARTADO: { destino: 'DESCARTADO', boton: 'Descartar (merma)', peligro: true }
}

// Reintegrar, descartar y cancelar son decisiones de una persona: no tienen escaneo
export const EVENTOS_ESCANEO = Object.entries(EVENTOS_ENVIO)
  .filter(([, evento]) => evento.escaneo)
  .map(([id, evento]) => ({ id, texto: evento.escaneo }))