import { useEffect, useState, type FormEvent } from 'react'
import { ApiError, apiRequest } from './api'
import {
  CONCURRENT_UPDATE_MESSAGE,
  errorMessage,
  formatAge,
  formatDate,
  humanize,
  statusClass,
  type LoadState,
} from './jobShared'
import { usePageVisible } from './usePageVisible'

type EscalationStatus = 'OPEN' | 'RESOLVED'

type Escalation = {
  escalationId: string
  jobId: string
  publicReference: string
  jobStatus: string
  escalationType: string
  status: EscalationStatus
  createdAt: string
  resolvedAt: string | null
  satelliteMessageId: string | null
}

const ESCALATION_POLL_INTERVAL_MS = 15_000
const ESCALATION_LIMIT = 50
const RESOLVE_NOTE_MAX = 200

const escalationTypeLabels: Record<string, string> = {
  OPERATOR_CANCELLED_SATELLITE: 'Operator cancelled a satellite rescue — sender is waiting for help',
  NO_OPERATOR_AVAILABLE: 'No operator accepted',
  SATELLITE_CANCELLATION_SMS_FAILED: 'SMS to sender failed',
}

function describeEscalationType(type: string) {
  if (escalationTypeLabels[type]) return escalationTypeLabels[type]
  if (type.includes('SMS') && type.includes('FAILED')) return 'SMS to sender failed'
  return humanize(type)
}

function countLabel(count: number) {
  return count >= ESCALATION_LIMIT ? `${ESCALATION_LIMIT}+` : String(count)
}

