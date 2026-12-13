import { useState } from 'react'

export default function useOperacion() {
  const [ocupado, setOcupado] = useState(false)
  const [error, setError] = useState('')

  async function ejecutar(accion) {
    setOcupado(true)
    setError('')
    try {
      await accion()
    } catch (fallo) {
      setError(fallo.message)
    } finally {
      setOcupado(false)
    }
  }

  return { ocupado, error, ejecutar }
}
