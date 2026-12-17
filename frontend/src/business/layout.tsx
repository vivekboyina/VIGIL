import { useEffect, useState, type ReactNode } from 'react'
import * as Drawer from '@radix-ui/react-dialog'
import {
  Activity,
  ChartNoAxesCombined,
  ChevronRight,
  Grid2X2,
  Layers3,
  LogOut,
  Menu,
  Monitor,
  Moon,
  Settings,
  Siren,
  Sun,
  X,
} from 'lucide-react'
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom'
import { Wordmark } from '../components/Wordmark'
import { previewPath } from '../preview'
import { tokenStyles } from '../tokens'
import { useAppearance, type Appearance } from '../theme'
import { Button } from '../components/ui'
import { useSession } from './session'

const routes = [
  { to: '/overview', name: 'Overview', icon: Grid2X2 },
  { to: '/monitors', name: 'Monitors', icon: Activity },
  { to: '/incidents', name: 'Incidents', icon: Siren },
  { to: '/analytics', name: 'Analytics', icon: ChartNoAxesCombined },
  { to: '/settings', name: 'Settings', icon: Settings },
]
const themes = [
  { value: 'light', Icon: Sun },
  { value: 'dark', Icon: Moon },
  { value: 'system', Icon: Monitor },
] as const

export function ThemeChoices({
  choice,
  select,
  text = false,
}: {
  choice: Appearance
  select: (value: Appearance) => void
  text?: boolean
}) {
  return (
    <div
      className={text ? 'appearance-choices' : 'theme-options'}
      role="group"
      aria-label="Theme preference"
    >
      {themes.map(({ value, Icon }) => (
        <button
          key={value}
          type="button"
          aria-label={value + ' theme'}
          title={value + ' theme'}
          aria-pressed={choice === value}
          onClick={() => select(value)}
        >
          <Icon size={16} />
          {text && value}
        </button>
      ))}
    </div>
  )
}

export function PageHeading({
  title,
  description,
  action,
  children,
}: {
  title: string
  description?: string
  action?: ReactNode
  children?: ReactNode
}) {
  return (
    <header className="biz-heading">
      <div>
        {children}
        <h1 tabIndex={-1} id="page-heading">
          {title}
        </h1>
        {description && <p>{description}</p>}
      </div>
      {action}
    </header>
  )
}

export function BusinessLayout() {
  const appearance = useAppearance()
  const session = useSession()
  const [mobile, setMobile] = useState(false)
  const { pathname } = useLocation()
  const current = routes.find((route) => pathname.startsWith(route.to))
  useEffect(() => {
    document.title = (current?.name ?? 'Page not found') + ' · VIGIL'
    window.scrollTo(0, 0)
    document.getElementById('business-main')?.focus({ preventScroll: true })
  }, [pathname, current])
  const rail = (close?: () => void) => (
    <div className="rail-body">
      <Link to="/overview" className="rail-logo" aria-label="VIGIL overview" onClick={close}>
        <Wordmark />
      </Link>
      <nav aria-label="Workspace navigation">
        <div className="nav-group">
          <p>Workspace</p>
          {routes.map(({ to, name, icon: Icon }) => (
            <NavLink
              key={to}
              to={to}
              onClick={close}
              className={({ isActive }) => 'nav-entry' + (isActive ? ' current' : '')}
            >
              <Icon size={16} />
              {name}
            </NavLink>
          ))}
        </div>
        {import.meta.env.DEV && (
          <div className="nav-group">
            <p>Development</p>
            <Link to={previewPath} className="nav-entry" onClick={close}>
              <Layers3 size={16} />
              Design system
            </Link>
          </div>
        )}
      </nav>
      <div className="appearance">
        <p>Appearance</p>
        <ThemeChoices {...appearance} />
      </div>
    </div>
  )
  return (
    <div className="shell business">
      <style>{tokenStyles}</style>
      <a className="skip-link" href="#business-main">
        Skip to content
      </a>
      <aside className="desktop-rail">{rail()}</aside>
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
                <Drawer.Title className="sr-only">Workspace navigation</Drawer.Title>
                <Drawer.Close asChild>
                  <button className="drawer-close" aria-label="Close navigation">
                    <X size={18} />
                  </button>
                </Drawer.Close>
                {rail(() => setMobile(false))}
              </Drawer.Content>
            </Drawer.Portal>
          </Drawer.Root>
          <div className="crumb">
            <Layers3 size={16} />
            <span>Workspace</span>
            <ChevronRight size={13} />
            <strong>{current?.name ?? 'Page not found'}</strong>
          </div>
          <Button className="workspace-signout" variant="ghost" onClick={session.signOut}>
            <LogOut />
            Sign out
          </Button>
        </header>
        <main id="business-main" tabIndex={-1}>
          <Outlet context={appearance} />
        </main>
      </div>
    </div>
  )
}
