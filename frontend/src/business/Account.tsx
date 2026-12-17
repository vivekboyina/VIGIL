import { useEffect, useRef, useState, type FormEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, Eye, EyeOff } from 'lucide-react'
import { Link, Navigate, useLocation, useNavigate, useOutletContext } from 'react-router-dom'
import { Wordmark } from '../components/Wordmark'
import { Button, Feedback, Input } from '../components/ui'
import { useAppearance } from '../theme'
import { tokenStyles } from '../tokens'
import { RequestState } from './common'
import { useWorkspace } from './data'
import { PageHeading, ThemeChoices } from './layout'
import type { AuthInput } from './models'
import { ApiError, errorMessage } from './api'
import { useSession } from './session'

export function AuthPage({ register = false }: { register?: boolean }) {
  const appearance = useAppearance()
  const session = useSession()
  const location = useLocation()
  const navigate = useNavigate()
  const target = location.state?.returnTo
  const returnTo = typeof target === 'string' && /^\/(?![/\\])/.test(target) ? target : '/overview'
  const [visible, setVisible] = useState(false)
  const [errors, setErrors] = useState<Partial<AuthInput>>({})
  const [failure, setFailure] = useState('')
  const [pending, setPending] = useState(false)
  const submitting = useRef(false)
  useEffect(() => {
    document.title = register ? 'Create an account · VIGIL' : 'Sign in · VIGIL'
  }, [register])
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitting.current) return
    setFailure('')
    const form = new FormData(event.currentTarget)
    const email = String(form.get('email') ?? '').trim()
    const password = String(form.get('password') ?? '')
    const next: Partial<AuthInput> = {}
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length > 254)
      next.email = 'Enter a valid email address.'
    if (password.trim().length === 0 || password.length < 12 || password.length > 128)
      next.password = 'Use 12 to 128 characters.'
    setErrors(next)
    const field = Object.keys(next)[0]
    if (field) {
      document.getElementById(field)?.focus()
      return
    }
    submitting.current = true
    setPending(true)
    try {
      if (register) {
        const user = await session.api.register({ email, password })
        navigate('/login', { replace: true, state: { registered: true, email: user.email, returnTo } })
      } else {
        await session.signIn({ email, password })
      }
    } catch (error) {
      if (error instanceof ApiError && error.problem?.fieldErrors) setErrors(error.problem.fieldErrors)
      setFailure(errorMessage(error))
    } finally {
      submitting.current = false
      setPending(false)
    }
  }
  if (session.signedIn) return <Navigate to={returnTo} replace />
  return (
    <div className="access-page business">
      <style>{tokenStyles}</style>
      <header className="topbar access-bar">
        <Link to="/overview" aria-label="VIGIL overview">
          <Wordmark />
        </Link>
        <ThemeChoices {...appearance} />
      </header>
      <main className="access-grid">
        <section className="access-form">
          <div className="access-intro">
            <h1>{register ? 'Create an account' : 'Sign in to VIGIL'}</h1>
            <p>
              {register
                ? 'Set up access to your monitoring workspace.'
                : 'Access your monitoring workspace.'}
            </p>
          </div>
          {!register && session.expired && (
            <Feedback
              kind="error"
              title="Your session expired"
              description="Sign in again to continue."
            />
          )}
          {!register && location.state?.registered && (
            <Feedback
              kind="success"
              title="Account created"
              description="Sign in to open your workspace."
            />
          )}
          <form onSubmit={submit} noValidate className="biz-form">
            {failure && (
              <Feedback
                kind="error"
                title={register ? 'Could not create account' : 'Could not sign in'}
                description={failure}
              />
            )}
            <Input
              id="email"
              name="email"
              label="Email address"
              type="email"
              autoComplete={register ? 'email' : 'username'}
              placeholder="you@example.com"
              defaultValue={typeof location.state?.email === 'string' ? location.state.email : undefined}
              error={errors.email}
              maxLength={254}
              required
              onChange={() => setErrors((current) => ({ ...current, email: undefined }))}
            />
            <div className="password-field">
              <Input
                id="password"
                name="password"
                label="Password"
                type={visible ? 'text' : 'password'}
                autoComplete={register ? 'new-password' : 'current-password'}
                hint={register ? 'Use 12 to 128 characters.' : undefined}
                error={errors.password}
                maxLength={128}
                required
                onChange={() => setErrors((current) => ({ ...current, password: undefined }))}
              />
              <Button
                size="icon"
                variant="ghost"
                aria-label={visible ? 'Hide password' : 'Show password'}
                onClick={() => setVisible(!visible)}
              >
                {visible ? <EyeOff /> : <Eye />}
              </Button>
            </div>
            <Button type="submit" variant="primary" busy={pending}>
              {register ? 'Create account' : 'Sign in'}
              <ArrowRight />
            </Button>
          </form>
          <p className="account-switch">
            {register ? 'Already have an account?' : 'New to VIGIL?'}{' '}
            <Link className="data-link" state={{ returnTo }} to={register ? '/login' : '/register'}>
              {register ? 'Sign in' : 'Create an account'}
            </Link>
          </p>
        </section>
        <aside className="access-brand" aria-label="VIGIL">
          <img src={import.meta.env.BASE_URL + 'signal-field.svg'} alt="" />
          <div>
            <img src={import.meta.env.BASE_URL + 'vigil-lockup.svg'} alt="VIGIL" />
            <p>Always watching. Always aware.</p>
          </div>
        </aside>
      </main>
    </div>
  )
}

export function SettingsPage() {
  const appearance = useOutletContext<ReturnType<typeof useAppearance>>()
  const source = useWorkspace()
  const { data, isPending, error, dataUpdatedAt, refetch } = useQuery({
    queryKey: ['workspace', 'profile'],
    queryFn: ({ signal }) => source.profile(signal),
    refetchInterval: false,
  })
  const [notice, setNotice] = useState(false)
  return (
    <>
      <PageHeading title="Settings" description="Account profile and display preferences." />
      <section className="biz-panel settings-panel" aria-labelledby="account-title">
        <header className="panel-head">
          <div>
            <h2 id="account-title">Account</h2>
            <p>Your registered account</p>
          </div>
        </header>
        <RequestState
          pending={isPending}
          error={error}
          updatedAt={dataUpdatedAt}
          retry={() => {
            void refetch()
          }}
        >
          {data && (
            <dl className="settings-values">
              <div>
                <dt>Email address</dt>
                <dd>{data.email}</dd>
              </div>
            </dl>
          )}
        </RequestState>
      </section>
      <section className="biz-panel settings-panel" aria-labelledby="appearance-title">
        <header className="panel-head">
          <div>
            <h2 id="appearance-title">Appearance</h2>
            <p>Choose how VIGIL looks on this device.</p>
          </div>
        </header>
        <div className="settings-controls">
          <ThemeChoices
            choice={appearance.choice}
            text
            select={(value) => {
              appearance.select(value)
              setNotice(true)
            }}
          />
          {notice && <span role="status">Appearance preference saved.</span>}
        </div>
      </section>
    </>
  )
}
