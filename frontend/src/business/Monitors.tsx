import { useDeferredValue, useId, useState, type FormEvent } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { ArrowUpRight, ChevronDown, Ellipsis, Pause, Pencil, Play, Plus, Trash2 } from 'lucide-react'
import { Link, useLocation } from 'react-router-dom'
import { Button, Dialog, Dropdown, Feedback, Input, StatusIndicator, Table } from '../components/ui'
import { ApiError, errorMessage } from './api'
import { Pager, RequestState, usePager } from './common'
import { useWorkspace } from './data'
import { duration, time } from './format'
import { PageHeading } from './layout'
import type { Monitor, MonitorInput, MonitorState } from './models'

const labels: Record<MonitorState, string> = {
  UP: 'Operational',
  DOWN: 'Incident',
  PAUSED: 'Paused',
  UNKNOWN: 'Unknown',
}
type Errors = Partial<Record<keyof MonitorInput, string>>

function MonitorForm({
  monitor,
  busy,
  error,
  submit,
  cancel,
}: {
  monitor?: Monitor
  busy: boolean
  error: unknown
  submit: (input: MonitorInput) => void
  cancel: () => void
}) {
  const [errors, setErrors] = useState<Errors>({})
  const prefix = useId()
  const serverErrors = error instanceof ApiError ? error.problem?.fieldErrors : undefined
  const displayErrors = { ...serverErrors, ...errors }
  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const input = {
      name: String(form.get('name') ?? '').trim(),
      url: String(form.get('url') ?? '').trim(),
      intervalSeconds: Number(form.get('intervalSeconds')),
      expectedStatus: Number(form.get('expectedStatus')),
      alertsEnabled: form.has('alertsEnabled'),
    }
    const next: Errors = {}
    if (!input.name || input.name.length > 80) next.name = 'Enter a name from 1 to 80 characters.'
    try {
      const url = new URL(input.url)
      if (
        !/^https?:$/.test(url.protocol) ||
        url.username ||
        url.password ||
        url.hash ||
        input.url.length > 2048
      )
        throw new Error()
    } catch {
      next.url = 'Enter a public HTTP or HTTPS URL without credentials or a fragment.'
    }
    if (
      !Number.isInteger(input.intervalSeconds) ||
      input.intervalSeconds < 60 ||
      input.intervalSeconds > 86400
    )
      next.intervalSeconds = 'Enter a whole number from 60 to 86400.'
    if (
      !Number.isInteger(input.expectedStatus) ||
      input.expectedStatus < 200 ||
      input.expectedStatus > 599
    )
      next.expectedStatus = 'Enter a whole number from 200 to 599.'
    setErrors(next)
    const first = Object.keys(next)[0]
    if (first) document.getElementById(prefix + first)?.focus()
    else submit(input)
  }
  return (
    <form className="biz-form" noValidate onSubmit={save}>
      {!!error && (
        <Feedback kind="error" title="Could not save monitor" description={errorMessage(error)} />
      )}
      <Input
        label="Monitor name"
        name="name"
        id={prefix + 'name'}
        defaultValue={monitor?.name}
        error={displayErrors.name}
        maxLength={80}
        required
      />
      <Input
        label="Endpoint URL"
        name="url"
        id={prefix + 'url'}
        type="url"
        placeholder="https://api.example.test/health"
        defaultValue={monitor?.url}
        hint="Use a public endpoint. Leave secrets out of the URL."
        error={displayErrors.url}
        maxLength={2048}
        required
      />
      <div className="form-grid">
        <Input
          label="Interval (seconds)"
          name="intervalSeconds"
          id={prefix + 'intervalSeconds'}
          type="number"
          min={60}
          max={86400}
          defaultValue={monitor?.intervalSeconds ?? 300}
          error={displayErrors.intervalSeconds}
          required
        />
        <Input
          label="Expected HTTP status"
          name="expectedStatus"
          id={prefix + 'expectedStatus'}
          type="number"
          min={200}
          max={599}
          defaultValue={monitor?.expectedStatus ?? 200}
          error={displayErrors.expectedStatus}
          required
        />
      </div>
      <label className="check-option">
        <input name="alertsEnabled" type="checkbox" defaultChecked={monitor?.alertsEnabled} />
        Email alerts
      </label>
      <div className="form-actions">
        <Button onClick={cancel} disabled={busy}>
          Cancel
        </Button>
        <Button type="submit" variant="primary" busy={busy}>
          {monitor ? 'Save changes' : 'Create monitor'}
        </Button>
      </div>
    </form>
  )
}

