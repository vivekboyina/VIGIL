import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ApiError, createApi, errorMessage, type Session } from './api'
import type { Monitor } from './models'

const fetcher = vi.fn<typeof fetch>()
const active: Session = { token: 'local-test-token', expiresAt: Number.MAX_SAFE_INTEGER }
const stubMonitor = (id: string, name: string) =>
  ({ id, name, url: 'https://fixture.example.test/health', state: 'UP' }) as Monitor
beforeEach(() => {
  fetcher.mockReset()
  vi.stubGlobal('fetch', fetcher)
})
afterEach(() => vi.unstubAllGlobals())

it('keeps authentication out of storage and omits it from public requests', async () => {
  fetcher
    .mockResolvedValueOnce(Response.json({ accessToken: 'test', tokenType: 'Bearer', expiresIn: 300 }))
    .mockResolvedValueOnce(Response.json({ id: 'owner', email: 'operator@example.test' }))
  const api = createApi(() => active, vi.fn())
  await api.login({ email: 'operator@example.test', password: 'synthetic-test-password' })
  await api.workspace.profile()
  const request = fetcher.mock.calls[0]?.[1]
  const profile = fetcher.mock.calls[1]?.[1]
  expect(new Headers(request?.headers).has('Authorization')).toBe(false)
  expect(new Headers(profile?.headers).get('Authorization')).toBe('Bearer ' + active.token)
  expect(profile).toMatchObject({ credentials: 'omit', cache: 'no-store', redirect: 'error' })
})

it('filters server pages while preserving signed cursors', async () => {
  fetcher
    .mockResolvedValueOnce(
      Response.json({
        items: [stubMonitor('1', 'First'), stubMonitor('2', 'Target')],
        nextCursor: 'a+/=',
      }),
    )
    .mockResolvedValueOnce(
      Response.json({ items: [stubMonitor('3', 'Target two')], nextCursor: 'next' }),
    )
  const page = await createApi(() => active, vi.fn()).workspace.monitors({ limit: 2 }, 'Target', 'UP')
  expect(page.items.map((item) => item.id)).toEqual(['2', '3'])
  expect(page.nextCursor).toBe('next')
  expect(String(fetcher.mock.calls[1]?.[0])).toBe('/api/v1/monitors?limit=1&cursor=a%2B%2F%3D')
})

it('omits the window from cursor requests and uses the account dashboard for analytics', async () => {
  fetcher
    .mockResolvedValueOnce(Response.json({ items: [], nextCursor: null }))
    .mockResolvedValueOnce(Response.json({ analytics: { totalChecks: 15 } }))
  const api = createApi(() => active, vi.fn())
  const window = { from: '2026-12-11T00:00:00Z', to: '2026-12-12T00:00:00Z' }
  await api.workspace.checks('monitor', window, { limit: 8, cursor: 'signed' })
  expect(String(fetcher.mock.calls[0]?.[0])).toBe(
    '/api/v1/monitors/monitor/checks?limit=8&cursor=signed',
  )
  expect((await api.workspace.analytics(window)).totalChecks).toBe(15)
  expect(String(fetcher.mock.calls[1]?.[0])).toMatch(/^\/api\/v1\/dashboard\?from=/)
})

it('expires only the session attached to an unauthorized request', async () => {
  const expire = vi.fn()
  fetcher
    .mockResolvedValueOnce(Response.json({}, { status: 401 }))
    .mockResolvedValueOnce(Response.json({}, { status: 401 }))
  const api = createApi(() => active, expire)
  await expect(
    api.login({ email: 'operator@example.test', password: 'synthetic-test-password' }),
  ).rejects.toMatchObject({ status: 401 })
  expect(expire).not.toHaveBeenCalled()
  await expect(api.workspace.profile()).rejects.toMatchObject({ status: 401 })
  expect(expire).toHaveBeenCalledExactlyOnceWith(active)
})

it('handles network errors and retains backend validation fields', async () => {
  fetcher
    .mockRejectedValueOnce(new TypeError('transport failure'))
    .mockResolvedValueOnce(
      Response.json(
        { fieldErrors: { url: 'Enter a public URL.' } },
        { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
      ),
    )
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
  const api = createApi(() => active, vi.fn()).workspace
  await expect(api.profile()).rejects.toMatchObject({ status: 0 })
  expect(errorMessage(new ApiError(0))).toContain('Could not reach VIGIL')
  const input = {
    name: 'Endpoint',
    url: 'https://fixture.example.test',
    intervalSeconds: 60,
    expectedStatus: 204,
    alertsEnabled: true,
  }
  await expect(api.saveMonitor(input)).rejects.toMatchObject({
    status: 400,
    problem: { fieldErrors: { url: 'Enter a public URL.' } },
  })
  await expect(api.removeMonitor('monitor')).resolves.toBeUndefined()
})
