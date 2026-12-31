'use client'

import { useState, useTransition, type FormEvent } from 'react'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { FormError } from '@/components/ui/form-error'
import { Input } from '@/components/ui/input'
import type { ApiResponse } from '@/types/api'
import type { TicketLookup } from '@/types/ticket'

/** Looks up a reply without storing the credential in the URL or persistent browser storage. */
export function TicketLookupForm() {
  const [result, setResult] = useState<TicketLookup | null>(null)
  const [error, setError] = useState('')
  const [pending, startTransition] = useTransition()

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (pending) return

    const fields = new FormData(event.currentTarget)
    clearResult()
    startTransition(() => lookup(fields))
  }

  async function lookup(fields: FormData) {
    try {
      const response = await fetch('/api/tickets/lookup', {
        method: 'POST',
        cache: 'no-store',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          protocol: String(fields.get('protocol')).trim(),
          access_key: String(fields.get('access_key')).trim()
        })
      })

      if (response.status === 400 || response.status === 404) {
        setError('Confira o protocolo e a chave de consulta.')
        return
      }
      if (response.status === 429) {
        setError('Muitas consultas em pouco tempo. Aguarde um minuto e tente novamente.')
        return
      }

      const payload: ApiResponse<TicketLookup> = await response.json()
      if (!response.ok || !payload.success || !payload.data) throw new Error('Unconfirmed lookup')

      setResult(payload.data)
    } catch {
      setError('Não foi possível consultar o atendimento. Tente novamente.')
    }
  }

  function clearResult() {
    setResult(null)
    setError('')
  }

  return (
    <Card>
      <form method='post' className='space-y-4' onSubmit={submit} onChange={clearResult} aria-busy={pending}>
        <fieldset className='space-y-4' disabled={pending}>
          <label className='block space-y-2 text-sm font-semibold'>
            <span>Protocolo</span>
            <Input name='protocol' autoComplete='off' spellCheck={false} required maxLength={64} className='h-11' />
          </label>
          <label className='block space-y-2 text-sm font-semibold'>
            <span>Chave de consulta</span>
            <Input name='access_key' type='password' autoComplete='off' required maxLength={64} className='h-11' />
          </label>
          <Button type='submit' className='h-11'>
            {pending ? 'Consultando…' : 'Consultar resposta'}
          </Button>
        </fieldset>
        <FormError id='lookup-error' message={error} />
      </form>
      <div role='status'>
        {result && (
          <section className='mt-5 space-y-2 border-t border-border pt-4'>
            <h2 className='font-semibold'>Resposta da equipe</h2>
            {result.reply ? (
              <p className='leading-relaxed wrap-anywhere whitespace-pre-wrap'>{result.reply.message}</p>
            ) : (
              <p className='text-sm text-muted-foreground'>
                {result.closed
                  ? 'Seu atendimento foi encerrado sem uma resposta pelo portal.'
                  : 'Seu atendimento ainda não recebeu uma resposta.'}
              </p>
            )}
          </section>
        )}
      </div>
    </Card>
  )
}
