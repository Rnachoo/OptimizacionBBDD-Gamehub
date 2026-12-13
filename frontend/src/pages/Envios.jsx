import { Fragment, useEffect, useState } from 'react'
import { cambiarEstadoEnvio, enviarEvento, obtenerEnvios } from '../services/envios'
import { NOMBRES_PRODUCTOS } from '../catalogo/nombres-productos'
import { ESTADOS_ENVIO, EVENTOS_ENVIO, EVENTOS_ESCANEO } from '../catalogo/estados-envio'
import '../styles/inventario.css'
import '../styles/envios.css'

// El envío no trae nombres, solo el id del producto
const nombreProducto = (productoId) => NOMBRES_PRODUCTOS[productoId] ?? 'Producto #' + productoId

const formatearFecha = (fecha) =>
  new Date(fecha).toLocaleString('es-CL', { dateStyle: 'short', timeStyle: 'short' })

// Si llegara un estado que el panel no conoce, se muestra tal cual en vez de romper la tabla
const datosEstado = (estado) =>
  ESTADOS_ENVIO[estado] ?? { texto: estado, clase: 'estado-envio-pendiente' }

function InsigniaEstado({ estado }) {
  const datos = datosEstado(estado)
  return <span className={'estado-orden ' + datos.clase}>{datos.texto}</span>
}

