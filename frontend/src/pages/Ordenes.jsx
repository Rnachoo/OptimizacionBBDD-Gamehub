import { useEffect, useState } from 'react'
import { formatearMoneda } from '../catalogo/formato-moneda'
import { NOMBRES_PRODUCTOS } from '../catalogo/nombres-productos'
import { cancelarPendientes, consultarOrden, listarOrdenes, procesarOrdenes, resumirOrdenes } from '../services/ordenes-pagos'
import useOperacion from './useOperacion'

function DetalleOrden({ detalle, procesar, ocupado }) {
  return (
    <section className="panel-gamehub">
      <h2>Orden #{detalle.orderId}</h2>
      <p>Usuario #{detalle.userId} · {detalle.estado}</p>
      {!detalle.items.length && <p>Esta orden no tiene ítems registrados.</p>}
      {!!detalle.items.length && (
        <ul className="lista-detalle">
          {detalle.items.map((item, indice) => (
            <li key={item.productId + '-' + indice}>
              {NOMBRES_PRODUCTOS[item.productId] ?? 'Producto #' + item.productId}
              {' · '}{item.cantidad} × {formatearMoneda(item.precioUnitario)}
            </li>
          ))}
        </ul>
      )}
      <p><strong>Total {formatearMoneda(detalle.total)}</strong></p>
      <button type="button" className="boton-secundario" disabled={ocupado}
        onClick={() => procesar(detalle.userId)}>Procesar órdenes del usuario</button>
    </section>
  )
}

export default function Ordenes({ mostrarSalida }) {
  const [ordenes, setOrdenes] = useState(null)
  const [detalle, setDetalle] = useState(null)
  const [resumen, setResumen] = useState(null)
  const [dias, setDias] = useState('7')
  const { ocupado, error, ejecutar } = useOperacion()

  const cargarOrdenes = () => ejecutar(async () => setOrdenes(await listarOrdenes()))
  useEffect(() => { cargarOrdenes() }, [])

  const verDetalle = (id) => ejecutar(async () => setDetalle(await consultarOrden(id)))
  const procesar = (id) => ejecutar(async () => mostrarSalida((await procesarOrdenes(id)).salidaPlSql))

  function cargarResumen() {
    return ejecutar(async () => {
      const resultado = await resumirOrdenes()
      setResumen(resultado.estados)
      mostrarSalida(resultado.salidaPlSql)
    })
  }

  function cancelar(evento) {
    evento.preventDefault()
    return ejecutar(async () => {
      const reporte = await cancelarPendientes(dias)
      mostrarSalida(reporte.salidaPlSql)
      setResumen(null)
      setDetalle(null)
      setOrdenes(await listarOrdenes())
    })
  }

  return (
    <section className="contenedor vista-gamehub" aria-labelledby="titulo-ordenes">
      <div className="titulo-panel">
        <h1 id="titulo-ordenes">Órdenes</h1>
        <button type="button" className="boton-secundario" disabled={ocupado} onClick={cargarOrdenes}>Actualizar</button>
      </div>
      {ocupado && <p role="status">Consultando Órdenes…</p>}
      {error && <p role="alert" className="mensaje-error">{error}</p>}
      <div className="columnas-gamehub">
        <section className="panel-gamehub">
          <h2>Últimas 50 órdenes</h2>
          {ordenes?.length === 0 && <p>No hay órdenes registradas.</p>}
          {!!ordenes?.length && (
            <div className="table-responsive">
              <table className="table tabla-inventario align-middle">
                <thead><tr><th scope="col">Orden</th><th scope="col">Usuario</th><th scope="col">Estado</th><th scope="col">Detalle</th></tr></thead>
                <tbody>
                  {ordenes.map((item) => (
                    <tr key={item.orderId}>
                      <th scope="row">#{item.orderId}</th><td>#{item.userId}</td><td>{item.estado}</td>
                      <td><button type="button" className="boton-secundario" disabled={ocupado}
                        aria-label={'Ver detalle de orden ' + item.orderId} onClick={() => verDetalle(item.orderId)}>Ver</button></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
        <div className="secciones-gamehub">
          {detalle && <DetalleOrden detalle={detalle} procesar={procesar} ocupado={ocupado} />}
          <section className="panel-gamehub">
            <div className="titulo-panel">
              <h2>Resumen por estado</h2>
              <button type="button" className="boton-secundario" onClick={cargarResumen} disabled={ocupado}>Consultar</button>
            </div>
            {resumen?.length === 0 && <p>No hay órdenes para resumir.</p>}
            {!!resumen?.length && (
              <dl className="totales-gamehub">
                {resumen.map(({ estado, cantidad }) => (
                  <div key={estado}><dt>{estado}</dt><dd>{cantidad}</dd></div>
                ))}
              </dl>
            )}
          </section>
          <form className="panel-gamehub campos-gamehub" onSubmit={cancelar}>
            <h2>Cancelar órdenes pendientes</h2>
            <label htmlFor="ordenes-dias">Antigüedad superior a</label>
            <div className="campo-dias">
              <input id="ordenes-dias" type="number" min="1" max="2147483647" step="1" required
                value={dias} onChange={(e) => setDias(e.target.value)} disabled={ocupado} />
              <span>días</span>
            </div>
            <button type="submit" className="boton-secundario" disabled={ocupado}>Cancelar pendientes</button>
          </form>
        </div>
      </div>
    </section>
  )
}
