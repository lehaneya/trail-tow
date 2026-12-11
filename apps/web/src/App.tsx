import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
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
import { ActiveJobPanel, type LocationSharingState } from './ActiveJobPanel'
import { AdminEscalationsSection } from './AdminEscalationsSection'
import { AdminJobsSection, type JobFocusRequest } from './AdminJobsSection'
import { JobDetails } from './JobDetails'
import {
  CONCURRENT_UPDATE_MESSAGE,
  OPERATOR_NOT_APPROVED_MESSAGE,
  errorMessage,
  formatDate,
  situationTypeOptions,
  vehicleTypeOptions,
  humanize,
  statusClass,
  type Job,
  type LoadState,
} from './jobShared'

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

type ServiceZone = {
  id: string
  name: string
  geoJson: {
    type: string
    coordinates: unknown
  }
  active: boolean
}

type DispatchOffer = {
  offerId: string
  distanceMeters: number
  sentAt: string
  expiresAt: string
  job: Job
}

type SatelliteMessage = {
  id: string
  provider: string
  providerMessageId: string | null
  sender: string
  recipient: string
  rawBody: string
  parseStatus: string
  parseError: string | null
  parsedLocation: {
    latitude: number
    longitude: number
  } | null
  parseConfidence: number | null
  jobId: string | null
  createdAt: string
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
      if (!session.user.roles.some((role) => role === 'OPERATOR' || role === 'ADMIN')) {
        clearSession()
        throw new Error('This portal is for operator and admin accounts.')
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

function formatDistance(distanceMeters: number) {
  if (distanceMeters < 1000) return `${distanceMeters} m away`
  return `${(distanceMeters / 1000).toFixed(1)} km away`
}

function coordinatesFromZone(zone: ServiceZone) {
  if (zone.geoJson.type !== 'Polygon' || !Array.isArray(zone.geoJson.coordinates)) return ''
  const firstRing = zone.geoJson.coordinates[0]
  if (!Array.isArray(firstRing)) return ''
  return firstRing
    .slice(0, -1)
    .filter((point): point is number[] => Array.isArray(point))
    .map((point) => `${point[0]}, ${point[1]}`)
    .join('\n')
}

function parsePolygonCoordinates(value: string) {
  const points = value
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean)
    .map((line, index) => {
      const parts = line.split(/[\s,]+/).filter(Boolean)
      if (parts.length !== 2) {
        throw new Error(`Line ${index + 1} must contain longitude and latitude.`)
      }
      const longitude = Number(parts[0])
      const latitude = Number(parts[1])
      if (!Number.isFinite(longitude) || longitude < -180 || longitude > 180) {
        throw new Error(`Line ${index + 1} has an invalid longitude.`)
      }
      if (!Number.isFinite(latitude) || latitude < -90 || latitude > 90) {
        throw new Error(`Line ${index + 1} has an invalid latitude.`)
      }
      return [longitude, latitude]
    })

  const distinctPoints = new Set(points.map(([longitude, latitude]) => `${longitude},${latitude}`))
  if (distinctPoints.size < 3) {
    throw new Error('Enter at least three distinct boundary points.')
  }
  const first = points[0]
  const last = points.at(-1)
  if (first[0] !== last?.[0] || first[1] !== last?.[1]) points.push([...first])
  return points
}

const LOCATION_SHARING_INTERVAL_MS = 30_000

type LocationSendResult =
  | { outcome: 'sent'; message: string; sentAt: number; applied: boolean }
  | { outcome: 'skipped' | 'access' | 'denied' | 'unsupported' | 'error'; message: string }

function locationSharingFromResult(current: LocationSharingState, result: LocationSendResult): LocationSharingState {
  switch (result.outcome) {
    case 'sent':
      return { status: 'sent', lastSentAt: result.sentAt, message: '' }
    case 'skipped':
    case 'access':
      return current
    default:
      return { ...current, status: result.outcome, message: result.message }
  }
}

const satelliteParseErrorLabels: Record<string, string> = {
  SENDER_HAS_OPEN_JOB: 'Sender already has an open job',
  RATE_LIMITED: 'Sender rate limited',
}

function describeParseError(parseError: string) {
  return satelliteParseErrorLabels[parseError] ?? humanize(parseError)
}

function satelliteMapUrl(location: NonNullable<SatelliteMessage['parsedLocation']>) {
  return `https://www.openstreetmap.org/?mlat=${encodeURIComponent(location.latitude)}&mlon=${encodeURIComponent(location.longitude)}#map=15/${encodeURIComponent(location.latitude)}/${encodeURIComponent(location.longitude)}`
}

function AdminDashboard({
  session,
  onSignedOut,
}: {
  session: AuthSession
  onSignedOut: () => void
}) {
  const [filter, setFilter] = useState<'FAILED' | 'HELD' | 'ALL'>('FAILED')
  const [createdJobId, setCreatedJobId] = useState<string | null>(null)
  const [jobFocus, setJobFocus] = useState<JobFocusRequest | null>(null)
  const [awaitingDispatchCount, setAwaitingDispatchCount] = useState<number | null>(null)
  const [linkedJob, setLinkedJob] = useState<{ jobId: string; status: string } | null>(null)
  const pendingMessageFocus = useRef<string | null>(null)
  const [messages, setMessages] = useState<SatelliteMessage[]>([])
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [loadState, setLoadState] = useState<LoadState>('loading')
  const [loadError, setLoadError] = useState('')
  const [notice, setNotice] = useState('')
  const [formError, setFormError] = useState('')
  const [busy, setBusy] = useState(false)
  const [accessState, setAccessState] = useState<'allowed' | 'unauthorized' | 'expired'>('allowed')

  const selectedMessage = messages.find((message) => message.id === selectedId) ?? messages[0] ?? null

  const expireSession = useCallback(() => {
    clearSession()
    setAccessState('expired')
  }, [])

  const handleAccessError = useCallback((requestError: unknown) => {
    if (!(requestError instanceof ApiError)) return false
    if (requestError.status === 401) {
      expireSession()
      return true
    }
    if (requestError.status === 403) {
      setAccessState('unauthorized')
      return true
    }
    return false
  }, [expireSession])

  const loadMessages = useCallback(async () => {
    setLoadState('loading')
    setLoadError('')
    setFormError('')
    try {
      const params = new URLSearchParams({ limit: '50' })
      if (filter !== 'ALL') params.set('status', filter)
      const loaded = await apiRequest<SatelliteMessage[]>(`/v1/admin/satellite-messages?${params.toString()}`)
      const focusId = pendingMessageFocus.current
      pendingMessageFocus.current = null
      setMessages(loaded)
      setSelectedId((current) => {
        if (focusId && loaded.some((message) => message.id === focusId)) return focusId
        if (current && loaded.some((message) => message.id === current)) return current
        return loaded[0]?.id ?? null
      })
      if (focusId && !loaded.some((message) => message.id === focusId)) {
        setLoadError('That satellite message is not among the latest 50 messages, so it cannot be shown here.')
      }
      setLoadState(loaded.length ? 'ready' : 'empty')
    } catch (requestError) {
      if (!handleAccessError(requestError)) {
        setLoadError(errorMessage(requestError))
        setLoadState('error')
      }
    }
  }, [filter, handleAccessError])

  useEffect(() => {
    if (accessState !== 'allowed') return
    const timeoutId = window.setTimeout(() => {
      void loadMessages()
    }, 0)
    return () => window.clearTimeout(timeoutId)
  }, [accessState, loadMessages])

  // Look up the linked job's status so a message whose job was cancelled can be relinked to a new job.
  const selectedLinkedJobId = selectedMessage?.jobId ?? null
  useEffect(() => {
    if (!selectedLinkedJobId || accessState !== 'allowed') return
    let stopped = false
    const run = async () => {
      try {
        const job = await apiRequest<{ jobId: string; status: string }>(`/v1/admin/jobs/${encodeURIComponent(selectedLinkedJobId)}`)
        if (!stopped) setLinkedJob({ jobId: selectedLinkedJobId, status: job.status })
      } catch (requestError) {
        if (stopped || handleAccessError(requestError)) return
        // Leave relinking unavailable when the job status cannot be confirmed.
        setLinkedJob({ jobId: selectedLinkedJobId, status: 'UNKNOWN' })
      }
    }
    void run()
    return () => {
      stopped = true
    }
  }, [accessState, handleAccessError, selectedLinkedJobId])

  const linkedJobStatus = selectedLinkedJobId && linkedJob?.jobId === selectedLinkedJobId ? linkedJob.status : null
  const canRelinkSelected = Boolean(selectedLinkedJobId) && linkedJobStatus === 'CANCELLED'

  async function createManualJob(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!selectedMessage || (selectedMessage.jobId && !canRelinkSelected)) return
    const relinking = Boolean(selectedMessage.jobId)

    const form = new FormData(event.currentTarget)
    const latitude = Number(form.get('latitude'))
    const longitude = Number(form.get('longitude'))
    setBusy(true)
    setFormError('')
    setNotice('')
    setCreatedJobId(null)

    try {
      if (!Number.isFinite(latitude) || latitude < -90 || latitude > 90) {
        throw new Error('Latitude must be between -90 and 90.')
      }
      if (!Number.isFinite(longitude) || longitude < -180 || longitude > 180) {
        throw new Error('Longitude must be between -180 and 180.')
      }

      const updated = await apiRequest<SatelliteMessage>(
        `/v1/admin/satellite-messages/${selectedMessage.id}/create-job`,
        {
          method: 'POST',
          body: JSON.stringify({
            latitude,
            longitude,
            vehicleType: form.get('vehicleType'),
            situationType: form.get('situationType'),
            notes: String(form.get('notes') ?? '').trim() || null,
          }),
        },
      )
      setMessages((current) => current.map((message) => message.id === updated.id ? updated : message))
      setSelectedId(updated.id)
      setNotice(relinking
        ? 'A new job was created from this message and the message was relinked to it. It is now awaiting admin dispatch confirmation in the Jobs section.'
        : 'Manual satellite job created. It is now awaiting admin dispatch confirmation in the Jobs section.')
      setCreatedJobId(updated.jobId)
      if (updated.jobId) focusJob(updated.jobId, false)
    } catch (requestError) {
      if (requestError instanceof Error && !(requestError instanceof ApiError)) {
        setFormError(requestError.message)
      } else if (requestError instanceof ApiError && requestError.code === 'CONCURRENT_UPDATE') {
        await loadMessages()
        setFormError(CONCURRENT_UPDATE_MESSAGE)
      } else if (requestError instanceof ApiError && requestError.code === 'SATELLITE_MESSAGE_JOB_EXISTS') {
        await loadMessages()
        setFormError('This message is already linked to an active job (someone else may have just created one). The message list was refreshed.')
      } else if (!handleAccessError(requestError)) {
        setFormError(errorMessage(requestError))
      }
    } finally {
      setBusy(false)
    }
  }

  function focusJob(jobId: string, scroll = true) {
    setJobFocus((current) => ({ jobId, nonce: (current?.nonce ?? 0) + 1 }))
    if (scroll) document.getElementById('job-detail')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }

  function showAwaitingDispatch() {
    setJobFocus((current) => ({ jobId: null, nonce: (current?.nonce ?? 0) + 1 }))
    document.getElementById('jobs')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }

  function focusSatelliteMessage(messageId: string) {
    pendingMessageFocus.current = messageId
    setSelectedId(messageId)
    setNotice('')
    setFormError('')
    if (filter !== 'ALL') {
      setFilter('ALL')
    } else {
      void loadMessages()
    }
    document.getElementById('message-detail')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }

  async function signOut() {
    await logout()
    onSignedOut()
  }

  if (accessState === 'expired') {
    return (
      <main className="loading-page state-page">
        <p className="brand-mark">TR</p>
        <h1>Session expired</h1>
        <p>Your sign-in session could not be refreshed. Sign in again to continue.</p>
        <button className="primary-button" onClick={onSignedOut} type="button">Return to sign in</button>
      </main>
    )
  }

  if (accessState === 'unauthorized') {
    return (
      <main className="loading-page state-page">
        <p className="brand-mark">TR</p>
        <h1>Admin access required</h1>
        <p>This account is not authorized to use the admin console.</p>
        <button className="primary-button" onClick={() => void signOut()} type="button">Sign out</button>
      </main>
    )
  }

  return (
    <main className="portal-shell">
      <aside className="portal-sidebar">
        <div>
          <p className="brand-mark small">TR</p>
          <p className="eyebrow">Admin console</p>
          <h1>Operations</h1>
        </div>
        <nav aria-label="Admin sections">
          <a className="active" href="#escalations">Escalations</a>
          <a href="#satellite-log">Satellite log</a>
          <a href="#message-detail">Review detail</a>
          <a href="#manual-recovery">Manual recovery</a>
          <a href="#jobs">Jobs</a>
          <a href="#job-detail">Job detail</a>
        </nav>
        <div className="sidebar-account">
          <span>{session.user.email}</span>
          <button className="text-button light" onClick={() => void signOut()} type="button">Sign out</button>
        </div>
      </aside>

      <section className="portal-content admin-content">
        <AdminEscalationsSection
          awaitingDispatchCount={awaitingDispatchCount}
          handleAccessError={handleAccessError}
          onOpenAwaitingDispatch={showAwaitingDispatch}
          onOpenJob={(jobId) => focusJob(jobId)}
          onOpenSatelliteMessage={focusSatelliteMessage}
        />

        <header className="portal-header" id="satellite-log">
          <div>
            <p className="eyebrow">Satellite operations</p>
            <h2>Review inbound satellite SMS and recover failed parses.</h2>
          </div>
          <button className="secondary-button" disabled={loadState === 'loading'} onClick={() => void loadMessages()} type="button">
            {loadState === 'loading' ? 'Refreshing…' : 'Refresh'}
          </button>
        </header>

        {loadError && <p className="form-error banner" role="alert">{loadError}</p>}
        <div aria-live="polite">
          {notice && (
            <div className="success-message banner">
              <p>{notice}</p>
              {createdJobId && (
                <button className="text-button" onClick={() => focusJob(createdJobId)} type="button">
                  Review and dispatch the new job
                </button>
              )}
            </div>
          )}
        </div>

        <section className="admin-grid">
          <article className="form-panel message-log-panel">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Inbound log</p>
                <h3>Satellite messages</h3>
              </div>
              <div className="filter-tabs three" role="group" aria-label="Satellite message filter">
                {(['FAILED', 'HELD', 'ALL'] as const).map((option) => (
                  <button
                    aria-pressed={filter === option}
                    className={filter === option ? 'active' : ''}
                    key={option}
                    onClick={() => setFilter(option)}
                    type="button"
                  >
                    {humanize(option)}
                  </button>
                ))}
              </div>
            </div>

            {loadState === 'loading' && <p className="inline-state" role="status">Loading satellite messages…</p>}
            {loadState === 'empty' && (
              <div className="inline-state empty-state">
                <strong>No satellite messages</strong>
                <p>
                  {filter === 'FAILED'
                    ? 'There are no failed satellite parses in the current queue.'
                    : filter === 'HELD'
                      ? 'No satellite messages are held for sender limits.'
                      : 'No satellite messages were returned.'}
                </p>
              </div>
            )}
            {loadState === 'error' && (
              <div className="inline-state error-state" role="alert">
                <p>Satellite messages could not be loaded.</p>
                <button className="text-button" onClick={() => void loadMessages()} type="button">Retry now</button>
              </div>
            )}

            {messages.length > 0 && (
              <div className="satellite-message-list">
                {messages.map((message) => (
                  <button
                    className={`satellite-message-row ${selectedMessage?.id === message.id ? 'selected' : ''}`}
                    key={message.id}
                    onClick={() => {
                      setSelectedId(message.id)
                      setFormError('')
                      setNotice('')
                    }}
                    type="button"
                  >
                    <span className={`status-pill ${statusClass(message.parseStatus)}`}>{humanize(message.parseStatus)}</span>
                    <strong>{message.sender || 'Unknown sender'}</strong>
                    <span>{formatDate(message.createdAt)}</span>
                    <p>
                      {message.parseStatus === 'HELD' && message.parseError ? `${describeParseError(message.parseError)} · ` : ''}
                      {message.rawBody || 'No message body'}
                    </p>
                  </button>
                ))}
              </div>
            )}
          </article>

          <article className="form-panel detail-panel" id="message-detail">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Review detail</p>
                <h3>Message inspection</h3>
              </div>
              {selectedMessage && <span className={`status-pill ${statusClass(selectedMessage.parseStatus)}`}>{humanize(selectedMessage.parseStatus)}</span>}
            </div>

            {!selectedMessage && <p className="inline-state">Select a satellite message to inspect its raw body and parse result.</p>}
            {selectedMessage && (
              <div className="satellite-detail">
                <dl className="detail-grid">
                  <div>
                    <dt>Provider</dt>
                    <dd>{selectedMessage.provider}</dd>
                  </div>
                  <div>
                    <dt>Message SID</dt>
                    <dd>{selectedMessage.providerMessageId ?? 'Not provided'}</dd>
                  </div>
                  <div>
                    <dt>Sender</dt>
                    <dd>{selectedMessage.sender}</dd>
                  </div>
                  <div>
                    <dt>Recipient</dt>
                    <dd>{selectedMessage.recipient}</dd>
                  </div>
                  <div>
                    <dt>Received</dt>
                    <dd>{formatDate(selectedMessage.createdAt)}</dd>
                  </div>
                  <div>
                    <dt>Confidence</dt>
                    <dd>{selectedMessage.parseConfidence == null ? 'Not available' : `${Math.round(selectedMessage.parseConfidence * 100)}%`}</dd>
                  </div>
                </dl>

                <div className="raw-message">
                  <strong>Raw body</strong>
                  <p>{selectedMessage.rawBody || 'No message body was received.'}</p>
                </div>

                <div className="parse-result">
                  <strong>Parse result</strong>
                  {selectedMessage.parseError && <p className="form-error">{describeParseError(selectedMessage.parseError)}</p>}
                  {selectedMessage.parseStatus === 'HELD' && !selectedMessage.jobId && (
                    <p className="muted">
                      Held messages are not turned into jobs automatically. Review the sender's history, then create a manual job below if a new rescue is needed.
                    </p>
                  )}
                  {selectedMessage.parsedLocation ? (
                    <p>
                      {selectedMessage.parsedLocation.latitude.toFixed(5)}, {selectedMessage.parsedLocation.longitude.toFixed(5)}
                      {' '}
                      <a href={satelliteMapUrl(selectedMessage.parsedLocation)} rel="noreferrer" target="_blank">Open map</a>
                    </p>
                  ) : (
                    <p className="muted">No coordinates are attached to this message.</p>
                  )}
                  {selectedMessage.jobId && (
                    <p className="linked-job">
                      Linked job: {selectedMessage.jobId}
                      {linkedJobStatus && linkedJobStatus !== 'UNKNOWN' ? ` (${humanize(linkedJobStatus)})` : ''}{' '}
                      <button className="text-button" onClick={() => focusJob(selectedMessage.jobId!)} type="button">
                        Open in Jobs
                      </button>
                    </p>
                  )}
                </div>
              </div>
            )}
          </article>
        </section>

        <section className="manual-recovery-grid" id="manual-recovery">
          <article className="form-panel wide">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Manual recovery</p>
                <h3>Create job from failed or held message</h3>
              </div>
              <span className="panel-status">
                {selectedMessage?.jobId ? (canRelinkSelected ? 'Linked job cancelled' : 'Linked') : 'Admin action'}
              </span>
            </div>

            {!selectedMessage && <p className="inline-state">Select a failed or held satellite message before creating a manual job.</p>}
            {selectedMessage?.jobId && !canRelinkSelected && (
              <div className="inline-state empty-state">
                <strong>Job already created</strong>
                <p>
                  {linkedJobStatus === null
                    ? 'Checking the linked job status…'
                    : linkedJobStatus === 'UNKNOWN'
                      ? 'This satellite message is linked to a rescue job whose status could not be confirmed. Reload to check again.'
                      : `This satellite message is linked to a rescue job (${humanize(linkedJobStatus)}).`}
                </p>
                {formError && <p className="form-error" role="alert">{formError}</p>}
              </div>
            )}
            {selectedMessage && canRelinkSelected && (
              <p className="field-help warning-note">
                The linked job was cancelled and the sender may still need help. Creating a new job relinks this message to it; the new job will wait for admin dispatch.
              </p>
            )}
            {selectedMessage && (!selectedMessage.jobId || canRelinkSelected) && (
              <form key={`${selectedMessage.id}-${selectedMessage.jobId ?? 'none'}`} onSubmit={createManualJob}>
                <div className="field-grid">
                  <label>
                    Latitude
                    <input
                      defaultValue={selectedMessage.parsedLocation?.latitude ?? ''}
                      max={90}
                      min={-90}
                      name="latitude"
                      required
                      step="0.000001"
                      type="number"
                    />
                  </label>
                  <label>
                    Longitude
                    <input
                      defaultValue={selectedMessage.parsedLocation?.longitude ?? ''}
                      max={180}
                      min={-180}
                      name="longitude"
                      required
                      step="0.000001"
                      type="number"
                    />
                  </label>
                </div>
                <div className="field-grid">
                  <label>
                    Vehicle type
                    <select defaultValue="OTHER" name="vehicleType">
                      {vehicleTypeOptions.map((option) => (
                        <option key={option} value={option}>{humanize(option)}</option>
                      ))}
                    </select>
                  </label>
                  <label>
                    Situation type
                    <select defaultValue="OTHER" name="situationType">
                      {situationTypeOptions.map((option) => (
                        <option key={option} value={option}>{humanize(option)}</option>
                      ))}
                    </select>
                  </label>
                </div>
                <label>
                  Admin notes
                  <textarea
                    defaultValue={selectedMessage.rawBody ? `Manual satellite recovery: ${selectedMessage.rawBody}`.slice(0, 255) : 'Created manually from failed satellite message.'}
                    maxLength={255}
                    name="notes"
                    required
                    rows={4}
                  />
                </label>
                {formError && <p className="form-error" role="alert">{formError}</p>}
                <button className="secondary-button" disabled={busy} type="submit">
                  {busy ? 'Creating job…' : selectedMessage.jobId ? 'Create new job from this message' : 'Create manual job'}
                </button>
              </form>
            )}
          </article>
        </section>

        <AdminJobsSection
          focusRequest={jobFocus}
          handleAccessError={handleAccessError}
          onAwaitingCountChange={setAwaitingDispatchCount}
        />
      </section>
    </main>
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
  const [profileError, setProfileError] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState('')
  const [accessState, setAccessState] = useState<'allowed' | 'unauthorized' | 'expired'>('allowed')
  const [online, setOnline] = useState(() => navigator.onLine)
  const [zones, setZones] = useState<ServiceZone[]>([])
  const [zonesState, setZonesState] = useState<LoadState>('loading')
  const [zonesError, setZonesError] = useState('')
  const [zoneName, setZoneName] = useState('')
  const [zoneCoordinates, setZoneCoordinates] = useState('')
  const [zoneActive, setZoneActive] = useState(true)
  const [editingZoneId, setEditingZoneId] = useState<string | null>(null)
  const [zoneValidation, setZoneValidation] = useState('')
  const [locationState, setLocationState] = useState<'idle' | 'capturing' | 'saved' | 'error'>('idle')
  const [locationMessage, setLocationMessage] = useState('')
  const [offer, setOffer] = useState<DispatchOffer | null>(null)
  const [offerState, setOfferState] = useState<LoadState>('loading')
  const [offerError, setOfferError] = useState('')
  const [offerAction, setOfferAction] = useState<'accept' | 'decline' | ''>('')
  const [offerActionError, setOfferActionError] = useState('')
  const [declineReason, setDeclineReason] = useState('')
  const [activeJob, setActiveJob] = useState<Job | null>(null)
  const [activeJobState, setActiveJobState] = useState<LoadState>('loading')
  const [activeJobError, setActiveJobError] = useState('')
  const [clock, setClock] = useState(() => Date.now())
  const offerRequestInFlight = useRef(false)
  const activeJobRequestInFlight = useRef(false)
  // Incremented whenever a job action changes the active job locally, so a poll that started
  // before the action cannot overwrite the newer state with a stale response.
  const activeJobRevision = useRef(0)
  const locationRequestInFlight = useRef(false)
  const [locationSharing, setLocationSharing] = useState<LocationSharingState>({
    status: 'idle',
    lastSentAt: null,
    message: '',
  })

  const expireSession = useCallback(() => {
    clearSession()
    setAccessState('expired')
  }, [])

  const handleAccessError = useCallback((requestError: unknown) => {
    if (!(requestError instanceof ApiError)) return false
    if (requestError.status === 401) {
      expireSession()
      return true
    }
    // An unapproved operator still has portal access; callers show the account message inline.
    if (requestError.status === 403 && requestError.code !== 'OPERATOR_NOT_APPROVED') {
      setAccessState('unauthorized')
      return true
    }
    return false
  }, [expireSession])

  const loadProfile = useCallback(async () => {
    try {
      setProfileError('')
      setProfile(await apiRequest<OperatorProfile>('/v1/operator/profile'))
    } catch (requestError) {
      if (!handleAccessError(requestError)) setProfileError(errorMessage(requestError))
    }
  }, [handleAccessError])

  const loadZones = useCallback(async () => {
    setZonesState('loading')
    setZonesError('')
    try {
      const loadedZones = await apiRequest<ServiceZone[]>('/v1/operator/service-zones')
      setZones(loadedZones)
      setZonesState(loadedZones.length ? 'ready' : 'empty')
    } catch (requestError) {
      if (!handleAccessError(requestError)) {
        setZonesError(errorMessage(requestError))
        setZonesState('error')
      }
    }
  }, [handleAccessError])

  const pollOffer = useCallback(async () => {
    if (offerRequestInFlight.current || !navigator.onLine) return
    offerRequestInFlight.current = true
    try {
      const currentOffer = await apiRequest<DispatchOffer | undefined>('/v1/operator/job-offers/current')
      setOffer(currentOffer ?? null)
      setOfferState(currentOffer ? 'ready' : 'empty')
      setOfferError('')
    } catch (requestError) {
      if (!handleAccessError(requestError)) {
        setOfferError(errorMessage(requestError))
        setOfferState((current) => current === 'ready' ? current : 'error')
      }
    } finally {
      offerRequestInFlight.current = false
    }
  }, [handleAccessError])

  const pollActiveJob = useCallback(async () => {
    if (activeJobRequestInFlight.current || !navigator.onLine) return
    activeJobRequestInFlight.current = true
    const revision = activeJobRevision.current
    try {
      const job = await apiRequest<Job>('/v1/operator/jobs/active')
      if (revision !== activeJobRevision.current) return
      setActiveJob(job)
      setActiveJobState('ready')
      setActiveJobError('')
    } catch (requestError) {
      if (revision !== activeJobRevision.current) return
      if (requestError instanceof ApiError && requestError.status === 404 && requestError.code === 'ACTIVE_JOB_NOT_FOUND') {
        setActiveJob(null)
        setActiveJobState('empty')
        setActiveJobError('')
      } else if (!handleAccessError(requestError)) {
        setActiveJobError(errorMessage(requestError))
        setActiveJobState((current) => current === 'ready' ? current : 'error')
      }
    } finally {
      activeJobRequestInFlight.current = false
    }
  }, [handleAccessError])

  // Single geolocation + upload path shared by the manual button and automatic job tracking.
  const sendCurrentLocation = useCallback(async (): Promise<LocationSendResult> => {
    if (locationRequestInFlight.current) return { outcome: 'skipped', message: '' }
    if (!navigator.geolocation) {
      return { outcome: 'unsupported', message: 'This browser does not support location access.' }
    }
    if (!navigator.onLine) {
      return { outcome: 'error', message: 'You are offline. Reconnect before updating your dispatch location.' }
    }

    locationRequestInFlight.current = true
    try {
      let position: GeolocationPosition
      try {
        position = await new Promise<GeolocationPosition>((resolve, reject) => {
          navigator.geolocation.getCurrentPosition(resolve, reject, {
            enableHighAccuracy: true,
            maximumAge: 0,
            timeout: 15000,
          })
        })
      } catch (locationError) {
        const geoError = locationError as GeolocationPositionError
        if (geoError.code === geoError.PERMISSION_DENIED) {
          return {
            outcome: 'denied',
            message: 'Location permission was denied. Allow location access in your browser and try again.',
          }
        }
        return {
          outcome: 'error',
          message: geoError.code === geoError.TIMEOUT
            ? 'Location capture timed out. Move to an area with a clearer signal and retry.'
            : 'Your current location could not be determined. Please retry.',
        }
      }

      try {
        // applied=false means the server already holds a newer fix; the send still succeeded.
        const response = await apiRequest<{ applied?: boolean } | undefined>('/v1/operator/location', {
          method: 'PUT',
          body: JSON.stringify({
            latitude: position.coords.latitude,
            longitude: position.coords.longitude,
            accuracyMeters: position.coords.accuracy,
            capturedAt: new Date(position.timestamp).toISOString(),
          }),
        })
        return { outcome: 'sent', message: '', sentAt: Date.now(), applied: response?.applied !== false }
      } catch (requestError) {
        if (requestError instanceof ApiError && requestError.code === 'OPERATOR_NOT_APPROVED') {
          return { outcome: 'error', message: OPERATOR_NOT_APPROVED_MESSAGE }
        }
        if (handleAccessError(requestError)) return { outcome: 'access', message: '' }
        return { outcome: 'error', message: errorMessage(requestError) }
      }
    } finally {
      locationRequestInFlight.current = false
    }
  }, [handleAccessError])

  const refreshActiveJob = useCallback(async () => {
    await pollActiveJob()
  }, [pollActiveJob])

  const updateActiveJob = useCallback((job: Job) => {
    activeJobRevision.current += 1
    setActiveJob(job)
    setActiveJobState('ready')
    setActiveJobError('')
  }, [])

  const closeActiveJob = useCallback(() => {
    activeJobRevision.current += 1
    setActiveJob(null)
    setActiveJobState('empty')
    setActiveJobError('')
    void loadProfile()
  }, [loadProfile])

  useEffect(() => {
    const updateOnlineState = () => setOnline(navigator.onLine)
    window.addEventListener('online', updateOnlineState)
    window.addEventListener('offline', updateOnlineState)
    return () => {
      window.removeEventListener('online', updateOnlineState)
      window.removeEventListener('offline', updateOnlineState)
    }
  }, [])

  useEffect(() => {
    const timeoutId = window.setTimeout(() => {
      void loadProfile()
      void loadZones()
    }, 0)
    return () => window.clearTimeout(timeoutId)
  }, [loadProfile, loadZones])

  useEffect(() => {
    if (accessState !== 'allowed') return
    let stopped = false
    let timeoutId: number | undefined
    const run = async () => {
      await pollOffer()
      if (!stopped) timeoutId = window.setTimeout(run, 3000)
    }
    void run()
    return () => {
      stopped = true
      if (timeoutId) window.clearTimeout(timeoutId)
    }
  }, [accessState, online, pollOffer])

  useEffect(() => {
    if (accessState !== 'allowed') return
    let stopped = false
    let timeoutId: number | undefined
    const run = async () => {
      await pollActiveJob()
      if (!stopped) timeoutId = window.setTimeout(run, 5000)
    }
    void run()
    return () => {
      stopped = true
      if (timeoutId) window.clearTimeout(timeoutId)
    }
  }, [accessState, online, pollActiveJob])

  const needsClock = Boolean(offer) || Boolean(activeJob)
  useEffect(() => {
    if (!needsClock) return
    const intervalId = window.setInterval(() => setClock(Date.now()), 1000)
    return () => window.clearInterval(intervalId)
  }, [needsClock])

  const locationSharingActive = accessState === 'allowed'
    && online
    && locationSharing.status !== 'denied'
    && locationSharing.status !== 'unsupported'
    && (activeJob?.status === 'ACCEPTED' || activeJob?.status === 'EN_ROUTE')

  useEffect(() => {
    if (!locationSharingActive) return
    let stopped = false
    let timeoutId: number | undefined
    const run = async () => {
      const result = await sendCurrentLocation()
      if (stopped) return
      setLocationSharing((current) => locationSharingFromResult(current, result))
      timeoutId = window.setTimeout(run, LOCATION_SHARING_INTERVAL_MS)
    }
    void run()
    return () => {
      stopped = true
      if (timeoutId) window.clearTimeout(timeoutId)
    }
  }, [locationSharingActive, sendCurrentLocation])

  async function saveProfile(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setBusy('profile')
    setProfileError('')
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
      if (!handleAccessError(requestError)) setProfileError(errorMessage(requestError))
    } finally {
      setBusy('')
    }
  }

  async function saveCapabilities(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const capabilities = form.getAll('capabilities')
    setBusy('capabilities')
    setProfileError('')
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
      if (!handleAccessError(requestError)) setProfileError(errorMessage(requestError))
    } finally {
      setBusy('')
    }
  }

  async function toggleAvailability() {
    if (!profile) return
    const nextStatus = profile.availabilityStatus === 'OFFLINE' ? 'ONLINE' : 'OFFLINE'
    setBusy('availability')
    setProfileError('')
    try {
      setProfile(await apiRequest<OperatorProfile>('/v1/operator/availability', {
        method: 'PUT',
        body: JSON.stringify({ status: nextStatus }),
      }))
    } catch (requestError) {
      if (!handleAccessError(requestError)) setProfileError(errorMessage(requestError))
    } finally {
      setBusy('')
    }
  }

  function resetZoneForm() {
    setEditingZoneId(null)
    setZoneName('')
    setZoneCoordinates('')
    setZoneActive(true)
    setZoneValidation('')
  }

  function editZone(zone: ServiceZone) {
    const coordinates = coordinatesFromZone(zone)
    setEditingZoneId(zone.id)
    setZoneName(zone.name)
    setZoneActive(zone.active)
    setZoneCoordinates(coordinates)
    setZoneValidation(coordinates ? '' : 'Only Polygon service zones can be edited with this coordinate editor.')
    document.querySelector('#service-zone-form')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }

  async function saveZone(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy('zone')
    setZoneValidation('')
    setZonesError('')
    try {
      const coordinates = parsePolygonCoordinates(zoneCoordinates)
      const path = editingZoneId
        ? `/v1/operator/service-zones/${editingZoneId}`
        : '/v1/operator/service-zones'
      const saved = await apiRequest<ServiceZone>(path, {
        method: editingZoneId ? 'PUT' : 'POST',
        body: JSON.stringify({
          name: zoneName.trim(),
          geoJson: { type: 'Polygon', coordinates: [coordinates] },
          active: zoneActive,
        }),
      })
      setZones((current) => {
        const next = editingZoneId
          ? current.map((zone) => zone.id === saved.id ? saved : zone)
          : [...current, saved]
        setZonesState(next.length ? 'ready' : 'empty')
        return next
      })
      setNotice(editingZoneId ? 'Service zone updated.' : 'Service zone created.')
      resetZoneForm()
      await loadProfile()
    } catch (requestError) {
      if (requestError instanceof Error && !(requestError instanceof ApiError)) {
        setZoneValidation(requestError.message)
      } else if (!handleAccessError(requestError)) {
        setZoneValidation(errorMessage(requestError))
      }
    } finally {
      setBusy('')
    }
  }

  async function deleteZone(zone: ServiceZone) {
    if (!window.confirm(`Delete the service zone “${zone.name}”?`)) return
    setBusy(`delete-zone-${zone.id}`)
    setZonesError('')
    try {
      await apiRequest<void>(`/v1/operator/service-zones/${zone.id}`, { method: 'DELETE' })
      setZones((current) => {
        const next = current.filter((item) => item.id !== zone.id)
        setZonesState(next.length ? 'ready' : 'empty')
        return next
      })
      if (editingZoneId === zone.id) resetZoneForm()
      setNotice('Service zone deleted.')
      await loadProfile()
    } catch (requestError) {
      if (!handleAccessError(requestError)) setZonesError(errorMessage(requestError))
    } finally {
      setBusy('')
    }
  }

  async function captureLocation() {
    setLocationState('capturing')
    setLocationMessage('')
    const result = await sendCurrentLocation()
    setLocationSharing((current) => locationSharingFromResult(current, result))
    if (result.outcome === 'sent') {
      setLocationState('saved')
      setLocationMessage(result.applied
        ? 'Current dispatch location saved. Exact coordinates are not displayed or stored by this portal.'
        : 'Location sent. TrailRescue already had a more recent location for you, so no change was needed.')
      await loadProfile()
    } else if (result.outcome === 'access') {
      setLocationState('idle')
    } else if (result.outcome === 'skipped') {
      setLocationState('idle')
      setLocationMessage('A location update is already in progress. Try again in a moment.')
    } else {
      setLocationState('error')
      setLocationMessage(result.message)
    }
  }

  function resumeLocationSharing() {
    setLocationSharing((current) => ({ ...current, status: 'idle', message: '' }))
  }

  async function acceptOffer() {
    if (!offer || Date.parse(offer.expiresAt) <= Date.now() || offerAction) return
    setOfferAction('accept')
    setOfferActionError('')
    try {
      const accepted = await apiRequest<DispatchOffer>(`/v1/operator/job-offers/${offer.offerId}/accept`, {
        method: 'POST',
      })
      setOffer(null)
      setOfferState('empty')
      activeJobRevision.current += 1
      setActiveJob(accepted.job)
      setActiveJobState('ready')
      await loadProfile()
    } catch (requestError) {
      if (requestError instanceof ApiError && ['OFFER_EXPIRED', 'OFFER_NOT_FOUND'].includes(requestError.code)) {
        setOffer(null)
        setOfferState('empty')
        setOfferActionError('This offer is no longer available. Dispatch may send another offer.')
        void pollOffer()
      } else if (requestError instanceof ApiError && requestError.code === 'CONCURRENT_UPDATE') {
        setOfferActionError(CONCURRENT_UPDATE_MESSAGE)
        void pollOffer()
        void pollActiveJob()
      } else if (requestError instanceof ApiError && requestError.code === 'OPERATOR_NOT_APPROVED') {
        setOfferActionError(OPERATOR_NOT_APPROVED_MESSAGE)
      } else if (!handleAccessError(requestError)) {
        setOfferActionError(`${errorMessage(requestError)} You can retry while the offer remains active.`)
      }
    } finally {
      setOfferAction('')
    }
  }

  async function declineOffer(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!offer || Date.parse(offer.expiresAt) <= Date.now() || offerAction) return
    setOfferAction('decline')
    setOfferActionError('')
    try {
      await apiRequest<void>(`/v1/operator/job-offers/${offer.offerId}/decline`, {
        method: 'POST',
        body: JSON.stringify({ reason: declineReason.trim() }),
      })
      setOffer(null)
      setOfferState('empty')
      setDeclineReason('')
      void pollOffer()
    } catch (requestError) {
      if (requestError instanceof ApiError && ['OFFER_EXPIRED', 'OFFER_NOT_FOUND'].includes(requestError.code)) {
        setOffer(null)
        setOfferState('empty')
        setOfferActionError('This offer expired or was reassigned before the decline was recorded.')
        void pollOffer()
      } else if (requestError instanceof ApiError && requestError.code === 'CONCURRENT_UPDATE') {
        setOfferActionError(CONCURRENT_UPDATE_MESSAGE)
        void pollOffer()
      } else if (requestError instanceof ApiError && requestError.code === 'OPERATOR_NOT_APPROVED') {
        setOfferActionError(OPERATOR_NOT_APPROVED_MESSAGE)
      } else if (!handleAccessError(requestError)) {
        setOfferActionError(`${errorMessage(requestError)} You can retry while the offer remains active.`)
      }
    } finally {
      setOfferAction('')
    }
  }

  async function signOut() {
    await logout()
    onSignedOut()
  }

  if (accessState === 'expired') {
    return (
      <main className="loading-page state-page">
        <p className="brand-mark">TR</p>
        <h1>Session expired</h1>
        <p>Your sign-in session could not be refreshed. Sign in again to continue.</p>
        <button className="primary-button" onClick={onSignedOut} type="button">Return to sign in</button>
      </main>
    )
  }

  if (accessState === 'unauthorized') {
    return (
      <main className="loading-page state-page">
        <p className="brand-mark">TR</p>
        <h1>Operator access required</h1>
        <p>This account is not authorized to use the operator portal.</p>
        <button className="primary-button" onClick={() => void signOut()} type="button">Sign out</button>
      </main>
    )
  }

  if (!profile) {
    return (
      <main className="loading-page state-page" aria-live="polite">
        <p className="brand-mark">TR</p>
        <h1>{profileError ? 'Portal unavailable' : online ? 'Loading operator portal…' : 'You are offline'}</h1>
        <p>{profileError || (!online ? 'Reconnect to load your operator account.' : 'Loading readiness and dispatch details.')}</p>
        {(profileError || online) && (
          <button className="primary-button" onClick={() => void loadProfile()} type="button">
            {profileError ? 'Try again' : 'Reload'}
          </button>
        )}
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
          <a href="#offers">Offers</a>
          <a href="#active-job">Active job</a>
          <a href="#coverage">Coverage</a>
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
            disabled={busy === 'availability' || (!profile.readiness.readyToGoOnline && profile.availabilityStatus === 'OFFLINE')}
            onClick={() => void toggleAvailability()}
            type="button"
          >
            <span />
            {busy === 'availability' ? 'Updating…' : profile.availabilityStatus}
          </button>
        </header>

        {!online && (
          <div className="offline-banner" role="status">
            <strong>You are offline.</strong> Polling is paused. Existing offer and job details remain visible; reconnect to refresh or submit changes.
          </div>
        )}
        {profileError && <p className="form-error banner" role="alert">{profileError}</p>}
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
                detail="Charges and payouts enabled"
                label="Payout account"
              />
              <ReadinessItem
                complete={profile.readiness.serviceZoneReady}
                detail="At least one active Polygon service zone"
                label="Service coverage"
              />
              <ReadinessItem
                complete={profile.readiness.locationReady}
                detail="Recent location within dispatch accuracy limits"
                label="Current dispatch location"
              />
            </div>
          </article>
          <article className="dispatch-card">
            <p className="eyebrow">Dispatch status</p>
            <strong>
              {profile.availabilityStatus === 'ONLINE'
                ? 'You are visible to dispatch'
                : profile.availabilityStatus === 'BUSY'
                  ? 'You are assigned to a recovery'
                  : 'You are currently offline'}
            </strong>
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

        <section className="dispatch-grid">
          <article className="form-panel dispatch-panel" id="offers">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Live dispatch</p>
                <h3>Current offer</h3>
              </div>
              {offer && <span className="panel-status">{formatDistance(offer.distanceMeters)}</span>}
            </div>
            {offerError && (
              <div className="inline-state error-state" role="alert">
                <p>{offerError}</p>
                <button className="text-button" onClick={() => void pollOffer()} type="button">Retry now</button>
              </div>
            )}
            {offerActionError && !offer && <p className="form-error" role="alert">{offerActionError}</p>}
            {offerState === 'loading' && <p className="inline-state" role="status">Checking for dispatch offers…</p>}
            {offerState === 'empty' && !offer && (
              <div className="inline-state empty-state">
                <strong>No current offer</strong>
                <p>New offers appear here while you are eligible for dispatch.</p>
                <button className="text-button" onClick={() => void pollOffer()} type="button">Check again</button>
              </div>
            )}
            {offerState === 'error' && !offer && !offerError && (
              <p className="inline-state error-state">Offers could not be loaded.</p>
            )}
            {offer && (() => {
              const remainingSeconds = Math.max(0, Math.ceil((Date.parse(offer.expiresAt) - clock) / 1000))
              const expired = remainingSeconds === 0
              return (
                <div className="offer-content">
                  <div className={`countdown ${expired ? 'expired' : ''}`} aria-live="polite">
                    {expired ? 'Offer expired' : `${remainingSeconds}s to respond`}
                  </div>
                  <JobDetails job={offer.job} accepted={false} />
                  <p className="privacy-note">Rider contact details are shared only after you accept the job.</p>
                  {offerActionError && <p className="form-error" role="alert">{offerActionError}</p>}
                  <div className="offer-actions">
                    <button
                      className="primary-button"
                      disabled={expired || Boolean(offerAction) || !online}
                      onClick={() => void acceptOffer()}
                      type="button"
                    >
                      {offerAction === 'accept' ? 'Accepting…' : 'Accept job'}
                    </button>
                    <form className="decline-form" onSubmit={declineOffer}>
                      <label>
                        Decline reason
                        <input
                          maxLength={80}
                          onChange={(event) => setDeclineReason(event.target.value)}
                          placeholder="Outside safe recovery capability"
                          required
                          value={declineReason}
                        />
                      </label>
                      <button
                        className="secondary-button"
                        disabled={expired || Boolean(offerAction) || !online}
                        type="submit"
                      >
                        {offerAction === 'decline' ? 'Declining…' : 'Decline offer'}
                      </button>
                    </form>
                  </div>
                </div>
              )
            })()}
          </article>

          <ActiveJobPanel
            clock={clock}
            handleAccessError={handleAccessError}
            job={activeJob}
            loadError={activeJobError}
            loadState={activeJobState}
            locationSharing={locationSharing}
            locationSharingActive={locationSharingActive}
            onJobClosed={closeActiveJob}
            onJobUpdated={updateActiveJob}
            onResumeLocationSharing={resumeLocationSharing}
            onRetryLoad={refreshActiveJob}
            online={online}
          />
        </section>

        <section className="coverage-grid" id="coverage">
          <article className="form-panel">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Step 3</p>
                <h3>Service zones</h3>
              </div>
              <span className="panel-status">{profile.readiness.serviceZoneReady ? 'Ready' : 'Required'}</span>
            </div>
            <p className="muted">
              Define Polygon boundaries using one longitude, latitude pair per line. The boundary closes automatically.
            </p>
            {zonesError && <p className="form-error" role="alert">{zonesError}</p>}
            {zonesState === 'loading' && <p className="inline-state" role="status">Loading service zones…</p>}
            {zonesState === 'error' && (
              <button className="text-button" onClick={() => void loadZones()} type="button">Retry service zones</button>
            )}
            {zonesState === 'empty' && (
              <div className="inline-state empty-state">
                <strong>No service zones</strong>
                <p>Create and activate a zone before going online.</p>
              </div>
            )}
            {zones.length > 0 && (
              <div className="zone-list">
                {zones.map((zone) => (
                  <div className="zone-row" key={zone.id}>
                    <div>
                      <strong>{zone.name}</strong>
                      <p>{zone.active ? 'Active for dispatch matching' : 'Inactive'}</p>
                    </div>
                    <div className="row-actions">
                      <button className="text-button" onClick={() => editZone(zone)} type="button">Edit</button>
                      <button
                        className="text-button danger"
                        disabled={busy === `delete-zone-${zone.id}`}
                        onClick={() => void deleteZone(zone)}
                        type="button"
                      >
                        {busy === `delete-zone-${zone.id}` ? 'Deleting…' : 'Delete'}
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            )}
            <form id="service-zone-form" onSubmit={saveZone}>
              <label>
                Zone name
                <input
                  maxLength={120}
                  onChange={(event) => setZoneName(event.target.value)}
                  placeholder="Northern trail network"
                  required
                  value={zoneName}
                />
              </label>
              <label>
                Polygon coordinates
                <textarea
                  aria-describedby="coordinate-help"
                  onChange={(event) => setZoneCoordinates(event.target.value)}
                  placeholder={'-79.5000, 44.5000\n-79.1000, 44.5000\n-79.1000, 44.8000\n-79.5000, 44.8000'}
                  required
                  rows={7}
                  value={zoneCoordinates}
                />
              </label>
              <p className="field-help" id="coordinate-help">Longitude first, then latitude. At least three distinct points.</p>
              <label className="check-option compact">
                <input
                  checked={zoneActive}
                  onChange={(event) => setZoneActive(event.target.checked)}
                  type="checkbox"
                />
                <span>Active for dispatch matching</span>
              </label>
              {zoneValidation && <p className="form-error" role="alert">{zoneValidation}</p>}
              <div className="button-row">
                <button className="secondary-button" disabled={busy === 'zone'} type="submit">
                  {busy === 'zone' ? 'Saving…' : editingZoneId ? 'Update service zone' : 'Create service zone'}
                </button>
                {editingZoneId && (
                  <button className="text-button" onClick={resetZoneForm} type="button">Cancel edit</button>
                )}
              </div>
            </form>
          </article>

          <article className="form-panel location-panel">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Step 4</p>
                <h3>Dispatch location</h3>
              </div>
              <span className="panel-status">{profile.readiness.locationReady ? 'Current' : 'Required'}</span>
            </div>
            <p className="muted">
              Share your current browser location with dispatch. Exact coordinates are sent directly to TrailRescue and are never displayed or persisted by this portal.
            </p>
            <button
              className="secondary-button"
              disabled={locationState === 'capturing' || !online}
              onClick={() => void captureLocation()}
              type="button"
            >
              {locationState === 'capturing' ? 'Getting current location…' : 'Update current location'}
            </button>
            {locationMessage && (
              <p
                className={locationState === 'error' ? 'form-error' : 'success-message'}
                role={locationState === 'error' ? 'alert' : 'status'}
              >
                {locationMessage}
              </p>
            )}
            <p className="field-help">Browser location requires HTTPS outside local development and may expire for dispatch readiness.</p>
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
  const signedOut = useCallback(() => setSession(null), [])

  if (window.location.pathname === '/reset-password') return <ResetPassword />
  if (!session) return <AuthScreen onAuthenticated={setSession} />
  if (session.user.roles.includes('ADMIN')) return <AdminDashboard onSignedOut={signedOut} session={session} />
  return <OperatorDashboard onSignedOut={signedOut} session={session} />
}

export default App
