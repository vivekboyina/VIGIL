import type {
  AccessToken,
  Analytics,
  AuthInput,
  Check,
  Dashboard,
  Incident,
  Monitor,
  MonitorInput,
  Page,
  Paging,
  Problem,
  TimeWindow,
  User,
  WorkspaceData,
} from './models'

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly problem?: Partial<Problem>,
    readonly retryAfter?: string,
  ) {
    super('VIGIL request failed')
  }
}

export function errorMessage(error: unknown) {
  if (!(error instanceof ApiError)) return 'The request could not be completed. Try again.'
  if (error.status === 0) return 'Could not reach VIGIL. Check your connection and try again.'
  if (error.status === 401) return 'Check your email and password and try again.'
  if (error.status === 403) return 'Access to this request is restricted.'
  if (error.status === 404) return 'This resource is unavailable.'
  if (error.status === 409) return 'An account with this email already exists.'
  if (error.status === 429) {
    const seconds = Number(error.retryAfter)
    return seconds > 0
      ? 'Too many attempts. Try again in ' + seconds + ' seconds.'
      : 'Too many attempts. Try again shortly.'
  }
  if (error.status >= 500) return 'VIGIL is temporarily unavailable. Try again shortly.'
  return 'Review the entered values and try again.'
}

export type Session = { token: string; expiresAt: number }

function apiOrigin(value: string | undefined) {
  if (!value) return ''
  const url = new URL(value)
  const loopback = ['localhost', '127.0.0.1', '[::1]'].includes(url.hostname)
  if (value !== url.origin || (url.protocol !== 'https:' && !(url.protocol === 'http:' && loopback)))
    throw new Error('VITE_API_ORIGIN must be an HTTPS origin or a loopback HTTP origin')
  return url.origin
}

type RequestOptions = {
  method?: 'POST' | 'PATCH' | 'PUT' | 'DELETE'
  body?: AuthInput | MonitorInput
  public?: boolean
  signal?: AbortSignal
}

function params(values: Paging | TimeWindow | (Paging & TimeWindow)) {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(values)) {
    if (value !== undefined) query.set(key, String(value))
  }
  return '?' + query.toString()
}

// Walk a bounded number of real pages when the API has no filter. The cursor is
// always issued by the server, and a short result page can still have a next page.
async function filtered<T>(
  paging: Paging,
  read: (page: Paging) => Promise<Page<T>>,
  matches: (item: T) => boolean,
): Promise<Page<T>> {
  const items: T[] = []
  let cursor = paging.cursor
  for (let i = 0; i < 10 && items.length < paging.limit; i++) {
    const batch = await read({ limit: paging.limit - items.length, cursor })
    items.push(...batch.items.filter(matches))
    if (!batch.nextCursor) return { items, nextCursor: null }
    cursor = batch.nextCursor
  }
  return { items, nextCursor: cursor ?? null }
}

export function createApi(getSession: () => Session | null, expire: (session: Session) => void) {
  const base = apiOrigin(import.meta.env.VITE_API_ORIGIN)
  async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
    const session = options.public ? null : getSession()
    if (!options.public && (!session || Date.now() >= session.expiresAt)) {
      if (session) expire(session)
      throw new ApiError(401)
    }
    const headers = new Headers({ Accept: 'application/json, application/problem+json' })
    if (options.body) headers.set('Content-Type', 'application/json')
    if (session) headers.set('Authorization', 'Bearer ' + session.token)
    const deadline = AbortSignal.timeout(15000)
    const signal = options.signal ? AbortSignal.any([options.signal, deadline]) : deadline
    try {
      const reply = await fetch(base + '/api/v1' + path, {
        method: options.method ?? 'GET',
        credentials: 'omit',
        redirect: 'error',
        cache: 'no-store',
        headers,
        signal,
        body: options.body === undefined ? undefined : JSON.stringify(options.body),
      })
      if (!reply.ok) {
        if (reply.status === 401 && session) expire(session)
        const problem = reply.headers.get('content-type')?.includes('application/problem+json')
          ? ((await reply.json().catch(() => undefined)) as Partial<Problem> | undefined)
          : undefined
        throw new ApiError(reply.status, problem, reply.headers.get('Retry-After') ?? undefined)
      }
      if (reply.status === 204) return undefined as T
      if (!reply.headers.get('content-type')?.includes('application/json')) throw new ApiError(502)
      return (await reply.json()) as T
    } catch (error) {
      if (options.signal?.aborted || error instanceof ApiError) throw error
      throw new ApiError(0)
    }
  }
  const monitorPath = (id: string) => '/monitors/' + encodeURIComponent(id)
  const list = (page: Paging, signal?: AbortSignal) =>
    request<Page<Monitor>>('/monitors' + params(page), { signal })
  const workspace: WorkspaceData = {
    now: () => new Date().toISOString(),
    profile: (signal) => request<User>('/me', { signal }),
    dashboard: (window, signal) => request<Dashboard>('/dashboard' + params(window), { signal }),
    monitors: (paging, search, state, signal) => {
      const term = search?.trim().toLowerCase()
      const read = (page: Paging) => list(page, signal)
      return term || state
        ? filtered(
            paging,
            read,
            (item) =>
              (!state || item.state === state) &&
              (!term || item.name.toLowerCase().includes(term) || item.url.toLowerCase().includes(term)),
          )
        : read(paging)
    },
    monitor: async (id, signal) => {
      try {
        return await request<Monitor>(monitorPath(id), { signal })
      } catch (error) {
        if (error instanceof ApiError && error.status === 404) return null
        throw error
      }
    },
    analytics: (window, id, signal) =>
      id
        ? request<Analytics>(monitorPath(id) + '/analytics' + params(window), { signal })
        : request<Dashboard>('/dashboard' + params(window), { signal }).then((value) => value.analytics),
    checks: (id, window, paging, signal) =>
      request<Page<Check>>(
        monitorPath(id) + '/checks' + params(paging.cursor ? paging : { ...paging, ...window }),
        { signal },
      ),
    incidents: (paging, state, id, signal) => {
      if (!id && state === 'active')
        return request<Page<Incident>>('/incidents/active' + params(paging), { signal })
      if (!id) throw new Error('Monitor history requires a selected monitor')
      const read = (page: Paging) =>
        request<Page<Incident>>(monitorPath(id) + '/incidents' + params(page), { signal })
      return state === 'all'
        ? read(paging)
        : filtered(paging, read, (incident) =>
            state === 'active' ? !incident.recoveredAt : !!incident.recoveredAt,
          )
    },
    saveMonitor: (input, id) =>
      request<Monitor>(id ? monitorPath(id) : '/monitors', {
        method: id ? 'PATCH' : 'POST',
        body: input,
      }),
    enableMonitor: (id, enabled) =>
      request<Monitor>(monitorPath(id) + (enabled ? '/resume' : '/pause'), { method: 'PUT' }),
    removeMonitor: (id) => request<void>(monitorPath(id), { method: 'DELETE' }),
  }
  return {
    workspace,
    register: (input: AuthInput) =>
      request<User>('/auth/register', { public: true, method: 'POST', body: input }),
    login: (input: AuthInput) =>
      request<AccessToken>('/auth/login', { public: true, method: 'POST', body: input }),
  }
}
