import { proxyPublicTicketRequest } from '@/lib/api/public-ticket-proxy'

export async function POST(request: Request) {
  return proxyPublicTicketRequest(request, '/tickets/lookup')
}
