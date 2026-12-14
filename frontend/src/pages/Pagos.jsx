import { useEffect, useState } from 'react'
import { formatearMoneda } from '../catalogo/formato-moneda'
import SelectorMedioPago from '../components/SelectorMedioPago'
import { aprobarPagos, consultarPagosPendientes } from '../services/ordenes-pagos'
import useOperacion from './useOperacion'

export default function Pagos({ mostrarSalida }) {
  const [pendientes, setPendientes] = useState(null)
  const [medio, setMedio] = useState('')
  const { ocupado, error, ejecutar } = useOperacion()

  function cargar() {
    return ejecutar(async () => {
      const resultado = await consultarPagosPendientes()
      setPendientes(resultado)
      mostrarSalida(resultado.salidaPlsql.join('\n'))
    })
  }

  useEffect(() => { cargar() }, [])

  function aprobar(evento) {
    evento.preventDefault()
    return ejecutar(async () => {
      const resultado = await aprobarPagos(medio)
      mostrarSalida(resultado.salidaPlsql.join('\n'))
      setPendientes(await consultarPagosPendientes())
    })
  }

  return (
    <section className="contenedor vista-gamehub" aria-labelledby="titulo-pagos">
      <h1 id="titulo-pagos">Pagos</h1>
      {ocupado && <p role="status">Consultando Pagos…</p>}
      {error && <p role="alert" className="mensaje-error">{error}</p>}
      <div className="columnas-gamehub">
        <section className="panel-gamehub">
          <div className="titulo-panel">
            <h2>Pagos pendientes</h2>
            <button type="button" className="boton-secundario" disabled={ocupado} onClick={cargar}>Actualizar</button>
          </div>
          {pendientes && <p><strong>Monto pendiente {formatearMoneda(pendientes.montoPendiente)}</strong></p>}
          {pendientes?.pagos?.length === 0 && <p>No hay pagos pendientes.</p>}
          {!!pendientes?.pagos?.length && (
            <ul className="lista-detalle">
              {pendientes.pagos.map((pago) => (
                <li key={pago.pagoId}>Pago #{pago.pagoId} · Orden #{pago.orderId} · {formatearMoneda(pago.monto)}</li>
              ))}
            </ul>
          )}
        </section>
        <form className="panel-gamehub campos-gamehub" onSubmit={aprobar}>
          <h2>Aprobación por lote</h2>
          <div className="campo-gamehub">
            <label htmlFor="pagos-medio">Medio de pago</label>
            <SelectorMedioPago id="pagos-medio" value={medio} onChange={setMedio} disabled={ocupado} />
          </div>
          <button type="submit" className="boton-primario" disabled={ocupado || !medio}>Aprobar pagos pendientes</button>
        </form>
      </div>
    </section>
  )
}
