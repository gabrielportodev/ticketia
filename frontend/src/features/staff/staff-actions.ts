'use server'

import { redirect } from 'next/navigation'
import { queueHref, type QueueSelection } from './queue-navigation'
import { clearStaffSession, mutateStaff, saveStaffSession } from './staff-api'
import { isTicketProtocol } from './ticket-data'

const unavailable = 'Não foi possível conectar à API de atendimento. Tente novamente.'
const ticketUnavailable = 'Este atendimento não está mais disponível para você.'
const ticketClosed = 'Este atendimento já foi encerrado. Atualize a página para conferir.'

export async function signIn(_previous: string | null, formData: FormData) {
  const username = formData.get('username')
  const password = formData.get('password')
  if (typeof username !== 'string' || typeof password !== 'string' || !username || !password) {
    return 'Informe o usuário e a senha.'
  }

  try {
    const response = await mutateStaff('/login', {
      method: 'POST',
      body: new URLSearchParams({ username, password })
    })
    if (response.status === 401) return 'Usuário ou senha inválidos.'
    if (response.status === 429) return 'Muitas tentativas de entrada. Aguarde 15 minutos e tente novamente.'
    if (!response.ok || !(await saveStaffSession(response))) return unavailable
  } catch {
    return unavailable
  }

  redirect('/staff')
}

export async function signOut() {
  try {
    const response = await mutateStaff('/logout', { method: 'POST' })
    if (!response.ok && response.status !== 401) return 'Não foi possível sair. Tente novamente.'
    await clearStaffSession()
  } catch {
    return unavailable
  }

  redirect('/staff/login')
}

export async function routeTicket(
  protocol: string,
  filters: QueueSelection,
  _previous: string | null,
  formData: FormData
) {
  if (!isTicketProtocol(protocol)) return 'Atendimento não encontrado.'

  const response = await mutateStaff(`/tickets/${protocol}/routing`, {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ department: formData.get('department') })
  }).catch(() => null)

  if (!response) return unavailable
  if (response.status === 401 || response.status === 403) redirect('/staff/login')
  if (response.status === 404) return ticketUnavailable
  if (response.status === 400) return 'Informe um setor de destino válido.'
  if (response.status === 409) return ticketClosed
  if (!response.ok) return 'Não foi possível encaminhar o atendimento. Tente novamente.'

  redirect(queueHref(filters, { notice: 'updated' }))
}

export async function reprocessTicket(protocol: string, filters: QueueSelection) {
  if (!isTicketProtocol(protocol)) return 'Atendimento não encontrado.'

  const response = await mutateStaff(`/tickets/${protocol}/reprocess`, { method: 'POST' }).catch(() => null)

  if (!response) return unavailable
  if (response.status === 401) redirect('/staff/login')
  if (response.status === 403) return 'Você não tem permissão para reprocessar a triagem.'
  if (response.status === 404) return ticketUnavailable
  if (response.status === 409) return 'A triagem mudou. Atualize a página para ver o status e as ações disponíveis.'
  if (!response.ok) return 'Não foi possível reprocessar a triagem. Tente novamente.'

  redirect(queueHref(filters, { protocol, notice: 'reprocessed' }))
}

export async function closeTicket(protocol: string, filters: QueueSelection) {
  if (!isTicketProtocol(protocol)) return 'Atendimento não encontrado.'

  const response = await mutateStaff(`/tickets/${protocol}/close`, { method: 'POST' }).catch(() => null)

  if (!response) return unavailable
  if (response.status === 401 || response.status === 403) redirect('/staff/login')
  if (response.status === 404) return ticketUnavailable
  if (response.status === 409) return ticketClosed
  if (!response.ok) return 'Não foi possível encerrar o atendimento. Tente novamente.'

  redirect(queueHref(filters, { protocol, notice: 'closed' }))
}

/** Publishes the reviewed text through the authenticated staff API. */
export async function sendTicketReply(
  protocol: string,
  filters: QueueSelection,
  _previous: string | null,
  formData: FormData
) {
  if (!isTicketProtocol(protocol)) return 'Atendimento não encontrado.'

  const value = formData.get('message')
  const message = typeof value === 'string' ? value.trim() : ''
  if (!message || message.length > 4000) return 'Informe uma resposta de até 4.000 caracteres.'

  const response = await mutateStaff(`/tickets/${protocol}/reply`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ message })
  }).catch(() => null)

  if (!response) return unavailable
  if (response.status === 401 || response.status === 403) redirect('/staff/login')
  if (response.status === 404) return ticketUnavailable
  if (response.status === 409) return 'A resposta não pode mais ser enviada. Atualize o atendimento para conferir.'
  if (!response.ok) return 'Não foi possível enviar a resposta. Tente novamente.'

  redirect(queueHref(filters, { protocol, notice: 'replied' }))
}
