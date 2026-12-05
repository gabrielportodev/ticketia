import { fetchBackend } from '@/lib/api/backend'

/** Forwards public JSON without caching credentials or customer replies. */
export async function proxyPublicTicketRequest(request: Request, path: string) {
  try {
    const response = await fetchBackend(path, {
      cache: 'no-store',
      method: 'POST',
      headers: { 'Content-Type': request.headers.get('Content-Type') ?? 'application/json' },
      body: await request.text()
    })

    return new Response(response.body, {
      status: response.status,
      headers: {
        'Content-Type': response.headers.get('Content-Type') ?? 'application/json',
        'Cache-Control': 'no-store'
      }
    })
  } catch {
    return Response.json(
      { success: false, message: 'Não foi possível conectar à API de atendimento.' },
      { status: 502, headers: { 'Cache-Control': 'no-store' } }
    )
  }
}
