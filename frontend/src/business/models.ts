export type MonitorState = 'UP' | 'DOWN' | 'PAUSED' | 'UNKNOWN'
export type Outcome = 'UP' | 'DOWN'
export type FailureReason =
  'STATUS_MISMATCH' | 'BLOCKED_TARGET' | 'DNS_ERROR' | 'CONNECTION_ERROR' | 'TLS_ERROR' | 'TIMEOUT'
export interface User {
  id: string
  email: string
}
export interface AuthInput {
  email: string
  password: string
}
export interface AccessToken {
  accessToken: string
  tokenType: 'Bearer'
  expiresIn: number
}
export interface MonitorInput {
  name: string
  url: string
  intervalSeconds: number
  expectedStatus: number
  alertsEnabled: boolean
}
export interface Monitor extends MonitorInput {
  id: string
  enabled: boolean
  state: MonitorState
  lastCheckedAt: string | null
  createdAt: string
  updatedAt: string
}
export interface Check {
  id: string
  startedAt: string
  completedAt: string
  durationMs: number
  outcome: Outcome
  statusCode: number | null
  failureReason: FailureReason | null
  targetUrl: string
  expectedStatus: number
}
export interface Incident {
  id: string
  monitorId: string
  openedAt: string
  recoveredAt: string | null
  openingReason: FailureReason
  durationMs: number
}
export interface TimeWindow {
  from: string
  to: string
}
export interface Bucket extends TimeWindow {
  totalChecks: number
  upChecks: number
  downChecks: number
  uptimePercent: number | null
  avgDurationMs: number | null
  minDurationMs: number | null
  maxDurationMs: number | null
  p95DurationMs: number | null
}
export interface Analytics extends Bucket {
  buckets: Bucket[]
}
export interface Dashboard {
  asOf: string
  counts: Record<Lowercase<MonitorState>, number>
  openIncidentCount: number
  analytics: Analytics
}
export interface Page<T> {
  items: T[]
  nextCursor: string | null
}
export interface Paging {
  limit: number
  cursor?: string
}
export interface Problem {
  type: string
  title: string
  status: number
  detail: string
  code: string
  fieldErrors?: Record<string, string>
}

export interface WorkspaceData {
  now: () => string
  profile: (signal?: AbortSignal) => Promise<User>
  dashboard: (window: TimeWindow, signal?: AbortSignal) => Promise<Dashboard>
  monitors: (
    paging: Paging,
    search?: string,
    status?: MonitorState,
    signal?: AbortSignal,
  ) => Promise<Page<Monitor>>
  monitor: (id: string, signal?: AbortSignal) => Promise<Monitor | null>
  analytics: (window: TimeWindow, id?: string, signal?: AbortSignal) => Promise<Analytics>
  checks: (id: string, window: TimeWindow, paging: Paging, signal?: AbortSignal) => Promise<Page<Check>>
  incidents: (
    paging: Paging,
    status: 'active' | 'resolved' | 'all',
    id?: string,
    signal?: AbortSignal,
  ) => Promise<Page<Incident>>
  saveMonitor: (input: MonitorInput, id?: string) => Promise<Monitor>
  enableMonitor: (id: string, enabled: boolean) => Promise<Monitor>
  removeMonitor: (id: string) => Promise<void>
}