export function AdminEscalationsSection({
  handleAccessError,
  awaitingDispatchCount,
  onOpenJob,
  onOpenAwaitingDispatch,
  onOpenSatelliteMessage,
}: {
  handleAccessError: (error: unknown) => boolean
  awaitingDispatchCount: number | null
  onOpenJob: (jobId: string) => void
  onOpenAwaitingDispatch: () => void
  onOpenSatelliteMessage: (messageId: string) => void
}) {
  const visible = usePageVisible()
  const [filter, setFilter] = useState<EscalationStatus>('OPEN')
  const [escalations, setEscalations] = useState<Escalation[]>([])
  const [openCount, setOpenCount] = useState<number | null>(null)
  const [loadState, setLoadState] = useState<LoadState>('loading')
  const [loadError, setLoadError] = useState('')
  const [refresh, setRefresh] = useState(0)
  const [notice, setNotice] = useState('')
  const [online, setOnline] = useState(() => navigator.onLine)
  const [clock, setClock] = useState(() => Date.now())

  useEffect(() => {
    const updateOnlineState = () => setOnline(navigator.onLine)
    window.addEventListener('online', updateOnlineState)
    window.addEventListener('offline', updateOnlineState)
    const intervalId = window.setInterval(() => setClock(Date.now()), 30_000)
    return () => {
      window.removeEventListener('online', updateOnlineState)
      window.removeEventListener('offline', updateOnlineState)
      window.clearInterval(intervalId)
    }
  }, [])

  useEffect(() => {
    if (!online || !visible) return
    let stopped = false
    let timeoutId: number | undefined
    const path = (status: EscalationStatus) =>
      `/v1/admin/escalations?${new URLSearchParams({ status, limit: String(ESCALATION_LIMIT) }).toString()}`
    const run = async () => {
      try {
        const [loaded, open] = await Promise.all([
          apiRequest<Escalation[]>(path(filter)),
          filter === 'OPEN' ? Promise.resolve(null) : apiRequest<Escalation[]>(path('OPEN')),
        ])
        if (stopped) return
        setEscalations(loaded)
        setOpenCount((open ?? loaded).length)
        setLoadState(loaded.length ? 'ready' : 'empty')
        setLoadError('')
        setClock(Date.now())
      } catch (requestError) {
        if (stopped) return
        if (handleAccessError(requestError)) return
        setLoadError(errorMessage(requestError))
        setLoadState((current) => current === 'ready' ? current : 'error')
      }
      if (!stopped) timeoutId = window.setTimeout(run, ESCALATION_POLL_INTERVAL_MS)
    }
    void run()
    return () => {
      stopped = true
      if (timeoutId) window.clearTimeout(timeoutId)
    }
  }, [filter, handleAccessError, online, refresh, visible])

  function changeFilter(next: EscalationStatus) {
    if (next === filter) return
    setFilter(next)
    setEscalations([])
    setLoadState('loading')
    setLoadError('')
  }

  function reload() {
    setLoadError('')
    if (loadState === 'error') setLoadState('loading')
    setRefresh((current) => current + 1)
  }

  function resolved(escalation: Escalation) {
    setNotice(`Escalation for ${escalation.publicReference} resolved.`)
    setEscalations((current) => {
      const next = filter === 'OPEN'
        ? current.filter((item) => item.escalationId !== escalation.escalationId)
        : current.map((item) => item.escalationId === escalation.escalationId ? escalation : item)
      setLoadState(next.length ? 'ready' : 'empty')
      return next
    })
    setRefresh((current) => current + 1)
  }

  return (
    <>
      <header className="portal-header" id="escalations">
        <div>
          <p className="eyebrow">Needs action</p>
          <h2>Safety escalations and rescues waiting on an admin.</h2>
        </div>
        <button className="secondary-button" disabled={!online} onClick={reload} type="button">
          Refresh escalations
        </button>
      </header>

      <div className="action-queues" role="group" aria-label="Queues needing action">
        <a className={`queue-card ${openCount ? 'attention' : ''}`} href="#escalation-list">
          <span>Open escalations</span>
          <strong>{openCount === null ? '…' : countLabel(openCount)}</strong>
        </a>
        <button
          className={`queue-card ${awaitingDispatchCount ? 'attention' : ''}`}
          onClick={onOpenAwaitingDispatch}
          type="button"
        >
          <span>Awaiting dispatch</span>
          <strong>{awaitingDispatchCount === null ? '…' : awaitingDispatchCount >= 50 ? '50+' : awaitingDispatchCount}</strong>
        </button>
      </div>

      {!online && (
        <div className="offline-banner" role="status">
          <strong>You are offline.</strong> Escalation polling is paused. Reconnect to refresh and resolve escalations.
        </div>
      )}

      <article className="form-panel escalation-panel" id="escalation-list">
        <div className="panel-heading">
          <div>
            <p className="eyebrow">Escalations</p>
            <h3>Safety escalations</h3>
          </div>
          <div className="filter-tabs" role="group" aria-label="Escalation status">
            <button
              aria-pressed={filter === 'OPEN'}
              className={filter === 'OPEN' ? 'active' : ''}
              onClick={() => changeFilter('OPEN')}
              type="button"
            >
              Open
              {openCount !== null && (
                <span className={`count-badge ${openCount > 0 ? 'attention danger' : ''}`}>
                  <span className="visually-hidden">: </span>{countLabel(openCount)}
                </span>
              )}
            </button>
            <button
              aria-pressed={filter === 'RESOLVED'}
              className={filter === 'RESOLVED' ? 'active' : ''}
              onClick={() => changeFilter('RESOLVED')}
              type="button"
            >
              Resolved
            </button>
          </div>
        </div>

        <div aria-live="polite">
          {notice && <p className="success-message action-notice">{notice}</p>}
        </div>

        {loadError && (
          <div className="inline-state error-state" role="alert">
            <p>{loadState === 'ready' ? `Latest refresh failed: ${loadError}` : `Escalations could not be loaded: ${loadError}`}</p>
            <button className="text-button" disabled={!online} onClick={reload} type="button">Retry now</button>
          </div>
        )}
        {loadState === 'loading' && <p className="inline-state" role="status">Loading escalations…</p>}
        {loadState === 'empty' && (
          <div className="inline-state empty-state">
            <strong>{filter === 'OPEN' ? 'No open escalations' : 'No resolved escalations'}</strong>
            <p>{filter === 'OPEN' ? 'Nothing currently needs safety follow-up.' : 'Resolved escalations will appear here.'}</p>
          </div>
        )}

        {loadState === 'ready' && escalations.length > 0 && (
          <ul className="escalation-list" aria-label={filter === 'OPEN' ? 'Open escalations' : 'Resolved escalations'}>
            {escalations.map((escalation) => (
              <EscalationRow
                clock={clock}
                escalation={escalation}
                handleAccessError={handleAccessError}
                key={escalation.escalationId}
                onOpenJob={onOpenJob}
                onOpenSatelliteMessage={onOpenSatelliteMessage}
                onRefresh={reload}
                onResolved={resolved}
                online={online}
              />
            ))}
          </ul>
        )}
      </article>
    </>
  )
}

