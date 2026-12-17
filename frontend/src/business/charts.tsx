import { useState } from 'react'
import {
  CartesianGrid,
  LineChart,
  Line,
  ResponsiveContainer,
  Tooltip as PlotTooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { Button, Feedback, Table } from '../components/ui'
import { amount, time } from './format'
import type { Analytics, Bucket } from './models'

export function MetricStrip({
  items,
}: {
  items: { label: string; value: string | number; note?: string; tone?: 'green' | 'red' }[]
}) {
  return (
    <dl className="metric-strip">
      {items.map((item) => (
        <div key={item.label}>
          <dt>{item.label}</dt>
          <dd data-tone={item.tone}>{item.value}</dd>
          {item.note && <dd className="metric-note">{item.note}</dd>}
        </div>
      ))}
    </dl>
  )
}

function SampleTable({ buckets, uptime }: { buckets: Bucket[]; uptime: boolean }) {
  const [page, setPage] = useState(0)
  const size = 12
  const current = Math.min(page, Math.max(0, Math.ceil(buckets.length / size) - 1))
  return (
    <>
      <Table caption={uptime ? 'Hourly successful checks' : 'Hourly response times'}>
        <thead>
          <tr>
            <th>Hour (UTC)</th>
            <th>{uptime ? 'Successful checks' : 'Average'}</th>
            <th>{uptime ? 'Completed' : 'P95'}</th>
          </tr>
        </thead>
        <tbody>
          {buckets.slice(current * size, (current + 1) * size).map((bucket) => (
            <tr key={bucket.from}>
              <td>{time(bucket.from)}</td>
              <td>{uptime ? amount(bucket.uptimePercent, '%') : amount(bucket.avgDurationMs, ' ms')}</td>
              <td>{uptime ? bucket.totalChecks : amount(bucket.p95DurationMs, ' ms')}</td>
            </tr>
          ))}
        </tbody>
      </Table>
      <nav className="biz-pager" aria-label="Chart values">
        <span>Page {current + 1}</span>
        <Button disabled={current === 0} onClick={() => setPage(current - 1)}>
          Previous
        </Button>
        <Button disabled={(current + 1) * size >= buckets.length} onClick={() => setPage(current + 1)}>
          Next
        </Button>
      </nav>
    </>
  )
}

export function PerformanceChart({
  data,
  mode,
  compact = false,
}: {
  data: Analytics
  mode: 'uptime' | 'latency'
  compact?: boolean
}) {
  const [show, setShow] = useState(false)
  const uptime = mode === 'uptime'
  const title = uptime ? 'Successful checks' : 'Response time'
  const unit = uptime ? '%' : ' ms'
  return (
    <section className="biz-panel chart-panel" aria-label={title}>
      <header className="panel-head">
        <div>
          <h2>{title}</h2>
          <p>{uptime ? 'Hourly uptime · UTC' : 'Hourly latency · UTC'}</p>
        </div>
        {data.totalChecks > 0 && (
          <Button aria-expanded={show} onClick={() => setShow(!show)}>
            {show ? 'Hide values' : 'View values'}
          </Button>
        )}
      </header>
      {data.totalChecks === 0 ? (
        <Feedback kind="empty" title="No checks in this period" />
      ) : (
        <>
          <div className={compact ? 'biz-plot short-plot' : 'biz-plot'}>
            <ResponsiveContainer
              width="100%"
              height="100%"
              initialDimension={{ width: 340, height: compact ? 150 : 200 }}
            >
              <LineChart data={data.buckets} margin={{ top: 12, left: 1, right: 12, bottom: 0 }}>
                <CartesianGrid vertical={false} stroke="var(--line)" strokeDasharray="3 3" />
                <XAxis
                  dataKey="from"
                  tickFormatter={(value) =>
                    data.buckets.length <= 24
                      ? String(value).slice(11, 16)
                      : (time(String(value)).split(',')[0] ?? '')
                  }
                  minTickGap={50}
                  tick={{ fill: 'var(--muted)', fontSize: 11 }}
                  tickLine={false}
                  axisLine={false}
                />
                <YAxis
                  width={uptime ? 41 : 37}
                  tickFormatter={(value) => String(value) + (uptime ? '%' : '')}
                  domain={uptime ? [0, 100] : [0, 'auto']}
                  tick={{ fill: 'var(--muted)', fontSize: 11 }}
                  tickLine={false}
                  axisLine={false}
                />
                <PlotTooltip
                  labelFormatter={(value) => time(String(value)) + ' UTC'}
                  formatter={(value, name) => [String(value) + unit, name]}
                  contentStyle={{
                    background: 'var(--surface)',
                    borderColor: 'var(--line)',
                    borderRadius: 6,
                    color: 'var(--text)',
                  }}
                  labelStyle={{ color: 'var(--text)' }}
                  itemStyle={{ color: 'var(--text)' }}
                />
                <Line
                  dataKey={uptime ? 'uptimePercent' : 'avgDurationMs'}
                  name={uptime ? 'Uptime' : 'Average'}
                  type="linear"
                  stroke="var(--green)"
                  strokeWidth={2}
                  dot={false}
                  connectNulls={false}
                  isAnimationActive={false}
                />
                {!uptime && !compact && (
                  <Line
                    dataKey="p95DurationMs"
                    name="P95"
                    type="linear"
                    stroke="var(--focus)"
                    strokeDasharray="5 3"
                    strokeWidth={1.5}
                    dot={false}
                    connectNulls={false}
                    isAnimationActive={false}
                  />
                )}
              </LineChart>
            </ResponsiveContainer>
          </div>
          {!uptime && !compact && (
            <div className="chart-key">
              <span>Average</span>
              <span>P95</span>
            </div>
          )}
          {show && <SampleTable key={data.from} buckets={data.buckets} uptime={uptime} />}
        </>
      )}
    </section>
  )
}
