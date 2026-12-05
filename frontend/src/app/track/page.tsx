import Link from 'next/link'
import { PortalHeader } from '@/components/layout/portal-header'
import { TicketLookupForm } from '@/components/tickets/ticket-lookup-form'
import { Button } from '@/components/ui/button'

export const metadata = { title: 'Consultar atendimento | TicketIA' }

export default function TrackTicketPage() {
  return (
    <>
      <PortalHeader>
        <Button asChild variant='ghost'>
          <Link href='/'>Nova solicitação</Link>
        </Button>
      </PortalHeader>
      <main id='main-content' tabIndex={-1} className='mx-auto w-9/10 max-w-xl space-y-5 py-8 tablet:py-14'>
        <header>
          <h1 className='text-3xl font-bold tracking-tight'>Consultar atendimento</h1>
          <p className='mt-2 text-sm text-muted-foreground'>
            Informe o protocolo e a chave que você recebeu ao registrar a solicitação.
          </p>
        </header>
        <TicketLookupForm />
      </main>
    </>
  )
}
