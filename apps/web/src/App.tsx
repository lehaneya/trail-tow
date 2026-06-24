import { useEffect, useState, type FormEvent } from 'react'
import './App.css'
import {
  ApiError,
  apiRequest,
  clearSession,
  getSession,
  logout,
  saveSession,
  type AuthSession,
  type OperatorCapability,
  type OperatorProfile,
} from './api'

const capabilityOptions: { value: OperatorCapability; label: string; group: string }[] = [
  { value: 'RECOVER_MOTORCYCLE', label: 'Motorcycles', group: 'Vehicles recovered' },
  { value: 'RECOVER_ATV', label: 'ATVs', group: 'Vehicles recovered' },
  { value: 'RECOVER_UTV', label: 'UTVs / side-by-sides', group: 'Vehicles recovered' },
  { value: 'RECOVER_FOUR_BY_FOUR', label: '4x4 vehicles', group: 'Vehicles recovered' },
  { value: 'RECOVER_OVERLANDER', label: 'Overland vehicles', group: 'Vehicles recovered' },
  { value: 'RECOVER_HEAVY_EQUIPMENT', label: 'Heavy equipment', group: 'Vehicles recovered' },
  { value: 'HAS_WINCH', label: 'Winch', group: 'Equipment' },
  { value: 'HAS_FLATBED', label: 'Flatbed', group: 'Equipment' },
  { value: 'HAS_TRAILER', label: 'Recovery trailer', group: 'Equipment' },
  { value: 'HAS_OFF_ROAD_RECOVERY_TRUCK', label: 'Off-road recovery truck', group: 'Equipment' },
]

function errorMessage(error: unknown) {
  if (error instanceof ApiError) return error.message
  if (error instanceof Error) return error.message
  return 'Something went wrong. Please try again.'
}

function ResetPassword() {
  const [password, setPassword] = useState('')
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const token = new URLSearchParams(window.location.search).get('token')

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!token) {
      setError('This reset link is missing its token.')
      return
    }

    setBusy(true)
    setError('')
    try {
      await apiRequest<void>(
        '/v1/auth/reset-password',
        { method: 'POST', body: JSON.stringify({ token, password }) },
        false,
      )
      setMessage('Your password has been reset. You can return to sign in.')
    } catch (requestError) {
      setError(errorMessage(requestError))
    } finally {
      setBusy(false)
    }
  }

  return (
    <main className="auth-page">
      <section className="auth-intro">
        <p className="brand-mark">TR</p>
        <p className="eyebrow">TrailRescue operator network</p>
        <h1>Set a new password.</h1>
        <p>Reset links expire after one hour and can only be used once.</p>
      </section>
      <section className="auth-card">
        <h2>Reset password</h2>
        {message ? (
          <div className="success-message">
            <p>{message}</p>
            <a className="primary-button button-link" href="/">Return to sign in</a>
          </div>
        ) : (
          <form onSubmit={submit}>
            <label>
              New password
              <input
                autoComplete="new-password"
                minLength={12}
                onChange={(event) => setPassword(event.target.value)}
                required
                type="password"
                value={password}
              />
            </label>
            {error && <p className="form-error" role="alert">{error}</p>}
            <button className="primary-button" disabled={busy} type="submit">
              {busy ? 'Resetting…' : 'Reset password'}
            </button>
          </form>
        )}
      </section>
    </main>
  )
}

