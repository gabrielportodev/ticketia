export type CreateTicketResponse = {
  protocol: string
  access_key: string
  status: string
  created_at: string
}

export type TicketLookup = {
  reply: { message: string; sent_at: string } | null
}
