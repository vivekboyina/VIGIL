import type {
  Analytics,
  Bucket,
  Check,
  Incident,
  Monitor,
  MonitorState,
  Page,
  Paging,
  TimeWindow,
  WorkspaceData,
} from '../business/models'

const HOUR = 3_600_000
const reference = Date.parse('2026-12-11T15:00:00Z')
const iso = (time: number) => new Date(time).toISOString()
const before = (hours: number) => iso(reference - hours * HOUR)
const monitorNames = [
  ['api-gateway', 'API Gateway', 'DOWN'],
  ['authentication', 'Authentication', 'UP'],
  ['billing', 'Billing API', 'UP'],
  ['webhooks', 'Webhook Delivery', 'UP'],
  ['files', 'File Storage', 'UP'],
  ['reporting', 'Reporting API', 'PAUSED'],
  ['catalog', 'Product Catalog', 'UP'],
  ['notifications', 'Notification API', 'UP'],
  ['search', 'Search Service', 'UNKNOWN'],
] as const

function seed() {
  const monitors: Monitor[] = monitorNames.map(([slug, name, state], index) => ({
    id: 'd4150000-0000-4000-a000-' + String(index + 1).padStart(12, '0'),
    name,
    state,
    url: 'https://' + slug + '.example.test/health',
    intervalSeconds: index === 0 ? 300 : state === 'PAUSED' ? 900 : 600,
    expectedStatus: index === 2 ? 204 : 200,
    alertsEnabled: index % 2 === 0,
    enabled: state !== 'PAUSED',
    createdAt: before(24 * 40 + index),
    updatedAt: before(1),
    lastCheckedAt: state === 'UNKNOWN' ? null : before(state === 'PAUSED' ? 18 : 1),
  }))
  const histories = new Map<string, Check[]>()
  const incidents: Incident[] = []
  monitors.forEach((monitor, index) => {
    const range = monitor.state === 'UNKNOWN' ? [] : Array.from({ length: 30 * 24 - 1 }, (_, i) => i + 1)
    const checks: Check[] = range.flatMap((hour) => {
      if ((monitor.state === 'PAUSED' && hour < 18) || hour % 43 === 0) return []
      const failed =
        (index === 0 && hour <= 3) ||
        (index === 2 && hour >= 25 && hour <= 27) ||
        (index === 6 && hour >= 59 && hour <= 60)
      const seconds = reference - hour * HOUR
      const durationMs = Math.round(
        66 +
          index * 15 +
          45 * (1 + Math.sin(hour / 2.3 + index)) +
          ((hour * 43 + index * 67) % 81) +
          (failed ? 140 : 0),
      )
      return [
        {
          id: monitor.id.slice(0, 24) + String(index * 1000 + hour).padStart(12, '0'),
          startedAt: iso(seconds - durationMs),
          completedAt: iso(seconds),
          durationMs,
          outcome: failed ? 'DOWN' : 'UP',
          statusCode: failed ? 503 : monitor.expectedStatus,
          failureReason: failed ? 'STATUS_MISMATCH' : null,
          targetUrl: monitor.url,
          expectedStatus: monitor.expectedStatus,
        },
      ]
    })
    histories.set(monitor.id, checks)
    const outage = index === 0 ? [3, 0] : index === 2 ? [27, 24] : index === 6 ? [60, 58] : null
    if (outage) {
      const [opened, recovered] = outage as [number, number]
      incidents.push({
        id: 'd4151111-0000-4000-a000-' + String(index + 1).padStart(12, '0'),
        monitorId: monitor.id,
        openedAt: before(opened),
        recoveredAt: recovered ? before(recovered) : null,
        openingReason: 'STATUS_MISMATCH',
        durationMs: (opened - recovered) * HOUR,
      })
    }
  })
  return { monitors, histories, incidents }
}

const round = (n: number) => Math.round(n * 100) / 100
function summarize(checks: Check[], window: TimeWindow): Bucket {
  const durations = checks.map((c) => c.durationMs).sort((a, b) => a - b)
  const totalChecks = checks.length
  const upChecks = checks.filter((c) => c.outcome === 'UP').length
  const rank = (totalChecks - 1) * 0.95
  const lower = durations[Math.floor(rank)] ?? 0
  const upper = durations[Math.ceil(rank)] ?? 0
  return {
    ...window,
    totalChecks,
    upChecks,
    downChecks: totalChecks - upChecks,
    uptimePercent: totalChecks ? round((upChecks / totalChecks) * 100) : null,
    avgDurationMs: totalChecks ? round(durations.reduce((a, b) => a + b, 0) / totalChecks) : null,
    minDurationMs: durations[0] ?? null,
    maxDurationMs: durations.at(-1) ?? null,
    p95DurationMs: totalChecks ? round(lower + (upper - lower) * (rank - Math.floor(rank))) : null,
  }
}
const inside = (check: Check, window: TimeWindow) =>
  check.completedAt >= window.from && check.completedAt < window.to