function EscalationRow({
  escalation,
  clock,
  online,
  handleAccessError,
  onOpenJob,
  onOpenSatelliteMessage,
  onRefresh,
  onResolved,
}: {
  escalation: Escalation
  clock: number
  online: boolean
  handleAccessError: (error: unknown) => boolean
  onOpenJob: (jobId: string) => void
  onOpenSatelliteMessage: (messageId: string) => void
  onRefresh: () => void
  onResolved: (escalation: Escalation) => void
}) {
  const [resolving, setResolving] = useState(false)
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const open = escalation.status === 'OPEN'
  const noteId = `resolve-note-${escalation.escalationId}`

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) return
    setBusy(true)
    setError('')
    try {
      const trimmed = note.trim()
      const updated = await apiRequest<Escalation>(
        `/v1/admin/escalations/${encodeURIComponent(escalation.escalationId)}/resolve`,
        { method: 'POST', body: JSON.stringify(trimmed ? { note: trimmed } : {}) },
      )
      onResolved(updated)
    } catch (requestError) {
      if (requestError instanceof ApiError && requestError.code === 'CONCURRENT_UPDATE') {
        setError(CONCURRENT_UPDATE_MESSAGE)
        onRefresh()
      } else if (requestError instanceof ApiError && requestError.code === 'ESCALATION_NOT_FOUND') {
        setError('This escalation no longer exists. The list was refreshed.')
        onRefresh()
      } else if (requestError instanceof ApiError && requestError.code === 'VALIDATION_FAILED') {
        const detail = requestError.details.note
        setError(detail ? `${requestError.message} ${detail}` : requestError.message)
      } else if (!handleAccessError(requestError)) {
        setError(`${errorMessage(requestError)} Check your connection and retry.`)
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <li className={`escalation-row ${open ? 'open' : ''}`}>
      <div className="escalation-summary">
        <span className={`status-pill ${open ? 'failed' : 'approved'}`}>{humanize(escalation.status)}</span>
        <strong>{describeEscalationType(escalation.escalationType)}</strong>
        <p>
          Job {escalation.publicReference} · <span className={`status-pill ${statusClass(escalation.jobStatus)}`}>{humanize(escalation.jobStatus)}</span>
          {' · '}raised {formatAge(escalation.createdAt, clock)} ({formatDate(escalation.createdAt)})
          {escalation.resolvedAt && ` · resolved ${formatDate(escalation.resolvedAt)}`}
        </p>
      </div>
      <div className="row-actions">
        <button className="text-button" onClick={() => onOpenJob(escalation.jobId)} type="button">
          Open job<span className="visually-hidden"> {escalation.publicReference}</span>
        </button>
        {escalation.satelliteMessageId && (
          <button
            className="text-button"
            onClick={() => onOpenSatelliteMessage(escalation.satelliteMessageId as string)}
            type="button"
          >
            Open satellite message
          </button>
        )}
        {open && !resolving && (
          <button className="text-button" disabled={!online} onClick={() => setResolving(true)} type="button">
            Resolve…
          </button>
        )}
      </div>
      {open && resolving && (
        <form className="admin-action-panel resolve-form" onSubmit={submit}>
          <label htmlFor={noteId}>Resolution note (optional)</label>
          <textarea
            aria-describedby={`${noteId}-count`}
            disabled={busy}
            id={noteId}
            maxLength={RESOLVE_NOTE_MAX}
            onChange={(event) => setNote(event.target.value)}
            placeholder="Called sender via satellite; operator re-dispatched"
            rows={2}
            value={note}
          />
          <p className="field-help" id={`${noteId}-count`}>{note.length}/{RESOLVE_NOTE_MAX} characters</p>
          {error && <p className="form-error" role="alert">{error}</p>}
          <div className="button-row">
            <button className="primary-button" disabled={busy || !online} type="submit">
              {busy ? 'Resolving…' : 'Confirm resolve'}
            </button>
            <button
              className="text-button"
              disabled={busy}
              onClick={() => {
                setResolving(false)
                setNote('')
                setError('')
              }}
              type="button"
            >
              Keep open
            </button>
          </div>
        </form>
      )}
      {error && !resolving && <p className="form-error" role="alert">{error}</p>}
    </li>
  )
}