export function MonitorEditor({
  monitor,
  onSaved,
}: {
  monitor?: Monitor
  onSaved?: (monitor: Monitor) => void
}) {
  const [open, setOpen] = useState(false)
  const source = useWorkspace()
  const client = useQueryClient()
  const mutation = useMutation({
    mutationFn: (input: MonitorInput) => source.saveMonitor(input, monitor?.id),
    onSuccess: async (saved) => {
      await client.invalidateQueries({ queryKey: ['workspace'] })
      setOpen(false)
      onSaved?.(saved)
    },
  })
  return (
    <Dialog
      title={monitor ? 'Edit monitor' : 'New monitor'}
      description="Configure the monitored endpoint and its expected response."
      open={open}
      onOpenChange={(next) => {
        if (!mutation.isPending) {
          mutation.reset()
          setOpen(next)
        }
      }}
      trigger={
        <Button variant={monitor ? 'secondary' : 'primary'}>
          {monitor ? <Pencil /> : <Plus />}
          {monitor ? 'Edit monitor' : 'New monitor'}
        </Button>
      }
    >
      <MonitorForm
        monitor={monitor}
        busy={mutation.isPending}
        error={mutation.error}
        submit={mutation.mutate}
        cancel={() => setOpen(false)}
      />
    </Dialog>
  )
}

type Action = 'edit' | 'toggle' | 'delete'
export function MonitorActions({
  monitor,
  onDone,
  showEdit = true,
}: {
  monitor: Monitor
  onDone: (message: string, action: Action) => void
  showEdit?: boolean
}) {
  const [action, setAction] = useState<Action | null>(null)
  const source = useWorkspace()
  const client = useQueryClient()
  const mutation = useMutation({
    mutationFn: (work: () => Promise<unknown>) => work(),
    onSuccess: async () => {
      await client.invalidateQueries({ queryKey: ['workspace'] })
      if (action)
        onDone(
          action === 'edit'
            ? 'Monitor updated.'
            : action === 'delete'
              ? 'Monitor removed.'
              : monitor.enabled
                ? 'Monitor paused.'
                : 'Monitor resumed.',
          action,
        )
      setAction(null)
    },
  })
  const close = (open: boolean) => {
    if (!open && !mutation.isPending) {
      setAction(null)
      mutation.reset()
    }
  }
  const toggle = monitor.enabled ? 'Pause' : 'Resume'
  return (
    <>
      <Dropdown
        label={'Actions for ' + monitor.name}
        trigger={
          <Button size="icon" variant="ghost" aria-label={'Actions for ' + monitor.name}>
            <Ellipsis />
          </Button>
        }
        items={[
          ...(showEdit
            ? [{ label: 'Edit monitor', icon: <Pencil />, onSelect: () => setAction('edit') }]
            : []),
          {
            label: toggle + ' monitor',
            icon: monitor.enabled ? <Pause /> : <Play />,
            onSelect: () => setAction('toggle'),
          },
          { label: 'Delete monitor', icon: <Trash2 />, onSelect: () => setAction('delete') },
        ]}
      />
      <Dialog
        open={action !== null}
        onOpenChange={close}
        title={
          action === 'edit'
            ? 'Edit monitor'
            : action === 'toggle'
              ? toggle + ' monitor'
              : 'Delete monitor'
        }
        description={
          action === 'delete'
            ? 'Remove ' + monitor.name + ' and its check and incident history?'
            : action === 'toggle'
              ? toggle + ' automatic checks for ' + monitor.name + '.'
              : 'Configure the monitored endpoint and its expected response.'
        }
      >
        {action === 'edit' ? (
          <MonitorForm
            monitor={monitor}
            busy={mutation.isPending}
            error={mutation.error}
            submit={(input) => mutation.mutate(() => source.saveMonitor(input, monitor.id))}
            cancel={() => close(false)}
          />
        ) : (
          <>
            {mutation.isError && (
              <Feedback
                kind="error"
                title="Could not update monitor"
                description={errorMessage(mutation.error)}
              />
            )}
            <div className="form-actions">
              <Button disabled={mutation.isPending} onClick={() => close(false)}>
                Cancel
              </Button>
              <Button
                variant={action === 'delete' ? 'danger' : 'primary'}
                busy={mutation.isPending}
                onClick={() =>
                  mutation.mutate(() =>
                    action === 'delete'
                      ? source.removeMonitor(monitor.id)
                      : source.enableMonitor(monitor.id, !monitor.enabled),
                  )
                }
              >
                {action === 'delete' ? 'Delete monitor' : toggle + ' monitor'}
              </Button>
            </div>
          </>
        )}
      </Dialog>
    </>
  )
}

