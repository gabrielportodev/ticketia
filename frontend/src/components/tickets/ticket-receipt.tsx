import { useState, type Ref } from 'react'
import { Check, CircleCheck, Copy, Plus } from 'lucide-react'
import Link from 'next/link'
import type { CreateTicketResponse } from '@/types/ticket'
import { Button } from '@/components/ui/button'

type TicketReceiptProps = {
  receipt: CreateTicketResponse
  titleRef: Ref<HTMLHeadingElement>
  onNewTicket: () => void
}

export function TicketReceipt({ receipt, titleRef, onNewTicket }: TicketReceiptProps) {
  const [copyStatus, setCopyStatus] = useState<'copied' | 'failed' | null>(null)

  const { protocol, access_key: accessKey } = receipt

  /** Copies both values needed to retrieve the reply without putting either in a URL. */
  async function copyCredentials() {
    try {
      await navigator.clipboard.writeText(`Protocolo: ${protocol}\nChave de consulta: ${accessKey}`)
      setCopyStatus('copied')
    } catch {
      setCopyStatus('failed')
    }
  }

  return (
    <section>
      <h2 ref={titleRef} tabIndex={-1} className='flex items-center gap-2.5 text-xl font-semibold tracking-tight'>
        <CircleCheck aria-hidden className='size-5 shrink-0 text-primary' /> Atendimento recebido
      </h2>
      <p className='mt-2 text-sm leading-relaxed text-muted-foreground'>
        Sua solicitação foi registrada e segue para triagem.
      </p>
      <div className='my-4 rounded-lg bg-secondary p-4'>
        <p className='text-xs font-semibold text-muted-foreground'>Protocolo do atendimento</p>
        <strong className='mt-1 block font-mono text-sm wrap-anywhere text-secondary-foreground'>{protocol}</strong>
        <p className='mt-3 text-xs font-semibold text-muted-foreground'>Chave de consulta</p>
        <strong className='mt-1 block font-mono text-sm wrap-anywhere text-secondary-foreground'>{accessKey}</strong>
      </div>
      <p className='mb-4 text-sm text-muted-foreground'>
        Guarde os dois dados para consultar a resposta. A chave só é exibida agora.
      </p>
      <div className='flex flex-wrap gap-2'>
        <Button className='h-11 px-4' onClick={copyCredentials}>
          {copyStatus === 'copied' ? <Check aria-hidden /> : <Copy aria-hidden />} Copiar dados de consulta
        </Button>
        <Button asChild className='h-11 px-4' variant='outline'>
          <Link href='/track'>Consultar atendimento</Link>
        </Button>
        <Button className='h-11 px-4' variant='ghost' onClick={onNewTicket}>
          <Plus aria-hidden /> Novo atendimento
        </Button>
      </div>
      <p role='status' className='text-sm text-muted-foreground not-empty:mt-3'>
        {copyStatus === 'copied' && 'Protocolo e chave copiados.'}
        {copyStatus === 'failed' && 'Selecione e copie o protocolo e a chave acima.'}
      </p>
    </section>
  )
}
