import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { readFile, rename, writeFile } from 'node:fs/promises'
import { join } from 'node:path'
import { setTimeout as delay } from 'node:timers/promises'
import axe from 'axe-core'
import { chromium } from 'playwright-core'

const { VIGIL_E2E_ORIGIN: origin, VIGIL_E2E_API: api, VIGIL_E2E_CONTROL: control,
  VIGIL_E2E_BROWSER: executablePath } = process.env
for (const url of [origin, api]) assert.equal(new URL(url).hostname, '127.0.0.1')
const browser = await chromium.launch({ executablePath, headless: true, args: ['--disable-gpu', '--no-first-run'] })
const browserIssues = []
const expectedFailures = []
const password = 'E2e-password-' + randomUUID()
const owner = 'owner@example.test'
const name = 'E2E endpoint'
let allowOutage = false
let allowExpiry = false
let dashboardRequests = 0
let scenarioCount = 0

function passed(scenario) {
  scenarioCount++
  console.log(`PASS ${scenario}`)
}

async function eventually(check, message, timeout = 90000) {
  const deadline = Date.now() + timeout
  while (Date.now() < deadline) {
    const value = await check()
    if (value) return value
    await delay(350)
  }
  assert.fail(message)
}

async function command(operation) {
  const id = randomUUID()
  const temporary = join(control, id + '.command')
  await writeFile(temporary, operation)
  await rename(temporary, join(control, id + '.request'))
  return eventually(async () => {
    try {
      return { value: JSON.parse(await readFile(join(control, id + '.response'), 'utf8')) }
    } catch (error) {
      if (error.code !== 'ENOENT') throw error
    }
  }, `Fixture operation timed out: ${operation}`, 185000).then(result => result.value)
}

function expectedStatus(method, path, status) {
  return (method === 'POST' && path === '/api/v1/auth/login' && status === 401)
    || (method === 'POST' && path === '/api/v1/monitors' && status === 400)
    || (allowExpiry && status === 401)
    || (allowOutage && [500, 502, 503].includes(status))
}

async function openPage(size, colorScheme) {
  const mobile = size.width < 500
  const context = await browser.newContext({ viewport: size, colorScheme, isMobile: mobile, hasTouch: mobile,
    serviceWorkers: 'block' })
  await context.route('**/*', route => {
    const target = new URL(route.request().url())
    if (target.origin === origin || target.origin === api) return route.fallback()
    browserIssues.push(`Unexpected network destination: ${target.origin}`)
    return route.abort()
  })
  const page = await context.newPage()
  page.setDefaultTimeout(75000)
  page.on('pageerror', error => browserIssues.push(error.message))
  page.on('console', message => {
    if (message.type() !== 'error') return
    if (/^Failed to load resource: the server responded with a status of (400|401|500|502|503)\b/.test(message.text())) return
    browserIssues.push(message.text())
  })
  page.on('requestfailed', request => {
    const reason = request.failure()?.errorText
    if (reason !== 'net::ERR_ABORTED') browserIssues.push(`Failed request ${new URL(request.url()).pathname}: ${reason}`)
  })
  page.on('request', request => {
    if (new URL(request.url()).pathname === '/api/v1/dashboard' && request.method() === 'GET') dashboardRequests++
  })
  page.on('response', response => {
    const path = new URL(response.url()).pathname
    const method = response.request().method()
    if (response.status() < 400) return
    const event = `${method} ${path} ${response.status()}`
    if (expectedStatus(method, path, response.status())) expectedFailures.push(event)
    else browserIssues.push(`Unexpected HTTP response ${event}`)
  })
  return page
}

const heading = (page, text) => page.getByRole('heading', { level: 1, name: text, exact: true }).waitFor()
const text = (page, value) => page.getByText(value, { exact: true })
const button = (page, value) => page.getByRole('button', { name: value, exact: true })
const link = (page, value) => page.getByRole('link', { name: value, exact: true })

async function range(page, label) {
  await button(page, 'Last 24 hours').click()
  await page.getByRole('menuitemcheckbox', { name: label, exact: true }).click()
  await button(page, 'Last ' + label).waitFor()
}

async function register(page, address) {
  await page.goto(origin + '/register')
  await page.getByLabel('Email address').fill(address)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await button(page, 'Create account').click()
  await text(page, 'Account created').waitFor()
}

