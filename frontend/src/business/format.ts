import type { FailureReason, TimeWindow } from './models'

export const ranges = [
  { label: '24 hours', value: 24 },
  { label: '7 days', value: 168 },
  { label: '30 days', value: 720 },
] as const
export const windowFor = (snapshot: string, hours: number): TimeWindow => ({
  from: new Date(Date.parse(snapshot) - hours * 3_600_000).toISOString(),
  to: snapshot,
})
export const time = (value: string | null) =>
  value
    ? new Intl.DateTimeFormat('en-GB', {
        timeZone: 'UTC',
        month: 'short',
        day: 'numeric',
        hour: '2-digit',
        minute: '2-digit',
      }).format(new Date(value))
    : '—'
export const duration = (seconds: number) =>
  seconds >= 3600
    ? (seconds / 3600).toFixed(seconds % 3600 ? 1 : 0) + ' hr'
    : seconds >= 60
      ? (seconds / 60).toFixed(seconds % 60 ? 1 : 0) + ' min'
      : seconds + ' sec'
export const amount = (value: number | null, suffix: string) =>
  value === null ? '—' : value.toLocaleString('en-US', { maximumFractionDigits: 2 }) + suffix
export const reasons: Record<FailureReason, string> = {
  STATUS_MISMATCH: 'Unexpected status',
  BLOCKED_TARGET: 'Destination blocked',
  DNS_ERROR: 'DNS failure',
  CONNECTION_ERROR: 'Connection failure',
  TLS_ERROR: 'TLS failure',
  TIMEOUT: 'Timed out',
}
