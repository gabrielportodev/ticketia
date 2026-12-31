export type CreateTicketResponse = {
  protocol: string
  access_key: string
  status: string
  created_at: string
}

export type TicketLookup = {
  closed: boolean
  reply: { message: string; sent_at: string } | null
}
