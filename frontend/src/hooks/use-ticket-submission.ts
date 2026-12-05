import { useState } from 'react'
import { getTicketError, createTicket } from '@/lib/api/tickets'
import type { CreateTicketResponse } from '@/types/ticket'
import { createTicketSchema } from '@/schemas/ticket'

export function useTicketSubmission() {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const [receipt, setReceipt] = useState<CreateTicketResponse | null>(null)

  async function submit(message: string) {
    if (pending) return

    const validation = createTicketSchema.safeParse({ message })
    if (!validation.success) {
      setError(validation.error.issues[0]?.message ?? 'Confira a mensagem e tente novamente.')
      return
    }

    setPending(true)
    setError('')

    try {
      setReceipt(await createTicket(validation.data.message))
    } catch (submissionError) {
      setError(getTicketError(submissionError))
    } finally {
      setPending(false)
    }
  }

  function clearError() {
    setError('')
  }

  function reset() {
    setReceipt(null)
    clearError()
  }

  return { pending, error, receipt, submit, clearError, reset }
}
