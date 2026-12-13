import { MEDIOS_PAGO } from '../catalogo/medios-pago'

export default function SelectorMedioPago({ id, value, onChange, disabled }) {
  return (
    <select id={id} value={value} onChange={(evento) => onChange(evento.target.value)} disabled={disabled} required>
      <option value="">Selecciona un medio</option>
      {MEDIOS_PAGO.map(({ codigo, nombre }) => <option key={codigo} value={codigo}>{nombre}</option>)}
    </select>
  )
}
