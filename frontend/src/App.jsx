import { useEffect, useState } from 'react'
import Cabecera from './components/Cabecera'
import PieDePagina from './components/PieDePagina'
import Checkout from './pages/Checkout'
import Envios from './pages/Envios'
import Inventario from './pages/Inventario'
import Ordenes from './pages/Ordenes'
import Pagos from './pages/Pagos'
import './styles/gestion.css'

const vistas = {
  inventario: { titulo: 'Inventario', Pantalla: Inventario },
  checkout: { titulo: 'Checkout', Pantalla: Checkout },
  ordenes: { titulo: 'Órdenes', Pantalla: Ordenes },
  pagos: { titulo: 'Pagos', Pantalla: Pagos },
  envios: { titulo: 'Envíos', Pantalla: Envios }
}

function vistaActual() {
  const destino = window.location.hash.slice(1)
  return Object.hasOwn(vistas, destino) ? destino : 'inventario'
}

function App() {
  const [vista, setVista] = useState(vistaActual)
  const [salida, setSalida] = useState(null)
  const { Pantalla } = vistas[vista]

  useEffect(() => {
    const actualizarVista = () => setVista(vistaActual())
    window.addEventListener('hashchange', actualizarVista)
    return () => window.removeEventListener('hashchange', actualizarVista)
  }, [])

  function mostrarSalida(texto) {
    if (typeof texto === 'string') {
      setSalida(texto)
    }
  }

  return (
    <>
      <Cabecera vistas={Object.entries(vistas).map(([id, { titulo }]) => ({ id, titulo }))} vistaActiva={vista} />
      <main>
        <Pantalla mostrarSalida={mostrarSalida} />
        {salida !== null && (
          <section className="contenedor vista-gamehub" aria-labelledby="titulo-plsql">
            <div className="panel-gamehub">
              <h2 id="titulo-plsql">Consola PL/SQL</h2>
              {salida ? <pre className="salida-plsql">{salida}</pre> : <p>El procedimiento no emitió líneas.</p>}
            </div>
          </section>
        )}
      </main>
      <PieDePagina />
    </>
  )
}

export default App
