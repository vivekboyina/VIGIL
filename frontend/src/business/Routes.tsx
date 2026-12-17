import { lazy, Suspense, type ReactNode } from 'react'
import { Link, Navigate, Route, Routes } from 'react-router-dom'
import { previewPath } from '../preview'
import { Skeleton } from '../components/ui'
import { WorkspaceProvider } from './data'
import { BusinessLayout, PageHeading } from './layout'
import { Monitors } from './Monitors'
import { AuthPage, SettingsPage } from './Account'
import type { WorkspaceData } from './models'
import { ProtectedRoute, useSession } from './session'
import './business.css'

const DesignPreview = import.meta.env.DEV
  ? lazy(() => import('../App').then((module) => ({ default: module.App })))
  : null
const Overview = lazy(() => import('./Reporting').then((module) => ({ default: module.Overview })))
const MonitorDetails = lazy(() =>
  import('./Reporting').then((module) => ({ default: module.MonitorDetails })),
)
const Incidents = lazy(() => import('./Reporting').then((module) => ({ default: module.Incidents })))
const Analytics = lazy(() => import('./Reporting').then((module) => ({ default: module.Analytics })))

function loading(content: ReactNode) {
  return (
    <Suspense
      fallback={
        <div className="busy-panel" aria-busy="true">
          <Skeleton label="Loading page" width="40%" />
        </div>
      }
    >
      {content}
    </Suspense>
  )
}

export function VigilRoutes({ source }: { source?: WorkspaceData }) {
  const { api } = useSession()
  return (
    <WorkspaceProvider source={source ?? api.workspace}>
      <Routes>
        <Route path="/" element={<Navigate replace to="/overview" />} />
        {DesignPreview && <Route path={previewPath} element={loading(<DesignPreview />)} />}
        <Route path="/login" element={<AuthPage key="login" />} />
        <Route path="/register" element={<AuthPage key="register" register />} />
        <Route element={<ProtectedRoute />}>
          <Route element={<BusinessLayout />}>
            <Route path="/overview" element={loading(<Overview />)} />
            <Route path="/monitors" element={<Monitors />} />
            <Route path="/monitors/:id" element={loading(<MonitorDetails />)} />
            <Route path="/incidents" element={loading(<Incidents />)} />
            <Route path="/analytics" element={loading(<Analytics />)} />
            <Route path="/settings" element={<SettingsPage />} />
            <Route
              path="*"
              element={
                <>
                  <PageHeading
                    title="Page not found"
                    description="This address is outside the VIGIL workspace."
                  />
                  <Link className="data-link" to="/overview">
                    Back to overview
                  </Link>
                </>
              }
            />
          </Route>
        </Route>
      </Routes>
    </WorkspaceProvider>
  )
}