function AuthScreen({ onAuthenticated }: { onAuthenticated: (session: AuthSession) => void }) {
  const [mode, setMode] = useState<'login' | 'register'>('login')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [forgotEmail, setForgotEmail] = useState('')
  const [showForgot, setShowForgot] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setBusy(true)
    setError('')

    try {
      const path = mode === 'login' ? '/v1/auth/login' : '/v1/auth/register'
      const body = mode === 'login'
        ? {
            email: form.get('email'),
            password: form.get('password'),
          }
        : {
            role: 'OPERATOR',
            email: form.get('email'),
            password: form.get('password'),
            fullName: form.get('fullName'),
            phone: form.get('phone'),
            businessName: form.get('businessName'),
            regionCode: form.get('regionCode'),
          }
      const session = await apiRequest<AuthSession>(
        path,
        { method: 'POST', body: JSON.stringify(body) },
        false,
      )
      if (!session.user.roles.includes('OPERATOR')) {
        clearSession()
        throw new Error('This portal is for operator accounts.')
      }
      saveSession(session)
      onAuthenticated(session)
    } catch (requestError) {
      setError(errorMessage(requestError))
    } finally {
      setBusy(false)
    }
  }

  async function requestReset(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      await apiRequest<void>(
        '/v1/auth/forgot-password',
        { method: 'POST', body: JSON.stringify({ email: forgotEmail }) },
        false,
      )
      setNotice('If that account exists, a reset link is on its way.')
    } catch (requestError) {
      setError(errorMessage(requestError))
    } finally {
      setBusy(false)
    }
  }

  return (
    <main className="auth-page">
      <section className="auth-intro">
        <p className="brand-mark">TR</p>
        <p className="eyebrow">TrailRescue operator network</p>
        <h1>Turn recovery capability into dependable trail coverage.</h1>
        <p>
          Set your service capabilities, complete verification, and manage dispatch readiness from one place.
        </p>
        <div className="auth-points">
          <span>Clear readiness checks</span>
          <span>Operator-controlled availability</span>
          <span>Built for off-road recovery</span>
        </div>
      </section>

      <section className="auth-card">
        {showForgot ? (
          <>
            <button className="text-button back-button" onClick={() => setShowForgot(false)} type="button">
              ← Back to sign in
            </button>
            <p className="eyebrow">Account recovery</p>
            <h2>Reset your password</h2>
            <p className="muted">Enter the email used for your operator account.</p>
            <form onSubmit={requestReset}>
              <label>
                Email
                <input
                  autoComplete="email"
                  onChange={(event) => setForgotEmail(event.target.value)}
                  required
                  type="email"
                  value={forgotEmail}
                />
              </label>
              {notice && <p className="success-message">{notice}</p>}
              {error && <p className="form-error" role="alert">{error}</p>}
              <button className="primary-button" disabled={busy} type="submit">
                {busy ? 'Sending…' : 'Send reset link'}
              </button>
            </form>
          </>
        ) : (
          <>
            <div className="auth-tabs" aria-label="Account action">
              <button className={mode === 'login' ? 'active' : ''} onClick={() => setMode('login')} type="button">
                Sign in
              </button>
              <button className={mode === 'register' ? 'active' : ''} onClick={() => setMode('register')} type="button">
                Create account
              </button>
            </div>
            <p className="eyebrow">{mode === 'login' ? 'Welcome back' : 'Operator onboarding'}</p>
            <h2>{mode === 'login' ? 'Sign in to your portal' : 'Create your business account'}</h2>
            <form onSubmit={submit}>
              {mode === 'register' && (
                <div className="field-grid">
                  <label>
                    Contact name
                    <input autoComplete="name" maxLength={120} name="fullName" required />
                  </label>
                  <label>
                    Business name
                    <input autoComplete="organization" maxLength={160} name="businessName" required />
                  </label>
                  <label>
                    Phone
                    <input autoComplete="tel" maxLength={32} name="phone" required type="tel" />
                  </label>
                  <label>
                    Region code
                    <input maxLength={16} name="regionCode" placeholder="CA-ON" required />
                  </label>
                </div>
              )}
              <label>
                Email
                <input autoComplete="email" maxLength={320} name="email" required type="email" />
              </label>
              <label>
                Password
                <input
                  autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
                  minLength={mode === 'register' ? 12 : undefined}
                  name="password"
                  required
                  type="password"
                />
              </label>
              {error && <p className="form-error" role="alert">{error}</p>}
              <button className="primary-button" disabled={busy} type="submit">
                {busy ? 'Working…' : mode === 'login' ? 'Sign in' : 'Create operator account'}
              </button>
            </form>
            {mode === 'login' && (
              <button className="text-button" onClick={() => setShowForgot(true)} type="button">
                Forgot your password?
              </button>
            )}
          </>
        )}
      </section>
    </main>
  )
}

function ReadinessItem({ complete, label, detail }: { complete: boolean; label: string; detail: string }) {
  return (
    <div className={`readiness-item ${complete ? 'complete' : ''}`}>
      <span aria-hidden="true">{complete ? '✓' : '○'}</span>
      <div>
        <strong>{label}</strong>
        <p>{detail}</p>
      </div>
    </div>
  )
}