function aggregate(checks: Check[], window: TimeWindow): Analytics {
  const scoped = checks.filter((check) => inside(check, window))
  const start = Date.parse(window.from)
  const end = Date.parse(window.to)
  const grouped = new Map<number, Check[]>()
  scoped.forEach((check) => {
    const index = Math.floor((Date.parse(check.completedAt) - start) / HOUR)
    const group = grouped.get(index) ?? []
    group.push(check)
    grouped.set(index, group)
  })
  const buckets = Array.from({ length: Math.ceil((end - start) / HOUR) }, (_, i) =>
    summarize(grouped.get(i) ?? [], {
      from: iso(start + i * HOUR),
      to: iso(Math.min(end, start + (i + 1) * HOUR)),
    }),
  )
  return { ...summarize(scoped, window), buckets }
}

function page<T extends { id: string }>(items: T[], { cursor, limit }: Paging): Page<T> {
  const at = cursor ? items.findIndex((item) => item.id === cursor) + 1 : 0
  const portion = items.slice(at, at + limit)
  return { items: portion, nextCursor: items.length > at + limit ? (portion.at(-1)?.id ?? null) : null }
}

export function createFixtureWorkspace(): WorkspaceData {
  const store = seed()
  const find = (id: string) => store.monitors.find((monitor) => monitor.id === id)
  const requireMonitor = (id: string) => {
    const monitor = find(id)
    if (!monitor) throw new Error('Preview monitor is unavailable.')
    return monitor
  }
  const snapshot = iso(reference)
  return {
    now: () => snapshot,
    profile: async () => ({
      id: 'd4152222-0000-4000-a000-000000000001',
      email: 'operator@example.test',
    }),
    dashboard: async (window) => {
      const counts = { up: 0, down: 0, unknown: 0, paused: 0 }
      store.monitors.forEach((monitor) => {
        counts[monitor.state.toLowerCase() as Lowercase<MonitorState>]++
      })
      return {
        asOf: snapshot,
        counts,
        openIncidentCount: store.incidents.filter((item) => !item.recoveredAt).length,
        analytics: aggregate([...store.histories.values()].flat(), window),
      }
    },
    monitors: async (paging, search = '', status) => {
      const term = search.toLowerCase().trim()
      return page(
        store.monitors.filter(
          (m) =>
            (!status || m.state === status) &&
            (m.name.toLowerCase().includes(term) || m.url.toLowerCase().includes(term)),
        ),
        paging,
      )
    },
    monitor: async (id) => find(id) ?? null,
    analytics: async (window, id) =>
      aggregate(id ? (store.histories.get(id) ?? []) : [...store.histories.values()].flat(), window),
    checks: async (id, window, paging) =>
      page(
        (store.histories.get(id) ?? []).filter((item) => inside(item, window)),
        paging,
      ),
    incidents: async (paging, status, id) =>
      page(
        store.incidents.filter(
          (item) =>
            (!id || item.monitorId === id) &&
            (status === 'all' || (status === 'active' ? !item.recoveredAt : !!item.recoveredAt)),
        ),
        paging,
      ),
    saveMonitor: async (input, id) => {
      if (id) {
        const updated = { ...requireMonitor(id), ...input, updatedAt: snapshot }
        store.monitors = store.monitors.map((item) => (item.id === id ? updated : item))
        return updated
      }
      const added: Monitor = {
        ...input,
        id: crypto.randomUUID(),
        enabled: true,
        state: 'UNKNOWN',
        createdAt: snapshot,
        updatedAt: snapshot,
        lastCheckedAt: null,
      }
      store.monitors.unshift(added)
      return added
    },
    enableMonitor: async (id, enabled) => {
      const current = requireMonitor(id)
      const state = enabled ? (store.histories.get(id)?.[0]?.outcome ?? 'UNKNOWN') : 'PAUSED'
      const updated: Monitor = { ...current, enabled, state, updatedAt: snapshot }
      store.monitors = store.monitors.map((item) => (item.id === id ? updated : item))
      return updated
    },
    removeMonitor: async (id) => {
      requireMonitor(id)
      store.monitors = store.monitors.filter((item) => item.id !== id)
      store.incidents = store.incidents.filter((item) => item.monitorId !== id)
      store.histories.delete(id)
    },
  }
}
