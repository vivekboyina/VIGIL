import { useState } from 'react'
import { Check, ChevronDown, Info, SlidersHorizontal } from 'lucide-react'
import {
  Button,
  Dialog,
  Dropdown,
  Feedback,
  Input,
  Skeleton,
  StatusIndicator,
  Table,
  Tooltip,
  type MonitorState,
} from './components/ui'

export const groups = ['Controls', 'Feedback', 'Data display'] as const
export type Group = (typeof groups)[number]
const states: MonitorState[] = ['UP', 'DOWN', 'PAUSED', 'UNKNOWN']
const descriptions = [
  'The latest accepted check passed.',
  'The latest accepted check failed.',
  'Automatic checks are paused.',
  'Awaiting the first accepted check.',
]

function Controls() {
  const [name, setName] = useState('Component preview')
  const [draft, setDraft] = useState(name)
  const [open, setOpen] = useState(false)
  const [size, setSize] = useState('Default')
  const [saved, setSaved] = useState(false)
  return (
    <div className="control-content">
      <div>
        <h3>Buttons & inputs</h3>
        <p>Try a dialog, a dropdown, or a keyboard tooltip.</p>
      </div>
      <div className="action-row">
        <Dialog
          title="Edit preview label"
          description="This label applies to the component example in this session."
          open={open}
          onOpenChange={(next) => {
            if (next) setDraft(name)
            setOpen(next)
          }}
          trigger={
            <Button variant="primary" size={size === 'Compact' ? 'compact' : 'default'}>
              <SlidersHorizontal />
              Open dialog
            </Button>
          }
        >
          <form
            onSubmit={(e) => {
              e.preventDefault()
              if (draft.trim()) {
                setName(draft.trim())
                setSaved(true)
                setOpen(false)
              }
            }}
          >
            <Input
              label="Preview label"
              value={draft}
              onChange={(e) => setDraft(e.target.value)}
              maxLength={80}
              error={draft.trim() ? undefined : 'Enter a label.'}
            />
            <div className="form-actions">
              <Button onClick={() => setOpen(false)}>Cancel</Button>
              <Button disabled={!draft.trim()} variant="primary" type="submit">
                Apply label
              </Button>
            </div>
          </form>
        </Dialog>
        <Dropdown
          label="Button size"
          trigger={
            <Button>
              {size} size
              <ChevronDown />
            </Button>
          }
          items={['Default', 'Compact'].map((value) => ({
            label: value,
            checked: size === value,
            onSelect: () => setSize(value),
          }))}
        />
        <Tooltip label="Changes affect this preview only">
          <Button size="icon" aria-label="About this preview">
            <Info />
          </Button>
        </Tooltip>
      </div>
      <div className="preview-label">
        <span>Label</span> {name}{' '}
        {saved && (
          <span role="status">
            <Check size={14} /> Applied
          </span>
        )}
      </div>
    </div>
  )
}

function FeedbackExamples() {
  const [mode, setMode] = useState('Error')
  return (
    <div className="control-content">
      <div className="preview-head">
        <h3>Feedback states</h3>
        <Dropdown
          label="Example state"
          trigger={
            <Button>
              {mode}
              <ChevronDown />
            </Button>
          }
          items={['Loading', 'Empty', 'Error', 'Success'].map((value) => ({
            label: value,
            onSelect: () => setMode(value),
            checked: mode === value,
          }))}
        />
      </div>
      {mode === 'Loading' ? (
        <div className="skeleton-group">
          <Skeleton label="Loading preview" width="65%" />
          <Skeleton width="42%" />
        </div>
      ) : mode === 'Empty' ? (
        <Feedback kind="empty" title="No items to display" description="The example list is empty." />
      ) : mode === 'Error' ? (
        <Feedback
          kind="error"
          title="Preview could not load"
          description="Retry to see the successful state."
          action={<Button onClick={() => setMode('Success')}>Retry preview</Button>}
        />
      ) : (
        <Feedback kind="success" title="Preview loaded" description="The example is ready." />
      )}
    </div>
  )
}

export function Specimens({ group, select }: { group: Group; select: (g: Group) => void }) {
  return (
    <section id="components" className="section" aria-labelledby="components-heading">
      <h2 id="components-heading">Components</h2>
      <div className="spec-card component-card">
        <div aria-label="Component categories" role="group" className="component-tabs">
          {groups.map((g) => (
            <button key={g} aria-pressed={group === g} onClick={() => select(g)}>
              {g}
            </button>
          ))}
        </div>
        {group === 'Controls' ? (
          <Controls />
        ) : group === 'Feedback' ? (
          <FeedbackExamples />
        ) : (
          <div className="control-content">
            <h3>Monitor state reference</h3>
            <Table caption="Monitor state definitions">
              <thead>
                <tr>
                  <th>Indicator</th>
                  <th>Meaning</th>
                </tr>
              </thead>
              <tbody>
                {states.map((state, i) => (
                  <tr key={state}>
                    <td>
                      <StatusIndicator state={state} />
                    </td>
                    <td>{descriptions[i]}</td>
                  </tr>
                ))}
              </tbody>
            </Table>
          </div>
        )}
      </div>
    </section>
  )
}
