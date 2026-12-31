import axios from 'axios'
import type { ApiResponse } from '@/types/api'
import type { CreateTicketResponse } from '@/types/ticket'

const ticketErrorMessages = {
  invalidRequest: 'Confira a mensagem e tente novamente.',
  default: 'Não foi possível confirmar o envio. Sua mensagem continua aqui.'
}

export async function createTicket(message: string): Promise<CreateTicketResponse> {
  const { data, status } = await axios.post<ApiResponse<CreateTicketResponse>>('/api/tickets', { message })

  const receipt = data?.data

  if (
    status !== 201 ||
    data?.success !== true ||
    typeof receipt?.protocol !== 'string' ||
    !receipt.protocol.trim() ||
    typeof receipt.access_key !== 'string' ||
    !receipt.access_key.trim()
  ) {
    throw new Error('Unconfirmed ticket')
  }

  return receipt
}

export function getTicketError(error: unknown): string {
  if (!axios.isAxiosError<{ message?: unknown }>(error)) {
    return ticketErrorMessages.default
  }

  if (![400, 413, 429].includes(error.response?.status ?? 0)) {
    return ticketErrorMessages.default
  }

  const responseMessage = error.response?.data?.message
  return typeof responseMessage === 'string' && responseMessage.trim()
    ? responseMessage
    : ticketErrorMessages.invalidRequest
}
