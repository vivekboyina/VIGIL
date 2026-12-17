import {
  createContext,
  useContext,
  useEffect,
  useState,
  useSyncExternalStore,
  type ReactNode,
} from 'react'
import { useQueryClient, type QueryClient } from '@tanstack/react-query'
import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { ApiError, createApi, type Session } from './api'
import type { AuthInput } from './models'

type SessionAccess = {
  api: ReturnType<typeof createApi>
  signedIn: boolean
  expired: boolean
  signIn: (input: AuthInput) => Promise<void>
  signOut: () => void
}
const SessionContext = createContext<SessionAccess | null>(null)

function createSessionStore(client: QueryClient) {
  let state: { session: Session | null; expired: boolean } = { session: null, expired: false }
  const listeners = new Set<() => void>()
  function replace(session: Session | null, expired = false) {
    state = { session, expired }
    client.clear()
    listeners.forEach((listener) => listener())
  }
  function expire(expected: Session) {
    if (state.session === expected) replace(null, true)
  }
  const api = createApi(() => state.session, expire)
  return {
    api,
    expire,
    snapshot: () => state,
    subscribe: (listener: () => void) => {
      listeners.add(listener)
      return () => {
        listeners.delete(listener)
      }
    },
    async signIn(input: AuthInput) {
      const credentials = await api.login(input)
      if (
        credentials.tokenType !== 'Bearer' ||
        typeof credentials.accessToken !== 'string' ||
        !credentials.accessToken ||
        !Number.isInteger(credentials.expiresIn) ||
        credentials.expiresIn < 1 ||
        credentials.expiresIn > 900
      )
        throw new ApiError(502)
      replace({ token: credentials.accessToken, expiresAt: Date.now() + credentials.expiresIn * 1000 })
    },
    signOut: () => replace(null),
  }
}

export function SessionProvider({ children }: { children: ReactNode }) {
  const client = useQueryClient()
  const [store] = useState(() => createSessionStore(client))
  const { session, expired } = useSyncExternalStore(store.subscribe, store.snapshot)
  useEffect(() => {
    if (!session) return
    const check = () => {
      if (Date.now() >= session.expiresAt) store.expire(session)
    }
    const timer = window.setTimeout(check, Math.max(0, session.expiresAt - Date.now()))
    window.addEventListener('focus', check)
    return () => {
      window.clearTimeout(timer)
      window.removeEventListener('focus', check)
    }
  }, [session, store])

  return (
    <SessionContext.Provider
      value={{
        api: store.api,
        signedIn: !!session,
        expired,
        signIn: store.signIn,
        signOut: store.signOut,
      }}
    >
      {children}
    </SessionContext.Provider>
  )
}

export function useSession() {
  const session = useContext(SessionContext)
  if (!session) throw new Error('Session provider is missing')
  return session
}

export function ProtectedRoute() {
  const { signedIn } = useSession()
  const location = useLocation()
  return signedIn ? (
    <Outlet />
  ) : (
    <Navigate
      to="/login"
      replace
      state={{ returnTo: location.pathname + location.search + location.hash }}
    />
  )
}
