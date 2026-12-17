import { useEffect, useState, type ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { configure, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { createFixtureWorkspace } from '../test/workspace-fixtures'
import { VigilRoutes } from './Routes'
import { SessionProvider, useSession } from './session'
import type { WorkspaceData } from './models'

vi.setConfig({ testTimeout: 25000 })
configure({ asyncUtilTimeout: 5000 })

const credentials = { email: 'operator@example.test', password: 'sample-password' }
const token = { accessToken: 'test-only-token', tokenType: 'Bearer', expiresIn: 900 }
const request = vi.fn<typeof fetch>()

function WithSession({ children }: { children: ReactNode }) {
  const { signIn, signedIn } = useSession()
  const [starting, setStarting] = useState(true)
  useEffect(() => {
    void signIn(credentials).finally(() => setStarting(false))
  }, [signIn])
  return !starting || signedIn ? children : null
}

function start(
  path: string,
  source: WorkspaceData | undefined = createFixtureWorkspace(),
  signedIn = true,
  staleTime = 0,
) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime } } })
  const view = render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <SessionProvider>
          {signedIn ? (
            <WithSession>
              <VigilRoutes source={source} />
            </WithSession>
          ) : (
            <VigilRoutes source={source} />
          )}
        </SessionProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  )
  return { view, user: userEvent.setup() }
}
beforeAll(async () => {
  // Load the lazy chart module before timing user interactions in jsdom.
  await import('./Reporting')
}, 60000)

beforeEach(() => {
  localStorage.clear()
  window.scrollTo = vi.fn()
  request.mockReset()
  request.mockImplementation(async (input) => {
    if (String(input).endsWith('/auth/login')) return Response.json(token)
    if (String(input).endsWith('/auth/register'))
      return Response.json({ id: 'test-user', email: 'preview@example.test' }, { status: 201 })
    return Response.json({}, { status: 500 })
  })
  vi.stubGlobal('fetch', request)
})

afterEach(() => vi.unstubAllGlobals())

