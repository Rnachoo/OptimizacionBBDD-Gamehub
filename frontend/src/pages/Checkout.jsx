import { useEffect, useState } from 'react'
import { NOMBRES_PRODUCTOS } from '../catalogo/nombres-productos'
import { formatearMoneda } from '../catalogo/formato-moneda'
import SelectorMedioPago from '../components/SelectorMedioPago'
import { obtenerInventarios } from '../services/inventario'
import { completarCheckout } from '../services/ordenes-pagos'

const nombreProducto = (id) => NOMBRES_PRODUCTOS[id] ?? 'Producto #' + id

function ResultadoCheckout({ resultado }) {
  return (
    <section className="panel-gamehub resultado-checkout" aria-label="Resultado de la compra" aria-live="polite">
      <h2>Resultado de la compra</h2>
      <p className={resultado.resultado === 'EXITOSO' ? 'texto-exito' : 'mensaje-error'}>{resultado.mensaje}</p>
      <ul className="referencias-checkout">
        {resultado.orderId != null && <li>Orden #{resultado.orderId}</li>}
        {resultado.pagoId != null && <li>Pago #{resultado.pagoId}</li>}
        {resultado.codigoSeguimiento && <li>Seguimiento <strong>{resultado.codigoSeguimiento}</strong></li>}
      </ul>
      <ol className="pasos-checkout">
        {resultado.pasos.map((paso, indice) => (
          <li key={indice}>
            <strong>{paso.paso.replaceAll('_', ' ').toLowerCase()}</strong>{' · '}
            <span>{paso.motor}</span>{' · '}
            <span className={paso.resultado === 'EXITOSO' ? 'texto-exito' : 'mensaje-error'}>
              {paso.resultado === 'EXITOSO' ? 'OK' : 'Falló'}
            </span>
            {paso.mensaje && <p>{paso.mensaje}</p>}
          </li>
        ))}
      </ol>
    </section>
  )
}

export default function Checkout() {
  const [productos, setProductos] = useState([])
  const [carrito, setCarrito] = useState([])
  const [usuario, setUsuario] = useState('')
  const [medio, setMedio] = useState('')
  const [simular, setSimular] = useState(false)
  const [cargando, setCargando] = useState(true)
  const [ocupado, setOcupado] = useState(false)
  const [falloInventario, setFalloInventario] = useState('')
  const [error, setError] = useState('')
  const [resultado, setResultado] = useState(null)

  async function cargarStock() {
    setCargando(true)
    setFalloInventario('')
    try {
      const inventarios = await obtenerInventarios()
      setProductos(inventarios.filter((item) => item.productId >= 1 && item.productId <= 8)
        .sort((a, b) => a.productId - b.productId))
    } catch {
      setFalloInventario('No se pudo consultar el stock de Inventario.')
    } finally {
      setCargando(false)
    }
  }

  useEffect(() => { cargarStock() }, [])

  function agregar(productId) {
    setCarrito((actual) => [...actual, { productId, cantidad: '1', precioUnitario: '' }])
  }

  function editar(productId, campo, valor) {
    setCarrito((actual) => actual.map((item) => item.productId === productId ? { ...item, [campo]: valor } : item))
  }

  async function enviar(evento) {
    evento.preventDefault()
    setOcupado(true)
    setError('')
    setResultado(null)
    try {
      const compra = await completarCheckout({
        userId: Number(usuario),
        medioPago: medio,
        simularRechazoPago: simular,
        items: carrito.map(({ productId, cantidad, precioUnitario }) => ({
          productId, cantidad: Number(cantidad), precioUnitario: Number(precioUnitario)
        }))
      })
      setResultado(compra)
      setCarrito([])
    } catch (fallo) {
      if (Array.isArray(fallo.respuesta?.pasos)) {
        setResultado(fallo.respuesta)
      } else {
        setError(fallo.message)
      }
    } finally {
      await cargarStock()
      setOcupado(false)
    }
  }

  const total = carrito.reduce((suma, item) => suma + Number(item.cantidad) * Number(item.precioUnitario), 0)

  return (
    <section className="contenedor vista-gamehub" aria-labelledby="titulo-checkout">
      <h1 id="titulo-checkout">Checkout</h1>
      <div className="columnas-gamehub">
        <section className="panel-gamehub" aria-label="Productos">
          <div className="titulo-panel">
            <h2>Productos</h2>
            <button type="button" className="boton-secundario" onClick={cargarStock} disabled={cargando || ocupado}>Actualizar stock</button>
          </div>
          {cargando && <p role="status">Cargando stock…</p>}
          {falloInventario && <p role="alert" className="mensaje-error">{falloInventario}</p>}
          {!cargando && !falloInventario && productos.length === 0 && <p>Inventario no tiene productos para el checkout.</p>}
          <ul className="lista-productos">
            {productos.map((producto) => {
              const agregado = carrito.some((item) => item.productId === producto.productId)
              return (
                <li key={producto.productId}>
                  <div><strong>{nombreProducto(producto.productId)}</strong><small>Disponibles {producto.stockDisponible}</small></div>
                  <button type="button" className="boton-secundario" disabled={ocupado || agregado || producto.stockDisponible <= 0}
                    onClick={() => agregar(producto.productId)}>{agregado ? 'En el carrito' : 'Agregar'}</button>
                </li>
              )
            })}
          </ul>
        </section>

        <form className="panel-gamehub" onSubmit={enviar}>
          <h2>Carrito</h2>
          <fieldset disabled={ocupado} className="campos-gamehub">
            {carrito.length === 0 && <p>Agrega productos para iniciar la compra.</p>}
            {carrito.map((item) => (
              <div className="fila-carrito" key={item.productId}>
                <div className="titulo-panel">
                  <strong>{nombreProducto(item.productId)}</strong>
                  <button type="button" className="boton-secundario" aria-label={'Quitar ' + nombreProducto(item.productId)}
                    onClick={() => setCarrito((actual) => actual.filter((fila) => fila.productId !== item.productId))}>Quitar</button>
                </div>
                <div className="par-campos">
                  <label>Cantidad
                    <input type="number" required min="1" step="1"
                      max={productos.find((producto) => producto.productId === item.productId)?.stockDisponible}
                      value={item.cantidad} onChange={(e) => editar(item.productId, 'cantidad', e.target.value)} />
                  </label>
                  <label>Precio unitario (CLP)
                    <input type="number" required min="0" max="99999999.99" step="0.01"
                      value={item.precioUnitario} onChange={(e) => editar(item.productId, 'precioUnitario', e.target.value)} />
                  </label>
                </div>
              </div>
            ))}
            <div className="par-campos">
              <label>ID de usuario de Oracle
                <input type="number" min="1" max={Number.MAX_SAFE_INTEGER} step="1" required
                  value={usuario} onChange={(e) => setUsuario(e.target.value)} />
              </label>
              <div className="campo-gamehub">
                <label htmlFor="checkout-medio">Medio de pago</label>
                <SelectorMedioPago id="checkout-medio" value={medio} onChange={setMedio} />
              </div>
            </div>
            <label className="casilla-gamehub">
              <input type="checkbox" checked={simular} onChange={(e) => setSimular(e.target.checked)} />
              Simular rechazo del pago
            </label>
            <div className="titulo-panel">
              <strong>Total {formatearMoneda(total)}</strong>
              <button type="submit" className="boton-primario" disabled={carrito.length === 0 || ocupado}>
                {ocupado ? 'Procesando…' : 'Completar compra'}
              </button>
            </div>
          </fieldset>
          {error && <p role="alert" className="mensaje-error">{error}</p>}
        </form>
      </div>
      {resultado && <ResultadoCheckout resultado={resultado} />}
    </section>
  )
}