function OperatorDashboard({
  session,
  onSignedOut,
}: {
  session: AuthSession
  onSignedOut: () => void
}) {
  const [profile, setProfile] = useState<OperatorProfile | null>(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState('')

  async function loadProfile() {
    try {
      setError('')
      setProfile(await apiRequest<OperatorProfile>('/v1/operator/profile'))
    } catch (requestError) {
      if (requestError instanceof ApiError && requestError.status === 401) {
        clearSession()
        onSignedOut()
        return
      }
      setError(errorMessage(requestError))
    }
  }

  useEffect(() => {
    let cancelled = false
    apiRequest<OperatorProfile>('/v1/operator/profile')
      .then((loadedProfile) => {
        if (!cancelled) setProfile(loadedProfile)
      })
      .catch((requestError: unknown) => {
        if (cancelled) return
        if (requestError instanceof ApiError && requestError.status === 401) {
          clearSession()
          onSignedOut()
          return
        }
        setError(errorMessage(requestError))
      })

    return () => {
      cancelled = true
    }
  }, [onSignedOut])

  async function saveProfile(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setBusy('profile')
    setError('')
    setNotice('')
    try {
      const updated = await apiRequest<OperatorProfile>('/v1/operator/profile', {
        method: 'PUT',
        body: JSON.stringify({
          businessName: form.get('businessName'),
          contactName: form.get('contactName'),
          phone: form.get('phone'),
          regionCode: form.get('regionCode'),
        }),
      })
      setProfile(updated)
      setNotice('Business profile saved.')
    } catch (requestError) {
      setError(errorMessage(requestError))
    } finally {
      setBusy('')
    }
  }

  async function saveCapabilities(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const capabilities = form.getAll('capabilities')
    setBusy('capabilities')
    setError('')
    setNotice('')
    try {
      const updated = await apiRequest<OperatorProfile>('/v1/operator/capabilities', {
        method: 'PUT',
        body: JSON.stringify({
          capabilities,
          maxRecoveryDistanceKmFromTrailhead: Number(form.get('distance')),
          baseRateCentsPerHour: Math.round(Number(form.get('hourlyRate')) * 100),
          currency: form.get('currency'),
        }),
      })
      setProfile(updated)
      setNotice('Recovery capabilities saved.')
    } catch (requestError) {
      setError(errorMessage(requestError))
    } finally {
      setBusy('')
    }
  }

  async function toggleAvailability() {
    if (!profile) return
    const nextStatus = profile.availabilityStatus === 'ONLINE' ? 'OFFLINE' : 'ONLINE'
    setBusy('availability')
    setError('')
    try {
      setProfile(await apiRequest<OperatorProfile>('/v1/operator/availability', {
        method: 'PUT',
        body: JSON.stringify({ status: nextStatus }),
      }))
    } catch (requestError) {
      setError(errorMessage(requestError))
    } finally {
      setBusy('')
    }
  }

  async function signOut() {
    await logout()
    onSignedOut()
  }

  if (!profile) {
    return (
      <main className="loading-page">
        <p className="brand-mark">TR</p>
        <p>{error || 'Loading operator portal…'}</p>
        {error && <button className="primary-button" onClick={() => void loadProfile()}>Try again</button>}
      </main>
    )
  }

  const approvalLabel = profile.verificationStatus === 'APPROVED'
    ? 'Approved'
    : profile.verificationStatus === 'PENDING'
      ? 'Approval pending'
      : profile.verificationStatus.toLowerCase()

  return (
    <main className="portal-shell">
      <aside className="portal-sidebar">
        <div>
          <p className="brand-mark small">TR</p>
          <p className="eyebrow">Operator portal</p>
          <h1>{profile.businessName}</h1>
        </div>
        <nav>
          <a className="active" href="#overview">Overview</a>
          <a href="#business">Business profile</a>
          <a href="#capabilities">Capabilities</a>
        </nav>
        <div className="sidebar-account">
          <span>{session.user.email}</span>
          <button className="text-button light" onClick={() => void signOut()} type="button">Sign out</button>
        </div>
      </aside>

      <section className="portal-content">
        <header className="portal-header" id="overview">
          <div>
            <p className="eyebrow">Readiness overview</p>
            <h2>Complete setup to receive recovery jobs.</h2>
          </div>
          <button
            className={`availability-button ${profile.availabilityStatus === 'ONLINE' ? 'online' : ''}`}
            disabled={busy === 'availability' || (!profile.readiness.readyToGoOnline && profile.availabilityStatus !== 'ONLINE')}
            onClick={() => void toggleAvailability()}
            type="button"
          >
            <span />
            {busy === 'availability' ? 'Updating…' : profile.availabilityStatus}
          </button>
        </header>

        {error && <p className="form-error banner" role="alert">{error}</p>}
        {notice && <p className="success-message banner">{notice}</p>}

        <section className="overview-grid">
          <article className="readiness-card">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Setup status</p>
                <h3>{profile.readiness.readyToGoOnline ? 'Ready for dispatch' : 'Action required'}</h3>
              </div>
              <span className={`status-pill ${profile.verificationStatus.toLowerCase()}`}>{approvalLabel}</span>
            </div>
            <div className="readiness-list">
              <ReadinessItem
                complete={profile.readiness.profileComplete}
                detail="Business and contact details"
                label="Business profile"
              />
              <ReadinessItem
                complete={profile.readiness.capabilitiesComplete}
                detail="Vehicles, equipment, range, and rate"
                label="Recovery capabilities"
              />
              <ReadinessItem
                complete={profile.readiness.approved}
                detail="TrailRescue operator review"
                label="Network approval"
              />
              <ReadinessItem
                complete={profile.readiness.paymentsReady}
                detail="Stripe payouts will be connected next"
                label="Payout account"
              />
            </div>
          </article>
          <article className="dispatch-card">
            <p className="eyebrow">Dispatch status</p>
            <strong>{profile.availabilityStatus === 'ONLINE' ? 'You are visible to dispatch' : 'You are currently offline'}</strong>
            <p>
              {profile.readiness.readyToGoOnline
                ? 'Use the availability control when you are equipped and ready to accept a recovery.'
                : 'Complete every readiness item before going online.'}
            </p>
            <div className="coverage-visual" aria-hidden="true">
              <span className="coverage-ring ring-one" />
              <span className="coverage-ring ring-two" />
              <span className="coverage-dot" />
            </div>
          </article>
        </section>

        <section className="settings-grid">
          <article className="form-panel" id="business">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Step 1</p>
                <h3>Business profile</h3>
              </div>
              <span className="panel-status">{profile.readiness.profileComplete ? 'Complete' : 'Incomplete'}</span>
            </div>
            <form onSubmit={saveProfile}>
              <label>
                Business name
                <input defaultValue={profile.businessName} maxLength={160} name="businessName" required />
              </label>
              <div className="field-grid">
                <label>
                  Contact name
                  <input defaultValue={profile.contactName} maxLength={120} name="contactName" required />
                </label>
                <label>
                  Phone
                  <input defaultValue={profile.phone} maxLength={32} name="phone" required type="tel" />
                </label>
              </div>
              <label>
                Province / state code
                <input defaultValue={profile.regionCode} maxLength={16} name="regionCode" required />
              </label>
              <button className="secondary-button" disabled={busy === 'profile'} type="submit">
                {busy === 'profile' ? 'Saving…' : 'Save business profile'}
              </button>
            </form>
          </article>

          <article className="form-panel wide" id="capabilities">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Step 2</p>
                <h3>Recovery capabilities</h3>
              </div>
              <span className="panel-status">{profile.readiness.capabilitiesComplete ? 'Complete' : 'Incomplete'}</span>
            </div>
            <form onSubmit={saveCapabilities}>
              {['Vehicles recovered', 'Equipment'].map((group) => (
                <fieldset key={group}>
                  <legend>{group}</legend>
                  <div className="check-grid">
                    {capabilityOptions.filter((option) => option.group === group).map((option) => (
                      <label className="check-option" key={option.value}>
                        <input
                          defaultChecked={profile.capabilities.includes(option.value)}
                          name="capabilities"
                          type="checkbox"
                          value={option.value}
                        />
                        <span>{option.label}</span>
                      </label>
                    ))}
                  </div>
                </fieldset>
              ))}
              <div className="field-grid three">
                <label>
                  Max trail distance (km)
                  <input
                    defaultValue={profile.maxRecoveryDistanceKmFromTrailhead ?? ''}
                    max={1000}
                    min={1}
                    name="distance"
                    required
                    type="number"
                  />
                </label>
                <label>
                  Base hourly rate
                  <input
                    defaultValue={profile.baseRateCentsPerHour ? profile.baseRateCentsPerHour / 100 : ''}
                    min={1}
                    name="hourlyRate"
                    required
                    step="0.01"
                    type="number"
                  />
                </label>
                <label>
                  Currency
                  <select defaultValue={profile.currency ?? 'CAD'} name="currency">
                    <option value="CAD">CAD</option>
                    <option value="USD">USD</option>
                  </select>
                </label>
              </div>
              <button className="secondary-button" disabled={busy === 'capabilities'} type="submit">
                {busy === 'capabilities' ? 'Saving…' : 'Save capabilities'}
              </button>
            </form>
          </article>
        </section>
      </section>
    </main>
  )
}

function App() {
  const [session, setSession] = useState<AuthSession | null>(() => getSession())

  if (window.location.pathname === '/reset-password') return <ResetPassword />
  if (!session) return <AuthScreen onAuthenticated={setSession} />
  return <OperatorDashboard onSignedOut={() => setSession(null)} session={session} />
}

export default App