function PanelEnvio({ envio, ocupado, onCambiarEstado }) {
  const [nota, setNota] = useState('')
  const codigo = envio.codigoSeguimiento
  // Eventos que el backend permite desde el estado actual (ya vienen validados)
  const transiciones = envio.transicionesPermitidas ?? []

  async function manejarCambio(idEvento) {
    const cambiado = await onCambiarEstado(envio, idEvento, nota)
    if (cambiado) {
      setNota('')
    }
  }

  return (
    <div className="panel-inventario">
      <div className="forms-inventario">
        <div>
          <h3>Cambiar estado</h3>
          {transiciones.length ? (
            <>
              <div className="campo-formulario">
                <label htmlFor={'nota-' + codigo}>Nota (opcional)</label>
                <input
                  id={'nota-' + codigo}
                  type="text"
                  maxLength={200}
                  value={nota}
                  onChange={(e) => setNota(e.target.value)}
                />
              </div>
              <div className="acciones-fila">
                {transiciones.map((idEvento) => {
                  const evento = EVENTOS_ENVIO[idEvento]
                  return (
                    <button
                      key={idEvento}
                      type="button"
                      className={'boton-secundario' + (evento?.peligro ? ' boton-peligro' : '')}
                      onClick={() => manejarCambio(idEvento)}
                      disabled={ocupado}
                    >
                      {evento?.boton ?? idEvento}
                    </button>
                  )
                })}
              </div>
            </>
          ) : (
            <p>Este envío ya no admite más cambios de estado.</p>
          )}
        </div>
      </div>

      <div>
        <h3>Historial de estados</h3>
        <table className="table tabla-inventario tabla-historial">
          <thead>
            <tr>
              <th scope="col">Fecha</th>
              <th scope="col">Estado</th>
              <th scope="col">Origen</th>
              <th scope="col">Nota</th>
            </tr>
          </thead>
          <tbody>
            {[...(envio.historialEstados ?? [])].reverse().map((registro, indice) => (
              <tr key={registro.fecha + '-' + indice}>
                <td>{formatearFecha(registro.fecha)}</td>
                <td>{datosEstado(registro.estado).texto}</td>
                <td>{registro.origen === 'CODIGO' ? 'Código' : 'Manual'}</td>
                <td>{registro.nota ?? '-'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

export default function Envios() {
  const [envios, setEnvios] = useState([])
  const [cargando, setCargando] = useState(true)
  const [ocupado, setOcupado] = useState(false)
  const [aviso, setAviso] = useState(null) // { exito: boolean, texto: string }
  const [abierto, setAbierto] = useState(null) // código del envío con el panel desplegado
  const [filtro, setFiltro] = useState('TODOS')
  const [codigoEscaneo, setCodigoEscaneo] = useState('')
  const [eventoEscaneo, setEventoEscaneo] = useState(EVENTOS_ESCANEO[0].id)

  function avisoErrorCarga(error) {
    return {
      exito: false,
      texto:
        'No se pudo cargar los envíos: ' +
        error.message +
        '. Revisa que el microservicio esté corriendo en el puerto 8005.'
    }
  }

  // Botón "Actualizar"
  async function cargar() {
    setCargando(true)
    try {
      setEnvios(await obtenerEnvios())
    } catch (error) {
      setAviso(avisoErrorCarga(error))
    } finally {
      setCargando(false)
    }
  }

  // Carga inicial (el estado "cargando" ya parte en true)
  useEffect(() => {
    let activo = true

    obtenerEnvios()
      .then((lista) => {
        if (activo) setEnvios(lista)
      })
      .catch((error) => {
        if (activo) setAviso(avisoErrorCarga(error))
      })
      .finally(() => {
        if (activo) setCargando(false)
      })

    return () => {
      activo = false
    }
  }, [])

  // Ejecuta una acción, muestra el resultado y recarga la tabla. Devuelve true si salió bien.
  async function ejecutar(accion, mensajeExito) {
    setOcupado(true)
    setAviso(null)
    try {
      const resultado = await accion()
      const texto = typeof mensajeExito === 'function' ? mensajeExito(resultado) : mensajeExito
      setAviso({ exito: true, texto })
      setEnvios(await obtenerEnvios())
      return true
    } catch (error) {
      setAviso({ exito: false, texto: error.message })
      return false
    } finally {
      setOcupado(false)
    }
  }

  // Cambio manual desde el panel de un envío
  function manejarCambioEstado(envio, idEvento, nota) {
    const evento = EVENTOS_ENVIO[idEvento]
    const codigo = envio.codigoSeguimiento
    if (
      evento.peligro &&
      !window.confirm('¿' + evento.boton + ' (' + codigo + ')? Esta acción no se puede deshacer.')
    ) {
      return false
    }
    return ejecutar(
      () => cambiarEstadoEnvio(codigo, evento.destino, nota),
      'Envío ' + codigo + ': ' + datosEstado(evento.destino).texto + '.'
    )
  }

  // Escaneo simulado: igual que el aviso de un transportista, solo trae el código y el evento
  async function manejarEscaneo(evento) {
    evento.preventDefault()
    const codigo = codigoEscaneo.trim()
    const registrado = await ejecutar(
      () => enviarEvento(codigo, eventoEscaneo),
      (envio) => 'Escaneo registrado: ' + codigo + ' pasó a ' + datosEstado(envio.estado).texto + '.'
    )
    if (registrado) {
      setCodigoEscaneo('')
    }
  }

  const visibles = filtro === 'TODOS' ? envios : envios.filter((envio) => envio.estado === filtro)
  const pendientes = envios.filter((envio) => envio.estado === 'PENDIENTE_DESPACHO').length
  const enTransporte = envios.filter((envio) => envio.estado === 'EN_TRANSPORTE').length

  return (
    <div className="contenedor">
      <nav className="ruta-navegacion" aria-label="Ruta de navegación">
        GameHub &gt; <span aria-current="page">Envíos</span>
      </nav>

      <section className="seccion-inventario" aria-labelledby="titulo-envios">
        <div className="cabecera-inventario">
          <div>
            <h1 id="titulo-envios">Envíos</h1>
            {!cargando && (
              <p>
                {envios.length} envíos. Pendientes de despacho: {pendientes}. En transporte: {enTransporte}.
              </p>
            )}
          </div>
          <div className="acciones-inventario">
            <button type="button" className="boton-secundario" onClick={cargar} disabled={cargando || ocupado}>
              Actualizar
            </button>
          </div>
        </div>

        <form className="escaneo-envio" onSubmit={manejarEscaneo} aria-labelledby="titulo-escaneo">
          <h2 id="titulo-escaneo">Simular escaneo del transportista</h2>
          <p>Ingresa el código de seguimiento y el evento que registró el transportista.</p>
          <div className="fila-formulario">
            <div className="campo-formulario">
              <label htmlFor="codigo-escaneo">Código de seguimiento</label>
              <input
                id="codigo-escaneo"
                type="text"
                list="codigos-envio"
                placeholder="GH-XXXXXXXXXX"
                required
                value={codigoEscaneo}
                onChange={(e) => setCodigoEscaneo(e.target.value)}
              />
              <datalist id="codigos-envio">
                {envios.map((envio) => (
                  <option key={envio.id} value={envio.codigoSeguimiento} />
                ))}
              </datalist>
            </div>
            <div className="campo-formulario">
              <label htmlFor="evento-escaneo">Evento</label>
              <select
                id="evento-escaneo"
                value={eventoEscaneo}
                onChange={(e) => setEventoEscaneo(e.target.value)}
              >
                {EVENTOS_ESCANEO.map((evento) => (
                  <option key={evento.id} value={evento.id}>
                    {evento.texto}
                  </option>
                ))}
              </select>
            </div>
            <button type="submit" className="boton-primario" disabled={cargando || ocupado}>
              Enviar escaneo
            </button>
          </div>
        </form>

        {aviso && (
          <p className={aviso.exito ? 'aviso-inventario aviso-exito' : 'aviso-inventario mensaje-error'} role="alert">
            {aviso.texto}
          </p>
        )}

        {cargando && <p>Cargando envíos...</p>}

        {!cargando && envios.length === 0 && (
          <div className="sin-ordenes">
            <p>Todavía no hay envíos. Se crean automáticamente cuando se confirma una venta.</p>
          </div>
        )}

        {!cargando && envios.length > 0 && (
          <>
            <div className="filtro-envios">
              <label htmlFor="filtro-estado">Filtrar por estado</label>
              <select id="filtro-estado" value={filtro} onChange={(e) => setFiltro(e.target.value)}>
                <option value="TODOS">Todos</option>
                {Object.entries(ESTADOS_ENVIO).map(([id, estado]) => (
                  <option key={id} value={id}>
                    {estado.texto}
                  </option>
                ))}
              </select>
            </div>

            {visibles.length === 0 ? (
              <div className="sin-ordenes">
                <p>No hay envíos en ese estado.</p>
              </div>
            ) : (
              <div className="table-responsive">
                <table className="table tabla-inventario align-middle" aria-label="Envíos">
                  <thead>
                    <tr>
                      <th scope="col">Código</th>
                      <th scope="col">Orden</th>
                      <th scope="col">Productos</th>
                      <th scope="col">Estado</th>
                      <th scope="col">Actualizado</th>
                      <th scope="col">Acciones</th>
                    </tr>
                  </thead>
                  <tbody>
                    {visibles.map((envio) => {
                      const desplegado = abierto === envio.codigoSeguimiento
                      return (
                        <Fragment key={envio.id}>
                          <tr>
                            <td>
                              <span className="codigo-envio">{envio.codigoSeguimiento}</span>
                            </td>
                            <td>#{envio.orderId}</td>
                            <td>
                              <ul className="lista-productos-envio">
                                {envio.items.map((item) => (
                                  <li key={item.productId}>
                                    {nombreProducto(item.productId)} × {item.cantidad}
                                  </li>
                                ))}
                              </ul>
                            </td>
                            <td>
                              <InsigniaEstado estado={envio.estado} />
                            </td>
                            <td>{formatearFecha(envio.fechaUltimaActualizacion ?? envio.fechaCreacion)}</td>
                            <td className="acciones-fila">
                              <button
                                type="button"
                                className="boton-secundario"
                                aria-expanded={desplegado}
                                onClick={() => setAbierto(desplegado ? null : envio.codigoSeguimiento)}
                              >
                                {desplegado ? 'Cerrar' : 'Gestionar'}
                              </button>
                            </td>
                          </tr>

                          {desplegado && (
                            <tr>
                              <td colSpan={6} className="celda-panel">
                                <PanelEnvio
                                  envio={envio}
                                  ocupado={ocupado}
                                  onCambiarEstado={manejarCambioEstado}
                                />
                              </td>
                            </tr>
                          )}
                        </Fragment>
                      )
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </>
        )}
      </section>
    </div>
  )
}