import { Card } from '@/components/ui/card'
import { departmentLabel, type TicketOverview } from './ticket-data'

const countFormat = new Intl.NumberFormat('pt-BR')

export function StaffTicketOverview({ overview }: { overview: TicketOverview }) {
  const metrics = [
    { label: 'Recebidos hoje', total: overview.received_today },
    { label: 'Triados automaticamente', total: overview.automatically_classified },
    { label: 'Pendentes de revisão', total: overview.pending_review }
  ]
  const total = overview.by_department.reduce((sum, entry) => sum + entry.total, 0)

  return (
    <Card className='p-4 tablet:p-5'>
      <section aria-labelledby='ticket-overview-title' className='grid gap-5 xl:grid-cols-[3fr_2fr]'>
        <div>
          <h2 id='ticket-overview-title' className='text-base font-semibold'>
            Resumo dos atendimentos
          </h2>
          <dl className='mt-3 grid gap-x-4 gap-y-2 tablet:grid-cols-3'>
            {metrics.map(({ label, total }) => (
              <div key={label} className='flex items-baseline justify-between gap-2 tablet:flex-col tablet:gap-1'>
                <dt className='text-sm text-muted-foreground'>{label}</dt>
                <dd className='text-2xl leading-tight font-semibold tabular-nums'>{countFormat.format(total)}</dd>
              </div>
            ))}
          </dl>
        </div>
        <div className='min-w-0 border-t border-border pt-4 xl:border-t-0 xl:border-l xl:pt-0 xl:pl-5'>
          <h3 className='text-sm font-semibold'>Distribuição por setor</h3>
          {total > 0 ? (
            <ul className='mt-3 grid gap-2'>
              {overview.by_department.map(entry => (
                <li
                  key={entry.department ?? 'unassigned'}
                  className='grid grid-cols-[minmax(0,7.5rem)_minmax(2rem,1fr)_auto] items-center gap-2 text-sm'
                >
                  <span className='text-muted-foreground'>{departmentLabel(entry.department)}</span>
                  <span aria-hidden className='h-1.5 overflow-hidden rounded-full bg-muted'>
                    <span
                      className='block h-full rounded-full bg-primary'
                      style={{ width: `${(entry.total / total) * 100}%` }}
                    />
                  </span>
                  <span className='min-w-6 text-right font-medium tabular-nums'>{countFormat.format(entry.total)}</span>
                </li>
              ))}
            </ul>
          ) : (
            <p className='mt-2 text-sm text-muted-foreground'>Nenhum atendimento neste recorte.</p>
          )}
        </div>
      </section>
    </Card>
  )
}
