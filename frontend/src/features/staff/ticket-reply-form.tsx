'use client'

import { useActionState, useEffect, useRef, useState } from 'react'
import { Button } from '@/components/ui/button'
import { FormError } from '@/components/ui/form-error'
import { Textarea } from '@/components/ui/textarea'
import type { QueueSelection } from './queue-navigation'
import { sendTicketReply } from './staff-actions'

/** Keeps the draft local until the attendant explicitly confirms the reviewed text. */
export function TicketReplyForm({ protocol, filters }: { protocol: string; filters: QueueSelection }) {
  const [draft, setDraft] = useState('')
  const [reviewing, setReviewing] = useState(false)
  const message = draft.trim()
  const reviewTitle = useRef<HTMLHeadingElement>(null)
  const editor = useRef<HTMLTextAreaElement>(null)
  const [error, action, pending] = useActionState(sendTicketReply.bind(null, protocol, filters), null)

  useEffect(() => {
    if (reviewing) reviewTitle.current?.focus()
  }, [reviewing])

  function editDraft() {
    setReviewing(false)
    requestAnimationFrame(() => editor.current?.focus())
  }

  if (reviewing) {
    return (
      <form action={action} className='space-y-4' aria-busy={pending}>
        <h3 ref={reviewTitle} tabIndex={-1} className='font-semibold'>
          Revise antes de enviar
        </h3>
        <p className='rounded-lg bg-muted p-4 text-sm leading-relaxed wrap-anywhere whitespace-pre-wrap'>{message}</p>
        <p className='text-sm text-muted-foreground'>
          Após o envio, o cliente poderá ler a resposta no portal e o atendimento será encerrado. O texto enviado não
          poderá ser editado.
        </p>
        <input type='hidden' name='message' value={message} />
        <FormError id='reply-error' message={error} />
        <div className='flex flex-wrap gap-2'>
          <Button type='submit' className='h-11' disabled={pending}>
            {pending ? 'Enviando…' : 'Enviar resposta'}
          </Button>
          <Button type='button' variant='outline' className='h-11' onClick={editDraft} disabled={pending}>
            Editar resposta
          </Button>
        </div>
      </form>
    )
  }

  return (
    <form
      className='space-y-3'
      onSubmit={event => {
        event.preventDefault()
        if (message) setReviewing(true)
      }}
    >
      <label className='block space-y-2 text-sm font-semibold'>
        <span>Texto da resposta</span>
        <Textarea
          ref={editor}
          className='min-h-28'
          required
          maxLength={4000}
          value={draft}
          onChange={event => setDraft(event.target.value)}
        />
      </label>
      <Button type='submit' className='h-11' disabled={!message}>
        Revisar resposta
      </Button>
    </form>
  )
}
