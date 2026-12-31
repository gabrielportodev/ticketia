import { createServer, type IncomingMessage } from 'node:http'
import type {
  Department,
  QueueMeta,
  TicketDetail,
  TicketOverview,
  TicketSummary
} from '../../src/features/staff/ticket-data'

export const staffApiUrl = 'http://127.0.0.1:4319'
const fixtureDepartments: (Department | null)[] = [null, 'FINANCE', 'ACCOUNT_ACCESS']

export const protocols = {
  reprocess: '10000000-0000-4000-8000-000000000001',
  manual: '10000000-0000-4000-8000-000000000002',
  pending: '10000000-0000-4000-8000-000000000003',
  finance: '10000000-0000-4000-8000-000000000004'
}

export async function startStaffApi() {
  const tickets = [
    ticket(protocols.reprocess, 'Preciso conferir uma cobrança.', { triage_failed: true }),
    ticket(protocols.manual, 'Não consigo acessar a conta.', { triage_failed: true }),
    ticket(protocols.pending, 'Aguardo atendimento.'),
    ticket(protocols.finance, 'Fui cobrado duas vezes.', {
      department: 'FINANCE',
      status: 'ENCAMINHADO',
      subject: 'Cobrança duplicada'
    })
  ]

  const server = createServer(async (request, response) => {
    const { pathname, searchParams } = new URL(request.url ?? '/', staffApiUrl)
    const { method } = request
    const authenticated = request.headers.cookie === 'JSESSIONID=reviewer-session'
    const csrf = request.headers['x-csrf-token'] === 'reviewer-csrf'
    const send = (status: number, data?: unknown, meta?: QueueMeta) => {
      response.statusCode = status
      if (data === undefined) return response.end()
      response.setHeader('Content-Type', 'application/json')
      return response.end(JSON.stringify({ data, meta }))
    }

    if (pathname === '/staff/csrf') {
      if (!authenticated) response.setHeader('Set-Cookie', 'JSESSIONID=login-session; Path=/; HttpOnly')
      return send(200, { header: 'X-CSRF-TOKEN', token: 'reviewer-csrf' })
    }
    if (pathname === '/staff/login' && method === 'POST') {
      if (!csrf || request.headers.cookie !== 'JSESSIONID=login-session') return send(403)
      const credentials = new URLSearchParams(await readBody(request))
      if (credentials.get('username') === 'blocked') return send(429)
      if (credentials.get('username') !== 'reviewer' || credentials.get('password') !== 'reviewer-test')
        return send(401)
      response.setHeader('Set-Cookie', 'JSESSIONID=reviewer-session; Path=/; HttpOnly')
      return send(204)
    }
    if (!authenticated) return send(401)
    if (pathname === '/staff/session') return send(200, { username: 'reviewer', department: null, reviewer: true })

    const department = searchParams.get('department')
    const scoped = tickets.map(entry => entry.ticket).filter(entry => !department || department === entry.department)
    if (pathname === '/staff/tickets/overview') {
      return send(200, {
        received_today: scoped.length,
        automatically_classified: scoped.filter(entry => entry.protocol === protocols.finance).length,
        pending_review: 0,
        by_department: fixtureDepartments.flatMap(department => {
          const total = scoped.filter(entry => entry.department === department).length
          return total ? [{ department, total }] : []
        })
      } satisfies TicketOverview)
    }
    if (pathname === '/staff/tickets') {
      const failed = searchParams.get('triage_failed')
      const closed = searchParams.get('status') === 'CLOSED'
      const summaries = scoped.filter(
        entry =>
          (failed === null || String(entry.triage_failed) === failed) && (!closed || entry.status === 'ENCERRADO')
      )
      return send(200, summaries, { current_page: 1, last_page: 1, total: summaries.length })
    }

    const [, , , protocol, action] = pathname.split('/')
    const detail = tickets.find(entry => entry.ticket.protocol === protocol)
    if (!detail) return send(404)
    if (!action && method === 'GET') return send(200, detail)
    if (!csrf) return send(403)
    if (action === 'reprocess' && method === 'POST' && detail.can_reprocess) {
      detail.ticket.triage_failed = false
      detail.can_reprocess = false
      return send(202)
    }
    if (action === 'routing' && method === 'PATCH') {
      const { department } = JSON.parse(await readBody(request)) as { department: Department }
      detail.history.unshift({
        changed_by: 'reviewer',
        changed_at: detail.ticket.created_at,
        previous_department: detail.ticket.department,
        new_department: department
      })
      Object.assign(detail.ticket, { department, status: 'ENCAMINHADO', triage_failed: false })
      detail.can_reprocess = false
      return send(204)
    }
    if ((action === 'reply' || action === 'close') && method === 'POST' && !detail.closure) {
      const closedAt = detail.ticket.created_at
      if (action === 'reply') {
        const { message } = JSON.parse(await readBody(request)) as { message: string }
        detail.reply = { message, sent_by: 'reviewer', sent_at: closedAt }
      }
      detail.closure = { closed_by: 'reviewer', closed_at: closedAt }
      Object.assign(detail.ticket, { status: 'ENCERRADO', triage_failed: false })
      Object.assign(detail, { can_reply: false, can_reprocess: false })
      return send(action === 'reply' ? 201 : 204)
    }
    return send(409)
  })

  const { hostname, port } = new URL(staffApiUrl)
  await new Promise<void>((resolve, reject) => {
    server.once('error', reject)
    server.listen(Number(port), hostname, resolve)
  })
  return server
}

function ticket(protocol: string, originalMessage: string, overrides: Partial<TicketSummary> = {}): TicketDetail {
  const summary: TicketSummary = {
    protocol,
    status: 'PENDENTE_TRIAGEM',
    department: null,
    created_at: '2026-11-28T14:00:00Z',
    subject: null,
    priority: null,
    triage_failed: false,
    ...overrides
  }
  return {
    ticket: summary,
    original_message: originalMessage,
    can_reprocess: summary.triage_failed,
    can_reply: true,
    reply: null,
    closure: null,
    classification: null,
    history: []
  }
}

async function readBody(request: IncomingMessage) {
  let body = ''
  request.setEncoding('utf8')
  for await (const chunk of request) body += chunk
  return body
}
