import { useEffect, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import * as Drawer from '@radix-ui/react-dialog'
import {
  ArrowDownLeft,
  ChevronRight,
  CircleDot,
  FlaskConical,
  Grid2X2,
  Layers3,
  Menu,
  Monitor,
  Moon,
  MousePointer2,
  Palette,
  ScanLine,
  Search,
  Sun,
  Table2,
  Type,
  X,
} from 'lucide-react'
import { Dialog, Input } from './components/ui'
import { Wordmark } from './components/Wordmark'
import { BrandSpecimen, Foundations, TokenInspector } from './Foundations'
import { Specimens, type Group } from './Specimens'
import { tokenStyles } from './tokens'
import { useAppearance, type Appearance } from './theme'
import { previewPath } from './preview'

export { previewPath } from './preview'
const entries = [
  { label: 'Overview', icon: Grid2X2, id: '', group: 'Library' },
  { label: 'Brand identity', icon: ScanLine, id: 'brand', group: 'Foundations' },
  { label: 'Color palette', icon: Palette, id: 'colors', group: 'Foundations' },
  { label: 'Typography', icon: Type, id: 'typography', group: 'Foundations' },
  { label: 'Controls', icon: MousePointer2, id: 'controls', group: 'Components' },
  { label: 'Feedback', icon: CircleDot, id: 'feedback', group: 'Components' },
  { label: 'Data display', icon: Table2, id: 'data', group: 'Components' },
]
const groupIds: Record<Group, string> = {
  Controls: 'controls',
  Feedback: 'feedback',
  'Data display': 'data',
}
function pathFor(id: string) {
  return previewPath + (id ? '#' + id : '')
}

function Rail({
  current,
  choice,
  select,
  close,
}: {
  current: string
  choice: Appearance
  select: (c: Appearance) => void
  close?: () => void
}) {
  return (
    <div className="rail-body">
      <Link className="rail-logo" aria-label="VIGIL library overview" to={previewPath} onClick={close}>
        <Wordmark />
      </Link>
      <nav aria-label="Library navigation">
        {['Library', 'Foundations', 'Components'].map((section) => (
          <div className="nav-group" key={section}>
            <p>{section}</p>
            {entries
              .filter((e) => e.group === section)
              .map(({ id, label, icon: Icon }) => (
                <Link
                  key={id}
                  className={'nav-entry' + (id === current ? ' current' : '')}
                  aria-current={id === current ? 'location' : undefined}
                  to={pathFor(id)}
                  onClick={close}
                >
                  <Icon size={16} />
                  {label}
                </Link>
              ))}
          </div>
        ))}
      </nav>
      <div className="appearance">
        <p>Appearance</p>
        <div className="theme-options" role="group" aria-label="Theme preference">
          {(
            [
              { v: 'light', Icon: Sun },
              { v: 'dark', Icon: Moon },
              { v: 'system', Icon: Monitor },
            ] as const
          ).map(({ v, Icon }) => (
            <button
              key={v}
              aria-label={v + ' theme'}
              aria-pressed={choice === v}
              title={v + ' theme'}
              onClick={() => select(v)}
            >
              <Icon size={16} />
            </button>
          ))}
        </div>
      </div>
    </div>
  )
}

export function App() {
  const { choice, theme, select } = useAppearance()
  const { hash, key } = useLocation()
  const navigate = useNavigate()
  const current = hash.slice(1)
  const [searchOpen, setSearchOpen] = useState(false)
  const [query, setQuery] = useState('')
  const [mobile, setMobile] = useState(false)
  const group: Group =
    current === 'feedback' ? 'Feedback' : current === 'data' ? 'Data display' : 'Controls'
  const matches = entries.filter((e) => e.label.toLowerCase().includes(query.toLowerCase().trim()))
  useEffect(() => {
    document.title = 'Design system · VIGIL'
  }, [])
  useEffect(() => {
    function shortcut(event: KeyboardEvent) {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k' && !event.repeat) {
        event.preventDefault()
        if (!document.querySelector('[role="dialog"]')) {
          setQuery('')
          setSearchOpen(true)
        }
      }
    }
    window.addEventListener('keydown', shortcut)
    return () => window.removeEventListener('keydown', shortcut)
  }, [])
  useEffect(() => {
    const id = ['controls', 'feedback', 'data'].includes(current) ? 'components' : current
    if (!id) {
      window.scrollTo(0, 0)
      return
    }
    const target = document.getElementById(id)
    target?.scrollIntoView({ block: 'start' })
    if (target) {
      target.tabIndex = -1
      target.focus({ preventScroll: true })
    }
  }, [current, key])
  const rail = { current, choice, select }
  return (
    <div className="shell">
      <style>{tokenStyles}</style>
      <a className="skip-link" href="#main">
        Skip to content
      </a>
      <aside className="desktop-rail">
        <Rail {...rail} />
      </aside>
      <div className="workspace">
        <header className="topbar">
          <Drawer.Root open={mobile} onOpenChange={setMobile}>
            <Drawer.Trigger asChild>
              <button className="mobile-menu" aria-label="Open navigation">
                <Menu size={20} />
              </button>
            </Drawer.Trigger>
            <Drawer.Portal>
              <Drawer.Overlay className="vg-dialog-overlay" />
              <Drawer.Content className="mobile-drawer" aria-describedby={undefined}>
                <Drawer.Title className="sr-only">Library navigation</Drawer.Title>
                <Drawer.Close asChild>
                  <button className="drawer-close" aria-label="Close navigation">
                    <X size={18} />
                  </button>
                </Drawer.Close>
                <Rail {...rail} close={() => setMobile(false)} />
              </Drawer.Content>
            </Drawer.Portal>
          </Drawer.Root>
          <div className="crumb">
            <Layers3 size={16} />
            <span>Workspace</span>
            <ChevronRight size={13} />
            <strong>Design system</strong>
          </div>
          <Dialog
            open={searchOpen}
            onOpenChange={(v) => {
              setQuery('')
              setSearchOpen(v)
            }}
            title="Search library"
            description="Find a foundation or component category."
            trigger={
              <button className="search-trigger" aria-label="Search library">
                <Search size={15} />
                <span>Search library</span>
                <kbd>Ctrl K</kbd>
              </button>
            }
          >
            <Input
              label="Search"
              autoComplete="off"
              value={query}
              placeholder="Find a component…"
              onChange={(e) => setQuery(e.target.value)}
            />
            <div className="search-results">
              {matches.map(({ label, id, icon: Icon }) => (
                <button
                  key={id}
                  onClick={() => {
                    setSearchOpen(false)
                    navigate(pathFor(id))
                  }}
                >
                  <Icon />
                  {label}
                  <ArrowDownLeft />
                </button>
              ))}
              {matches.length === 0 && <p role="status">No matches for “{query}”.</p>}
            </div>
          </Dialog>
        </header>
        <main id="main" tabIndex={-1}>
          <div className="page-intro">
            <div>
              <div className="eyebrow">
                <FlaskConical size={13} />
                Internal preview
              </div>
              <h1>Design system</h1>
              <p>The visual foundations and components of the VIGIL interface.</p>
            </div>
            <TokenInspector theme={theme} />
          </div>
          <BrandSpecimen />
          <Foundations theme={theme} />
          <Specimens group={group} select={(g) => navigate(pathFor(groupIds[g]))} />
        </main>
      </div>
    </div>
  )
}
