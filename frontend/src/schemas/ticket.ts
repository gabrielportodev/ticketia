import { z } from 'zod'

export const maxMessageLength = 4000

export const createTicketSchema = z.object({
  message: z
    .string()
    .trim()
    .min(1, 'Escreva sua mensagem antes de enviar.')
    .max(maxMessageLength, 'Escreva uma mensagem de até 4.000 caracteres.')
})
