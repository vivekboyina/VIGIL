import { useState } from 'react'
import { queryOptions, useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { ArrowLeft, ArrowUpRight } from 'lucide-react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { Button, Feedback, StatusIndicator, Table } from '../components/ui'
import { MetricStrip, PerformanceChart } from './charts'
import { Pager, RangePicker, RequestState, usePager } from './common'
import { useWorkspace } from './data'
import { amount, duration, reasons, time, windowFor } from './format'
import { PageHeading } from './layout'
import { MonitorActions, MonitorEditor, MonitorTable } from './Monitors'
import type { Analytics as Metrics, Incident, Monitor, WorkspaceData } from './models'

const performance = (metrics: Metrics) => [
  {
    label: 'Successful checks',
    value: amount(metrics.uptimePercent, '%'),
    note:
      metrics.totalChecks === 0
        ? 'No checks in this period'
        : metrics.upChecks + ' of ' + metrics.totalChecks + ' checks',
  },
  { label: 'Average latency', value: amount(metrics.avgDurationMs, ' ms') },
  { label: 'P95 latency', value: amount(metrics.p95DurationMs, ' ms') },
  {
    label: 'Failed checks',
    value: metrics.downChecks,
    tone: metrics.downChecks ? ('red' as const) : undefined,
  },
]

function dashboardOptions(source: WorkspaceData, hours: number) {
  return queryOptions({
    queryKey: ['workspace', 'dashboard', hours],
    queryFn: ({ signal }) => source.dashboard(windowFor(source.now(), hours), signal),
  })
}

export function Overview() {
  const source = useWorkspace()
  const [hours, setHours] = useState<number>(24)
  const [notice, setNotice] = useState('')
  const query = useQuery(dashboardOptions(source, hours))
  const monitors = useQuery({
    queryKey: ['workspace', 'overview-monitors'],
    queryFn: ({ signal }) => source.monitors({ limit: 5 }, undefined, undefined, signal),
  })
  const dashboard = query.data
  return (
    <>
      <PageHeading
        title="Overview"
        description="Endpoint health and reliability at a glance."
        action={<MonitorEditor onSaved={() => setNotice('Monitor added.')} />}
      />
      {notice && (
        <div className="notice">
          <Feedback kind="success" title={notice} />
        </div>
      )}
      <RequestState
        pending={query.isPending}
        error={query.error}
        updatedAt={query.dataUpdatedAt}
        retry={() => {
          void query.refetch()
        }}
      >
        {dashboard && (
          <>
            <section className="biz-section" aria-label="Current monitoring state">
              <header className="section-heading">
                <h2>Now</h2>
                <span>Snapshot · {time(dashboard.asOf)} UTC</span>
              </header>
              <MetricStrip
                items={[
                  { label: 'Operational', value: dashboard.counts.up, tone: 'green' },
                  { label: 'Down', value: dashboard.counts.down, tone: 'red' },
                  { label: 'Paused', value: dashboard.counts.paused },
                  { label: 'Unknown', value: dashboard.counts.unknown },
                  { label: 'Open incidents', value: dashboard.openIncidentCount, tone: 'red' },
                ]}
              />
            </section>
            <section className="biz-section" aria-label="Performance">
              <header className="section-heading">
                <h2>Performance</h2>
                <RangePicker hours={hours} select={setHours} />
              </header>
              <MetricStrip items={performance(dashboard.analytics)} />
              <PerformanceChart data={dashboard.analytics} mode="latency" compact />
            </section>
          </>
        )}
      </RequestState>
      <section className="biz-section" aria-label="Recent monitors">
        <header className="section-heading">
          <h2>Monitors</h2>
          <Link className="data-link" to="/monitors">
            View monitors
            <ArrowUpRight size={14} />
          </Link>
        </header>
        <div className="biz-panel">
          <RequestState
            pending={monitors.isPending}
            error={monitors.error}
            updatedAt={monitors.dataUpdatedAt}
            retry={() => {
              void monitors.refetch()
            }}
          >
            {monitors.data &&
              (monitors.data.items.length ? (
                <MonitorTable items={monitors.data.items} />
              ) : (
                <Feedback
                  kind="empty"
                  title="No monitors yet"
                  action={<MonitorEditor onSaved={() => setNotice('Monitor added.')} />}
                />
              ))}
          </RequestState>
        </div>
      </section>
    </>
  )
}

export function Analytics() {
  const source = useWorkspace()
  const [hours, setHours] = useState<number>(24)
  const query = useQuery({
    ...dashboardOptions(source, hours),
    select: (dashboard) => dashboard.analytics,
  })
  return (
    <>
      <PageHeading
        title="Analytics"
        description="Compare uptime and response times across monitored endpoints."
        action={<RangePicker hours={hours} select={setHours} />}
      />
      <RequestState
        pending={query.isPending}
        error={query.error}
        updatedAt={query.dataUpdatedAt}
        retry={() => {
          void query.refetch()
        }}
      >
        {query.data && (
          <>
            <MetricStrip items={performance(query.data)} />
            <div className="viz-grid">
              <PerformanceChart data={query.data} mode="uptime" />
              <PerformanceChart data={query.data} mode="latency" />
            </div>
            <section className="biz-panel section-detail" aria-label="Latency distribution">
              <header className="panel-head">
                <div>
                  <h2>Latency distribution</h2>
                  <p>All completed checks in the selected window</p>
                </div>
              </header>
              <MetricStrip
                items={[
                  { label: 'Minimum', value: amount(query.data.minDurationMs, ' ms') },
                  { label: 'Maximum', value: amount(query.data.maxDurationMs, ' ms') },
                  { label: 'Completed checks', value: query.data.totalChecks },
                ]}
              />
            </section>
          </>
        )}
      </RequestState>
    </>
  )
}

function CheckHistory({ id, hours }: { id: string; hours: number }) {
  const source = useWorkspace()
  const pager = usePager()
  const query = useQuery({
    queryKey: ['workspace', 'checks', id, hours, pager.cursor],
    queryFn: ({ signal }) =>
      source.checks(id, windowFor(source.now(), hours), { limit: 8, cursor: pager.cursor }, signal),
  })
  return (
    <section className="biz-panel section-detail" aria-labelledby="check-history">
      <header className="panel-head">
        <div>
          <h2 id="check-history">Check history</h2>
          <p>Latest completed observations in the selected window</p>
        </div>
      </header>
      <RequestState
        pending={query.isPending}
        error={query.error}
        updatedAt={query.dataUpdatedAt}
        retry={() => {
          void query.refetch()
        }}
      >
        {query.data &&
          (query.data.items.length ? (
            <>
              <Table caption="Check history" className="responsive-table">
                <thead>
                  <tr>
                    <th>Completed (UTC)</th>
                    <th>Outcome</th>
                    <th>HTTP</th>
                    <th>Duration</th>
                    <th>Reason</th>
                  </tr>
                </thead>
                <tbody>
                  {query.data.items.map((check) => (
                    <tr key={check.id}>
                      <th scope="row">{time(check.completedAt)}</th>
                      <td data-label="Outcome">
                        <StatusIndicator state={check.outcome} />
                      </td>
                      <td data-label="HTTP">{check.statusCode ?? '—'}</td>
                      <td data-label="Duration">{amount(check.durationMs, ' ms')}</td>
                      <td data-label="Reason">
                        {check.failureReason ? reasons[check.failureReason] : '—'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </Table>
              <Pager pager={pager} next={query.data.nextCursor} />
            </>
          ) : (
            <Feedback kind="empty" title="No checks in this period" />
          ))}
      </RequestState>
    </section>
  )
}

function MonitorReport({ monitor }: { monitor: Monitor }) {
  const source = useWorkspace()
  const navigate = useNavigate()
  const [hours, setHours] = useState<number>(24)
  const [message, setMessage] = useState('')
  const query = useQuery({
    queryKey: ['workspace', 'monitor-analytics', monitor.id, hours],
    queryFn: ({ signal }) => source.analytics(windowFor(source.now(), hours), monitor.id, signal),
  })
  return (
    <>
      <PageHeading
        title={monitor.name}
        description={monitor.url}
        action={
          <div className="row-controls">
            <MonitorEditor monitor={monitor} onSaved={() => setMessage('Monitor updated.')} />
            <MonitorActions
              monitor={monitor}
              showEdit={false}
              onDone={(text, action) => {
                if (action === 'delete')
                  navigate('/monitors', { replace: true, state: { notice: text } })
                else setMessage(text)
              }}
            />
          </div>
        }
      >
        <Link to="/monitors" className="data-link back-link">
          <ArrowLeft size={14} />
          Monitors
        </Link>
      </PageHeading>
      {message && (
        <div className="notice">
          <Feedback kind="success" title={message} />
        </div>
      )}
      <dl className="monitor-meta biz-panel">
        <div>
          <dt>State</dt>
          <dd>
            <StatusIndicator state={monitor.state} />
          </dd>
        </div>
        <div>
          <dt>Last check (UTC)</dt>
          <dd>{time(monitor.lastCheckedAt)}</dd>
        </div>
        <div>
          <dt>Interval</dt>
          <dd>{duration(monitor.intervalSeconds)}</dd>
        </div>
        <div>
          <dt>Expected HTTP</dt>
          <dd>{monitor.expectedStatus}</dd>
        </div>
        <div>
          <dt>Email alerts</dt>
          <dd>{monitor.alertsEnabled ? 'Enabled' : 'Disabled'}</dd>
        </div>
      </dl>
      <section className="biz-section" aria-label="Monitor performance">
        <header className="section-heading">
          <h2>Performance</h2>
          <RangePicker hours={hours} select={setHours} />
        </header>
        <RequestState
          pending={query.isPending}
          error={query.error}
          updatedAt={query.dataUpdatedAt}
          retry={() => {
            void query.refetch()
          }}
        >
          {query.data && (
            <>
              <MetricStrip items={performance(query.data)} />
              <div className="viz-grid">
                <PerformanceChart data={query.data} mode="uptime" />
                <PerformanceChart data={query.data} mode="latency" />
              </div>
            </>
          )}
        </RequestState>
      </section>
      <CheckHistory key={hours} id={monitor.id} hours={hours} />
      <IncidentHistory monitorId={monitor.id} />
    </>
  )
}

export function MonitorDetails() {
  const source = useWorkspace()
  const { id = '' } = useParams()
  const query = useQuery({
    queryKey: ['workspace', 'monitor', id],
    queryFn: ({ signal }) => source.monitor(id, signal),
  })
  if (query.data) return <MonitorReport key={id} monitor={query.data} />
  return (
    <>
      <PageHeading title={query.data === null ? 'Monitor not found' : 'Monitor'} />
      <RequestState
        pending={query.isPending}
        error={query.error}
        updatedAt={query.dataUpdatedAt}
        retry={() => {
          void query.refetch()
        }}
      >
        {query.data === null && (
          <Feedback
            kind="empty"
            title="This monitor is unavailable"
            action={
              <Link className="data-link" to="/monitors">
                Back to monitors
              </Link>
            }
          />
        )}
      </RequestState>
    </>
  )
}

function IncidentRow({ incident, showMonitor }: { incident: Incident; showMonitor: boolean }) {
  const source = useWorkspace()
  const name = useQuery({
    queryKey: ['workspace', 'monitor', incident.monitorId],
    queryFn: ({ signal }) => source.monitor(incident.monitorId, signal),
    refetchInterval: false,
    enabled: showMonitor,
  })
  return (
    <tr>
      <th scope="row">
        {showMonitor && name.data ? (
          <Link className="data-link" to={'/monitors/' + incident.monitorId}>
            {name.data.name}
            <ArrowUpRight size={13} />
          </Link>
        ) : (
          reasons[incident.openingReason]
        )}
        {showMonitor && name.data && <div className="endpoint">{reasons[incident.openingReason]}</div>}
      </th>
      <td data-label="State">
        <StatusIndicator
          state={incident.recoveredAt ? 'UP' : 'DOWN'}
          label={incident.recoveredAt ? 'Resolved' : 'Ongoing'}
        />
      </td>
      <td data-label="Opened (UTC)">{time(incident.openedAt)}</td>
      <td data-label="Recovered (UTC)">{time(incident.recoveredAt)}</td>
      <td data-label="Duration">{duration(incident.durationMs / 1000)}</td>
    </tr>
  )
}

function IncidentHistory({
  monitorId,
  status = 'all',
}: {
  monitorId?: string
  status?: 'active' | 'resolved' | 'all'
}) {
  const source = useWorkspace()
  const pager = usePager()
  const query = useQuery({
    queryKey: ['workspace', 'incidents', monitorId, status, pager.cursor],
    queryFn: ({ signal }) =>
      source.incidents({ limit: 8, cursor: pager.cursor }, status, monitorId, signal),
  })
  return (
    <section
      className="biz-panel section-detail"
      aria-label={status === 'all' ? 'Incident history' : status + ' incidents'}
    >
      {monitorId && (
        <header className="panel-head">
          <h2>Incident history</h2>
        </header>
      )}
      <RequestState
        pending={query.isPending}
        error={query.error}
        updatedAt={query.dataUpdatedAt}
        retry={() => {
          void query.refetch()
        }}
      >
        {query.data &&
          (query.data.items.length ? (
            <>
              <Table caption="Incidents" className="responsive-table">
                <thead>
                  <tr>
                    <th>{monitorId ? 'Reason' : 'Monitor'}</th>
                    <th>State</th>
                    <th>Opened (UTC)</th>
                    <th>Recovered (UTC)</th>
                    <th>Duration</th>
                  </tr>
                </thead>
                <tbody>
                  {query.data.items.map((incident) => (
                    <IncidentRow key={incident.id} incident={incident} showMonitor={!monitorId} />
                  ))}
                </tbody>
              </Table>
            </>
          ) : (
            <Feedback
              kind="empty"
              title={
                status === 'all' ? 'No incidents recorded' : 'No ' + status + ' incidents on this page'
              }
            />
          ))}
        {query.data && (query.data.nextCursor || pager.number > 1) && (
          <Pager pager={pager} next={query.data.nextCursor} />
        )}
      </RequestState>
    </section>
  )
}

function ResolvedIncidents() {
  const source = useWorkspace()
  const [selected, setSelected] = useState('')
  const query = useInfiniteQuery({
    queryKey: ['workspace', 'incident-monitors'],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam, signal }) =>
      source.monitors({ limit: 25, cursor: pageParam }, undefined, undefined, signal),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    refetchInterval: false,
  })
  const options = [
    ...new Map(
      query.data?.pages.flatMap((page) => page.items.map((item) => [item.id, item] as const)),
    ).values(),
  ]
  const id = options.some((item) => item.id === selected) ? selected : options[0]?.id
  return (
    <RequestState
      pending={query.isPending}
      error={query.error}
      updatedAt={query.dataUpdatedAt}
      retry={() => {
        void query.refetch()
      }}
    >
      {id ? (
        <>
          <div className="table-tools incident-picker">
            <label className="vg-field">
              Monitor
              <select
                className="vg-input"
                value={id}
                onChange={(event) => setSelected(event.target.value)}
              >
                {options.map((item) => (
                  <option key={item.id} value={item.id}>
                    {item.name}
                  </option>
                ))}
              </select>
            </label>
            {query.hasNextPage && (
              <Button
                busy={query.isFetchingNextPage}
                onClick={() => {
                  void query.fetchNextPage()
                }}
              >
                Load more monitors
              </Button>
            )}
          </div>
          <IncidentHistory key={id} status="resolved" monitorId={id} />
        </>
      ) : (
        query.data && <Feedback kind="empty" title="Add a monitor to view resolved incidents" />
      )}
    </RequestState>
  )
}

export function Incidents() {
  const [status, setStatus] = useState<'active' | 'resolved'>('active')
  return (
    <>
      <PageHeading
        title="Incidents"
        description="Track ongoing outages and review recovered monitors."
      />
      <div className="component-tabs incident-filters" role="group" aria-label="Incident views">
        <button aria-pressed={status === 'active'} onClick={() => setStatus('active')}>
          Active
        </button>
        <button aria-pressed={status === 'resolved'} onClick={() => setStatus('resolved')}>
          Resolved
        </button>
      </div>
      {status === 'active' ? <IncidentHistory status="active" /> : <ResolvedIncidents />}
    </>
  )
}