describe('authenticated workspace', () => {
  it('reuses a fresh dashboard response when navigating to account analytics', async () => {
    const source = createFixtureWorkspace()
    const dashboard = vi.fn(source.dashboard)
    const analytics = vi.fn(source.analytics)
    const { user } = start('/overview', { ...source, dashboard, analytics }, true, Infinity)
    await screen.findByRole('region', { name: 'Response time' })
    await user.click(screen.getByRole('link', { name: 'Analytics' }))
    await screen.findByRole('region', { name: 'Latency distribution' })

    expect(dashboard).toHaveBeenCalledTimes(1)
    expect(analytics).not.toHaveBeenCalled()
  })

  it('opens overview, monitor detail and check history using fixture data', async () => {
    const { user } = start('/')
    expect(await screen.findByRole('heading', { name: 'Overview' }, { timeout: 8000 })).toBeVisible()
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeVisible()
    await user.click(await screen.findByRole('link', { name: 'API Gateway' }))
    expect(await screen.findByRole('heading', { name: 'API Gateway' }, { timeout: 5000 })).toBeVisible()
    expect(await screen.findByRole('table', { name: 'Check history' })).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Last 24 hours' }))
    await user.click(screen.getByRole('menuitemcheckbox', { name: '7 days' }))
    expect(screen.getByRole('button', { name: 'Last 7 days' })).toBeVisible()
  })

  it('searches, filters and paginates monitor results', async () => {
    const { user } = start('/monitors')
    await user.click(await screen.findByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('link', { name: 'Search Service' })).toBeVisible()
    await user.type(screen.getByRole('searchbox', { name: 'Search monitors' }), 'billing')
    expect(await screen.findByRole('link', { name: 'Billing API' })).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'All states' }))
    await user.click(screen.getByRole('menuitemcheckbox', { name: 'Paused' }))
    expect(await screen.findByText('No matching monitors')).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Clear filters' }))
    expect(await screen.findByRole('link', { name: 'API Gateway' })).toBeVisible()
  })

  it('validates, creates, edits, pauses and deletes only a preview monitor', async () => {
    const { user } = start('/monitors')
    await user.click(await screen.findByRole('button', { name: 'New monitor' }))
    const dialog = () => within(screen.getByRole('dialog'))
    await user.click(dialog().getByRole('button', { name: 'Create monitor' }))
    expect(dialog().getByText('Enter a name from 1 to 80 characters.')).toBeVisible()
    await user.type(dialog().getByLabelText('Monitor name'), 'Preview endpoint')
    await user.type(dialog().getByLabelText('Endpoint URL'), 'https://preview.example.test/health')
    await user.click(dialog().getByRole('button', { name: 'Create monitor' }))
    expect(await screen.findByText('Monitor added.')).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Actions for Preview endpoint' }))
    await user.click(screen.getByRole('menuitem', { name: 'Edit monitor' }))
    const name = dialog().getByLabelText('Monitor name')
    await user.clear(name)
    await user.type(name, 'Edited endpoint')
    await user.click(dialog().getByRole('button', { name: 'Save changes' }))
    expect(await screen.findByText('Monitor updated.')).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Actions for Edited endpoint' }))
    await user.click(screen.getByRole('menuitem', { name: 'Pause monitor' }))
    await user.click(dialog().getByRole('button', { name: 'Pause monitor' }))
    expect(await screen.findByText('Monitor paused.')).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Actions for Edited endpoint' }))
    await user.click(screen.getByRole('menuitem', { name: 'Delete monitor' }))
    await user.click(dialog().getByRole('button', { name: 'Delete monitor' }))
    expect(await screen.findByText('Monitor removed.')).toBeVisible()
    expect(screen.queryByRole('link', { name: 'Edited endpoint' })).toBeNull()
  })

  it('switches incident views and shows an analytics values table', async () => {
    const { user } = start('/incidents')
    expect(await screen.findByText('Ongoing')).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Resolved' }))
    const select = await screen.findByRole('combobox', { name: 'Monitor' })
    await user.selectOptions(select, within(select).getByRole('option', { name: 'Billing API' }))
    expect(await screen.findByText('Resolved', { selector: '.vg-status' })).toBeVisible()
    await user.selectOptions(select, within(select).getByRole('option', { name: 'Product Catalog' }))
    expect(await screen.findByText('Resolved', { selector: '.vg-status' })).toBeVisible()
    await user.click(screen.getByRole('link', { name: 'Analytics' }))
    const section = await screen.findByRole('region', { name: 'Response time' })
    await user.click(within(section).getByRole('button', { name: 'View values' }))
    expect(within(section).getByRole('table', { name: 'Hourly response times' })).toBeVisible()
  })

  it('validates account forms and sends a registration before signing in', async () => {
    const { user } = start('/login', undefined, false)
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(screen.getByText('Enter a valid email address.')).toBeVisible()
    await user.click(screen.getByRole('link', { name: 'Create an account' }))
    await user.type(screen.getByLabelText('Email address'), 'preview@example.test')
    await user.type(screen.getByLabelText('Password', { exact: true }), 'short')
    await user.click(screen.getByRole('button', { name: 'Create account' }))
    expect(screen.getByLabelText('Password', { exact: true })).toHaveAttribute('aria-invalid', 'true')
    await user.type(screen.getByLabelText('Password', { exact: true }), 'sample-passphrase')
    await user.click(screen.getByRole('button', { name: 'Show password' }))
    expect(screen.getByLabelText('Password', { exact: true })).toHaveAttribute('type', 'text')
    await user.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByText('Account created')).toBeVisible()
    expect(screen.getByLabelText('Email address')).toHaveValue('preview@example.test')
    await user.type(screen.getByLabelText('Password', { exact: true }), 'sample-passphrase')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { name: 'Overview' })).toBeVisible()
    expect(localStorage.getItem('accessToken')).toBeNull()
  })

  it('stores appearance and handles unknown routes', async () => {
    const { user } = start('/absent')
    expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeVisible()
    await user.click(screen.getByRole('link', { name: 'Settings' }))
    expect(await screen.findByText('operator@example.test')).toBeVisible()
    await user.click(
      within(screen.getByRole('region', { name: 'Appearance' })).getByRole('button', {
        name: 'dark theme',
      }),
    )
    expect(localStorage.getItem('vigil.appearance')).toBe('dark')
    expect(document.documentElement.dataset.theme).toBe('dark')
  })

  it('guards private routes, keeps invalid credentials on login and clears the session on sign out', async () => {
    request.mockResolvedValueOnce(Response.json({}, { status: 401 }))
    const { user } = start('/settings', undefined, false)
    expect(await screen.findByRole('heading', { name: 'Sign in to VIGIL' })).toBeVisible()
    await user.type(screen.getByLabelText('Email address'), credentials.email)
    await user.type(screen.getByLabelText('Password', { exact: true }), credentials.password)
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('Could not sign in')).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { name: 'Settings' })).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Sign out' }))
    expect(await screen.findByRole('heading', { name: 'Sign in to VIGIL' })).toBeVisible()
    expect(screen.queryByText('operator@example.test')).toBeNull()
  })

  it('shows loading, retry and an empty fallback for the monitor list', async () => {
    const source = createFixtureWorkspace()
    let reject: (reason: Error) => void = () => {}
    source.monitors = vi
      .fn()
      .mockReturnValueOnce(
        new Promise((_, fail) => {
          reject = fail
        }),
      )
      .mockResolvedValue({ items: [], nextCursor: null })
    const { user } = start('/monitors', source)
    expect(await screen.findByText('Loading data')).toBeInTheDocument()
    reject(new Error('Unreachable fixture'))
    await user.click(await screen.findByRole('button', { name: 'Retry' }))
    expect(await screen.findByText('No monitors yet')).toBeVisible()
  })
})
