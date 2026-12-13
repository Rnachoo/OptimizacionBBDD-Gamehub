const moneda = new Intl.NumberFormat('es-CL', { style: 'currency', currency: 'CLP', maximumFractionDigits: 2 })

export const formatearMoneda = (monto) => monto == null ? '—' : moneda.format(monto)
