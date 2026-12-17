import { useState, type ReactNode } from 'react'
import { ChevronDown, ChevronLeft, ChevronRight } from 'lucide-react'
import { Button, Dropdown, Feedback, Skeleton } from '../components/ui'
import { ranges, time } from './format'
import { errorMessage } from './api'

export function RequestState({
  pending,
  error,
  updatedAt,
  retry,
  children,
}: {
  pending: boolean
  error: unknown
  updatedAt?: number
  retry: () => void
  children: ReactNode
}) {
  if (pending)
    return (
      <div className="biz-panel busy-panel" aria-busy="true">
        <Skeleton label="Loading data" width="36%" />
        <Skeleton width="80%" />
        <Skeleton width="65%" />
      </div>
    )
  return (
    <>
      {!!error && (
        <Feedback
          kind="error"
          title={children ? 'Could not refresh data' : 'Could not load data'}
          description={
            children && updatedAt
              ? errorMessage(error) + ' Last loaded ' + time(new Date(updatedAt).toISOString()) + ' UTC.'
              : errorMessage(error)
          }
          action={<Button onClick={retry}>Retry</Button>}
        />
      )}
      {children}
    </>
  )
}

export function usePager() {
  const [cursors, setCursors] = useState<(string | undefined)[]>([undefined])
  return {
    cursor: cursors.at(-1),
    number: cursors.length,
    next: (cursor: string) => setCursors((stack) => [...stack, cursor]),
    back: () => setCursors((stack) => (stack.length > 1 ? stack.slice(0, -1) : stack)),
    reset: () => setCursors([undefined]),
  }
}

export function Pager({ pager, next }: { pager: ReturnType<typeof usePager>; next: string | null }) {
  return (
    <nav className="biz-pager" aria-label="Pagination">
      <span>Page {pager.number}</span>
      <Button onClick={pager.back} disabled={pager.number === 1}>
        <ChevronLeft />
        Previous
      </Button>
      <Button
        onClick={() => {
          if (next) pager.next(next)
        }}
        disabled={!next}
      >
        Next
        <ChevronRight />
      </Button>
    </nav>
  )
}

export function RangePicker({ hours, select }: { hours: number; select: (hours: number) => void }) {
  return (
    <Dropdown
      label="Time range"
      trigger={
        <Button>
          Last {ranges.find((item) => item.value === hours)?.label}
          <ChevronDown />
        </Button>
      }
      items={ranges.map((item) => ({
        label: item.label,
        checked: item.value === hours,
        onSelect: () => select(item.value),
      }))}
    />
  )
}