async function login(page, address, value = password) {
  await page.getByLabel('Email address').fill(address)
  await page.getByLabel('Password', { exact: true }).fill(value)
  const response = page.waitForResponse(reply => reply.url().endsWith('/api/v1/auth/login') && reply.request().method() === 'POST')
  await button(page, 'Sign in').click()
  return response
}

function request(page, path, token, options = {}) {
  return page.request.fetch(api + '/api/v1' + path, { ...options,
    headers: { ...(token && { Authorization: `Bearer ${token}` }), ...options.headers } })
}

async function data(page, path, token) {
  const response = await request(page, path, token)
  assert.equal(response.status(), 200, path)
  return response.json()
}

async function audit(page, label, theme) {
  await page.waitForFunction(value => document.documentElement.dataset.theme === value, theme)
  await page.evaluate(() => document.fonts.ready)
  await page.waitForFunction(() => !document.querySelector('main [aria-busy="true"]'))
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), `Overflow in ${label}`)
  if (!await page.evaluate(() => 'axe' in window)) await page.addScriptTag({ content: axe.source })
  const violations = await page.evaluate(async () => (await window.axe.run(document, {
    runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa', 'wcag21aa'] },
  })).violations.map(item => [item.id, item.nodes.map(node => node.target)]))
  assert.deepEqual(violations, [], label)
  console.log(`Axe and overflow: ${label}`)
}

async function monitorAction(page, action) {
  await button(page, `Actions for ${name}`).click()
  await page.getByRole('menuitem', { name: action, exact: true }).click()
  await button(page.getByRole('dialog'), action).click()
}

async function assertMail() {
  return eventually(async () => {
    const { rows, messages } = await command('notifications')
    assert.ok(messages.length <= 2, 'Unexpected duplicate delivery')
    if (rows.join(',') !== 'OPENED|SENT|1|t,RECOVERED|SENT|1|t') return false
    assert.deepEqual(messages.map(message => message.subject), ['VIGIL | Monitor is down', 'VIGIL | Monitor recovered'])
    assert.equal(new Set(messages.map(message => message.messageId)).size, 2)
    for (const message of messages) {
      assert.equal(message.recipient, owner)
      assert.match(message.messageId, /^<vigil-[a-f0-9-]+@vigil\.invalid>$/)
      assert.ok(message.bodies['text/plain'].includes(name))
      assert.ok(message.bodies['text/html'].includes(name))
      assert.ok(Object.values(message.bodies).every(body => !body.includes('http://8.8.8.8')))
    }
    return true
  }, 'Opening and recovery notifications did not reach the local SMTP sink')
}