export function MonitorTable({
  items,
  actions,
}: {
  items: Monitor[]
  actions?: (monitor: Monitor) => React.ReactNode
}) {
  return (
    <Table caption="Monitors" className="responsive-table monitor-table">
      <thead>
        <tr>
          <th scope="col">Monitor</th>
          <th scope="col">State</th>
          <th scope="col">Last check (UTC)</th>
          <th scope="col">Interval</th>
          {actions && (
            <th scope="col">
              <span className="sr-only">Actions</span>
            </th>
          )}
        </tr>
      </thead>
      <tbody>
        {items.map((m) => (
          <tr key={m.id}>
            <th scope="row">
              <Link className="data-link" to={'/monitors/' + m.id}>
                {m.name}
                <ArrowUpRight size={13} />
              </Link>
              <div className="endpoint" title={m.url}>
                {m.url.replace(/^https?:\/\//, '')}
              </div>
            </th>
            <td data-label="State">
              <StatusIndicator state={m.state} />
            </td>
            <td data-label="Last check (UTC)">{time(m.lastCheckedAt)}</td>
            <td data-label="Interval">{duration(m.intervalSeconds)}</td>
            {actions && <td className="row-actions">{actions(m)}</td>}
          </tr>
        ))}
      </tbody>
    </Table>
  )
}

export function Monitors() {
  const source = useWorkspace()
  const location = useLocation()
  const pager = usePager()
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState<MonitorState>()
  const [message, setMessage] = useState(() =>
    typeof location.state?.notice === 'string' ? location.state.notice : '',
  )
  const term = useDeferredValue(search)
  const { data, isPending, error, dataUpdatedAt, refetch } = useQuery({
    queryKey: ['workspace', 'monitors', pager.cursor, term, status],
    queryFn: ({ signal }) => source.monitors({ limit: 6, cursor: pager.cursor }, term, status, signal),
  })
  return (
    <>
      <PageHeading
        title="Monitors"
        description="Manage endpoints, check intervals, and alert preferences."
        action={
          <MonitorEditor
            onSaved={() => {
              pager.reset()
              setSearch('')
              setStatus(undefined)
              setMessage('Monitor added.')
            }}
          />
        }
      />
      {message && (
        <div className="notice">
          <Feedback kind="success" title={message} />
        </div>
      )}
      <section className="biz-panel" aria-label="Monitor list">
        <div className="table-tools">
          <Input
            label="Search monitors"
            value={search}
            type="search"
            placeholder="Search by name or URL"
            onChange={(e) => {
              setSearch(e.target.value)
              pager.reset()
            }}
          />
          <Dropdown
            label="Monitor status filter"
            align="start"
            trigger={
              <Button>
                {status ? labels[status] : 'All states'}
                <ChevronDown />
              </Button>
            }
            items={[
              {
                label: 'All states',
                checked: !status,
                onSelect: () => {
                  setStatus(undefined)
                  pager.reset()
                },
              },
              ...Object.entries(labels).map(([value, label]) => ({
                label,
                checked: status === value,
                onSelect: () => {
                  setStatus(value as MonitorState)
                  pager.reset()
                },
              })),
            ]}
          />
        </div>
        <RequestState
          pending={isPending}
          error={error}
          updatedAt={dataUpdatedAt}
          retry={() => {
            void refetch()
          }}
        >
          {data && (
            <>
              {data.items.length ? (
                <MonitorTable
                  items={data.items}
                  actions={(monitor) => (
                    <MonitorActions
                      monitor={monitor}
                      onDone={(text, action) => {
                        if (action === 'delete') {
                          pager.reset()
                          requestAnimationFrame(() => document.getElementById('page-heading')?.focus())
                        }
                        setMessage(text)
                      }}
                    />
                  )}
                />
              ) : (
                <Feedback
                  kind="empty"
                  title={term || status ? 'No matching monitors' : 'No monitors yet'}
                  action={
                    search || status ? (
                      <Button
                        onClick={() => {
                          setSearch('')
                          setStatus(undefined)
                          pager.reset()
                        }}
                      >
                        Clear filters
                      </Button>
                    ) : (
                      <MonitorEditor onSaved={() => setMessage('Monitor added.')} />
                    )
                  }
                />
              )}
              {(data.items.length > 0 || pager.number > 1 || data.nextCursor) && (
                <Pager pager={pager} next={data.nextCursor} />
              )}
            </>
          )}
        </RequestState>
      </section>
    </>
  )
}
