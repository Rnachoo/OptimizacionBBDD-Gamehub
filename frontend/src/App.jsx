import { useState } from 'react'
import Cabecera from './components/Cabecera'
import PieDePagina from './components/PieDePagina'
import Envios from './pages/Envios'
import Inventario from './pages/Inventario'

// Vistas del panel. Para agregar otra pestaña basta con sumarla a esta lista.
const VISTAS = [
  { id: 'inventario', titulo: 'Inventario', Pagina: Inventario },
  { id: 'envios', titulo: 'Envíos', Pagina: Envios }
]

function App() {
  const [vistaActiva, setVistaActiva] = useState(VISTAS[0].id)
  const { Pagina } = VISTAS.find((vista) => vista.id === vistaActiva)

  return (
    <>
      <Cabecera vistas={VISTAS} vistaActiva={vistaActiva} onCambiarVista={setVistaActiva} />
      <main>
        <Pagina />
      </main>
      <PieDePagina />
    </>
  )
}

export default App