async function workflows() {
  const page = await openPage({ width: 1280, height: 900 }, 'light')
  await page.goto(origin + '/monitors')
  await heading(page, 'Sign in to VIGIL')
  assert.equal((await request(page, '/me')).status(), 401)
  await register(page, owner)
  assert.equal((await login(page, owner, 'wrong-password')).status(), 401)
  await text(page, 'Could not sign in').waitFor()

  let releaseDashboard
  const dashboardGate = new Promise(resolve => { releaseDashboard = resolve })
  await page.route('**/api/v1/dashboard*', async route => {
    await dashboardGate
    await route.fallback()
  }, { times: 1 })
  const signedIn = await login(page, owner)
  assert.equal(signedIn.status(), 200)
  const { accessToken } = await signedIn.json()
  await heading(page, 'Overview')
  await text(page, 'No monitors yet').waitFor()
  await text(page, 'Loading data').waitFor({ state: 'attached' })
  releaseDashboard()
  await page.getByRole('region', { name: 'Performance', exact: true }).waitFor()
  const beforeNavigation = dashboardRequests
  await link(page, 'Analytics').click()
  await heading(page, 'Analytics')
  await page.getByRole('region', { name: 'Response time', exact: true }).waitFor()
  assert.equal(dashboardRequests, beforeNavigation, 'Recent account dashboard data should be shared')
  await link(page, 'Overview').click()
  await heading(page, 'Overview')
  assert.equal((await data(page, '/me', accessToken)).email, owner)
  assert.deepEqual(await page.evaluate(() => Object.keys(localStorage)), [])
  const large = await request(page, '/monitors', accessToken, { method: 'POST', data: { name: 'a'.repeat(17000) } })
  assert.equal(large.status(), 413)
  assert.equal((await large.json()).code, 'PAYLOAD_TOO_LARGE')
  const preflight = (from) => request(page, '/monitors', null, { method: 'OPTIONS', headers: {
    Origin: from, 'Access-Control-Request-Method': 'PATCH', 'Access-Control-Request-Headers': 'authorization,content-type',
  } })
  assert.equal((await preflight(origin)).headers()['access-control-allow-origin'], origin)
  assert.equal((await preflight('https://untrusted.example.test')).status(), 403)
  assert.equal(await link(page, 'Design system').count(), 0)
  await audit(page, '1280px overview, light and empty', 'light')
  passed('Protected navigation, registration, login, JSON limit, loading, empty state and shared dashboard data')

  const create = button(page.locator('.biz-heading'), 'New monitor')
  await create.focus()
  await page.keyboard.press('Enter')
  let dialog = page.getByRole('dialog')
  await dialog.waitFor()
  await page.keyboard.press('Escape')
  await dialog.waitFor({ state: 'hidden' })
  await create.click()
  await dialog.getByLabel('Monitor name').fill(name)
  await dialog.getByLabel('Endpoint URL').fill('http://127.0.0.1/rejected')
  await dialog.getByLabel('Expected HTTP status').fill('204')
  await dialog.getByLabel('Interval (seconds)').fill('86400')
  await dialog.getByRole('checkbox', { name: 'Email alerts' }).check()
  await button(dialog, 'Create monitor').click()
  await text(dialog, 'Could not save monitor').waitFor()
  assert.equal(await dialog.getByLabel('Endpoint URL').getAttribute('aria-invalid'), 'true')
  await dialog.getByLabel('Endpoint URL').fill('http://8.8.8.8/down')
  const created = page.waitForResponse(response => response.url().endsWith('/api/v1/monitors') && response.status() === 201)
  await button(dialog, 'Create monitor').click()
  const { id } = await (await created).json()
  const resource = '/monitors/' + id
  await text(page, 'Monitor added.').waitFor()
  await eventually(async () => (await data(page, resource + '/checks', accessToken)).items.some(check => check.statusCode === 503),
    'The scheduled failing probe did not persist')
  const active = await data(page, '/incidents/active', accessToken)
  assert.equal(active.items[0].monitorId, id)
  const incidentId = active.items[0].id
  const dashboard = await data(page, '/dashboard', accessToken)
  assert.equal(dashboard.openIncidentCount, 1)
  await range(page, '7 days')
  const current = page.getByRole('region', { name: 'Current monitoring state' })
  for (const [label, count] of Object.entries({ Operational: dashboard.counts.up, Down: dashboard.counts.down,
    Paused: dashboard.counts.paused, Unknown: dashboard.counts.unknown, 'Open incidents': dashboard.openIncidentCount })) {
    await text(current, label).locator('..').locator('dd').filter({ hasText: new RegExp(`^${count}$`) }).waitFor()
  }
  await eventually(async () => (await command('notifications')).rows.includes('OPENED|SENT|1|t'), 'Opening email was not accepted')
  await link(page, 'Incidents').click()
  await heading(page, 'Incidents')
  await link(page, name).first().waitFor()
  await link(page, 'Monitors').click()
  await link(page, name).click()
  await button(page, 'Edit monitor').click()
  dialog = page.getByRole('dialog')
  await dialog.getByLabel('Endpoint URL').fill('http://8.8.8.8/up')
  await button(dialog, 'Save changes').click()
  await text(page, 'Monitor updated.').waitFor()
  await eventually(async () => (await data(page, resource + '/checks', accessToken)).items.some(check => check.statusCode === 204),
    'The scheduled recovery probe did not persist')
  const recovered = (await data(page, resource + '/incidents', accessToken)).items[0]
  assert.equal(recovered.id, incidentId)
  assert.ok(recovered.recoveredAt)
  assert.equal((await data(page, '/incidents/active', accessToken)).items.length, 0)
  await assertMail()
  passed('Keyboard dialog, form validation, create and edit, scheduled DOWN and UP, incident recovery, two SMTP messages')

  await page.reload()
  await heading(page, 'Sign in to VIGIL')
  const refreshed = await login(page, owner)
  assert.equal(refreshed.status(), 200)
  const token = (await refreshed.json()).accessToken
  await heading(page, name)
  await page.getByRole('table', { name: 'Check history' }).getByText('204', { exact: true }).first().waitFor()
  const first = await data(page, resource + '/checks?limit=1', token)
  const second = await data(page, resource + '/checks?limit=1&cursor=' + encodeURIComponent(first.nextCursor), token)
  assert.deepEqual([first.items[0].statusCode, second.items[0].statusCode], [204, 503])
  const statistics = await data(page, resource + '/analytics', token)
  assert.ok(statistics.upChecks >= 1 && statistics.downChecks >= 1 && statistics.uptimePercent > 0 && statistics.uptimePercent < 100)
  const bucket = statistics.buckets.findLast(item => item.totalChecks > 0)
  const hour = new Intl.DateTimeFormat('en-GB', { timeZone: 'UTC', month: 'short', day: 'numeric', hour: '2-digit',
    minute: '2-digit' }).format(new Date(bucket.from))
  const latency = page.getByRole('region', { name: 'Response time', exact: true })
  await button(latency, 'View values').click()
  const table = latency.getByRole('table', { name: 'Hourly response times' })
  const row = table.getByRole('row').filter({ hasText: hour })
  const next = button(latency, 'Next')
  await table.waitFor()
  while (!(await row.count()) && await next.isEnabled()) await next.click()
  const displayed = await row.getByRole('cell').allTextContents()
  const milliseconds = value => value.toLocaleString('en-US', { maximumFractionDigits: 2 }) + ' ms'
  assert.deepEqual(displayed, [hour, milliseconds(bucket.avgDurationMs), milliseconds(bucket.p95DurationMs)])
  await page.emulateMedia({ colorScheme: 'dark' })
  await audit(page, '1280px monitor details, dark', 'dark')
  await link(page, 'Analytics').click()
  await heading(page, 'Analytics')
  await range(page, '7 days')
  await button(page.getByRole('region', { name: 'Response time' }), 'View values').click()
  await page.getByRole('table', { name: /response times/i }).waitFor()
  await link(page, 'Incidents').click()
  await button(page, 'Resolved').click()
  await page.locator('.vg-status').filter({ hasText: 'Resolved' }).waitFor()
  passed('Persistent browser reload, check-history pagination, analytics range and data table, resolved incident view')

  await link(page, 'Monitors').click()
  const search = page.getByRole('searchbox', { name: 'Search monitors' })
  await search.fill('wrong-monitor')
  await text(page, 'No matching monitors').waitFor()
  await search.fill('e2e')
  await link(page, name).waitFor()
  await monitorAction(page, 'Pause monitor')
  await text(page, 'Monitor paused.').waitFor()
  await button(page, 'All states').click()
  await page.getByRole('menuitemcheckbox', { name: 'Paused', exact: true }).click()
  await link(page, name).waitFor()
  assert.equal((await data(page, resource, token)).state, 'PAUSED')
  await monitorAction(page, 'Resume monitor')
  await text(page, 'Monitor resumed.').waitFor()
  await text(page, 'No matching monitors').waitFor()
  passed('Search, state filters, pause and resume')

  const mobile = await openPage({ width: 320, height: 800 }, 'dark')
  await register(mobile, 'second@example.test')
  const secondLogin = await login(mobile, 'second@example.test')
  assert.equal(secondLogin.status(), 200)
  const secondToken = (await secondLogin.json()).accessToken
  await heading(mobile, 'Overview')
  await text(mobile, 'No monitors yet').waitFor()
  for (const suffix of ['', '/checks', '/incidents', '/analytics']) {
    assert.equal((await request(mobile, resource + suffix, secondToken)).status(), 404)
  }
  assert.equal((await request(mobile, resource, secondToken, { method: 'PATCH', data: { name: 'Other name' } })).status(), 404)
  await button(mobile, 'Open navigation').click()
  await link(mobile.getByRole('dialog'), 'Settings').click()
  await heading(mobile, 'Settings')
  await audit(mobile, '320px settings, dark', 'dark')
  await button(mobile.getByRole('region', { name: 'Appearance' }), 'light theme').click()
  await text(mobile, 'Appearance preference saved.').waitFor()
  await audit(mobile, '320px settings, light', 'light')
  await mobile.reload()
  await heading(mobile, 'Sign in to VIGIL')
  await audit(mobile, '320px login after reload, light', 'light')
  assert.equal((await login(mobile, 'second@example.test')).status(), 200)
  await button(mobile, 'Sign out').click()
  await heading(mobile, 'Sign in to VIGIL')
  await mobile.goto(origin + resource)
  await heading(mobile, 'Sign in to VIGIL')
  await mobile.goto(origin + '/internal/design-system')
  await heading(mobile, 'Sign in to VIGIL')
  assert.equal((await login(mobile, 'second@example.test')).status(), 200)
  await heading(mobile, 'Page not found')
  passed('Cross-user isolation, mobile themes, persistent appearance, logout and blocked design preview')

  allowOutage = true
  await command('stop-db')
  await eventually(async () => (await request(page, '/health/db')).status() === 503, 'Database health did not become DOWN')
  const unavailable = await request(page, '/me', token)
  assert.ok([500, 503].includes(unavailable.status()))
  assert.doesNotMatch(await unavailable.text(), /jdbc|Hikari|PostgreSQL|vigil_e2e/i)
  await command('start-db')
  await eventually(async () => (await request(page, '/health/db')).status() === 200, 'Database recovery never reached the running API')
  assert.equal((await data(page, resource, token)).name, name)
  await command('stop-api')
  await link(page, 'Analytics').click()
  await heading(page, 'Analytics')
  // Select an unloaded range so the UI has to fetch through the stopped backend.
  await range(page, '30 days')
  await page.getByText(/Could not (load|refresh) data/).waitFor()
  await command('start-api')
  await button(page, 'Retry').click()
  await page.getByText(/Could not (load|refresh) data/).waitFor({ state: 'hidden' })
  allowOutage = false
  assert.equal((await data(page, resource, token)).name, name)
  assert.equal((await data(page, resource + '/incidents', token)).items[0].id, incidentId)
  assert.ok((await data(page, resource + '/checks', token)).items.some(check => check.statusCode === 503))
  await assertMail()
  await page.setViewportSize({ width: 768, height: 900 })
  await audit(page, '768px analytics after restart, dark', 'dark')
  passed('Database outage and recovery, backend outage and UI retry, persisted checks, incidents and notifications after restart')

  await button(page, 'Open navigation').click()
  await link(page.getByRole('dialog'), 'Monitors').click()
  await monitorAction(page, 'Delete monitor')
  await text(page, 'Monitor removed.').waitFor()
  assert.equal((await request(page, resource, token)).status(), 404)
  await text(page, 'No monitors yet').waitFor()
  assert.deepEqual((await command('notifications')).rows, [])
  passed('Delete, API 404 and empty workspace after removal')

  await page.context().close()
  await mobile.context().close()
  await command('short-session')
  const expiry = await openPage({ width: 1280, height: 900 }, 'light')
  await register(expiry, 'expiry@example.test')
  const session = await login(expiry, 'expiry@example.test')
  assert.equal(session.status(), 200)
  const expiringToken = (await session.json()).accessToken
  await heading(expiry, 'Overview')
  allowExpiry = true
  await text(expiry, 'Your session expired').waitFor()
  assert.equal((await request(expiry, '/me', expiringToken)).status(), 401)
  await heading(expiry, 'Sign in to VIGIL')
  passed('Real 25-second session expiry in browser and API')
}

try {
  await workflows()
  assert.deepEqual(browserIssues, [], 'Unexpected browser console errors, requests or responses')
  passed('Browser console and failed-request audit')
  console.log(`${scenarioCount} workflow scenarios passed; expected browser error responses: ${expectedFailures.join(', ')}`)
} catch (error) {
  console.error(error)
  if (browserIssues.length) console.error('Browser diagnostics', browserIssues)
  for (const context of browser.contexts()) {
    for (const page of context.pages()) {
      console.error('Failed at', new URL(page.url()).pathname)
      console.error((await page.locator('main').innerText({ timeout: 3000 }).catch(() => '')).slice(0, 900))
    }
  }
  process.exitCode = 1
} finally {
  await browser.close()
}
