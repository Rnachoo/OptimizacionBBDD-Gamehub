import logo from '../assets/logo.png'

export default function Cabecera({ vistas, vistaActiva }) {
  return (
    <header className="encabezado">
      <div className="contenedor">
        <div className="marca-grupo">
          <img src={logo} alt="GameHub Store" className="logo-encabezado" />
        </div>
        <nav className="nav-principal" aria-label="Secciones del panel">
          <ul>
            {vistas.map((vista) => (
              <li key={vista.id}>
                <a
                  href={'#' + vista.id}
                  aria-current={vista.id === vistaActiva ? 'page' : undefined}
                >
                  {vista.titulo}
                </a>
              </li>
            ))}
          </ul>
        </nav>
      </div>
    </header>
  )
}