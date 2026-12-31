import { departments, statuses } from './ticket-data'

export type QueueParams = Record<string, string | string[] | undefined>
export type QueueSelection = ReturnType<typeof queueFilters>

export function queueFilters(params: QueueParams, reviewer = true) {
  const status = filterValue(params.status, statuses)
  return {
    department: reviewer ? filterValue(params.department, departments) : '',
    status: !reviewer && status === 'TRIAGE_FAILED' ? '' : status,
    page: typeof params.page === 'string' && /^[1-9]\d{0,7}$/.test(params.page) ? params.page : '1'
  }
}

export function queueHref(
  filters: QueueSelection,
  { protocol, notice }: { protocol?: string; notice?: 'updated' | 'reprocessed' | 'replied' | 'closed' } = {}
) {
  const pathname = protocol ? `/staff/${protocol}` : '/staff'
  const query = new URLSearchParams()
  if (filters.department) query.set('department', filters.department)
  if (filters.status) query.set('status', filters.status)
  if (filters.page !== '1') query.set('page', filters.page)
  if (notice) query.set(notice, '1')
  const search = query.toString()
  return search ? `${pathname}?${search}` : pathname
}

export function queueApiSearch(filters: QueueSelection) {
  const search = new URLSearchParams(filters)
  if (filters.status === 'TRIAGE_FAILED' || filters.status === 'PENDING_TRIAGE') {
    search.set('status', 'PENDING_TRIAGE')
    search.set('triage_failed', String(filters.status === 'TRIAGE_FAILED'))
  }
  return search
}

function filterValue(value: string | string[] | undefined, options: Record<string, string>) {
  return typeof value === 'string' && Object.hasOwn(options, value) ? value : ''
}
