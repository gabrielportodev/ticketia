import { clientAddressHeaders, fetchBackend } from '@/lib/api/backend'

const maxBodyBytes = 32 * 1024

/** Forwards public JSON without caching credentials or customer replies. */
export async function proxyPublicTicketRequest(request: Request, path: string) {
  try {
    const body = await readBody(request)
    if (body === null) {
      return Response.json(
        { success: false, message: 'A mensagem enviada é grande demais.' },
        { status: 413, headers: { 'Cache-Control': 'no-store' } }
      )
    }

    const response = await fetchBackend(path, {
      cache: 'no-store',
      method: 'POST',
      headers: {
        'Content-Type': request.headers.get('Content-Type') ?? 'application/json',
        ...clientAddressHeaders(request.headers)
      },
      body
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

/** Reads the body, or returns null as soon as it exceeds the limit. */
async function readBody(request: Request) {
  if (!request.body) return ''

  const reader = request.body.getReader()
  const decoder = new TextDecoder()
  let body = ''
  let size = 0
  for (let chunk = await reader.read(); !chunk.done; chunk = await reader.read()) {
    size += chunk.value.byteLength
    if (size > maxBodyBytes) {
      await reader.cancel()
      return null
    }
    body += decoder.decode(chunk.value, { stream: true })
  }
  return body + decoder.decode()
}
