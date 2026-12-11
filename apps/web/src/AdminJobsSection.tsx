import { useEffect, useState, type FormEvent } from 'react'
import { ApiError, apiRequest } from './api'
import { usePageVisible } from './usePageVisible'
import {
  CONCURRENT_UPDATE_MESSAGE,
  errorMessage,
  formatAge,
  formatDate,
  humanize,
  jobStatusOptions,
  mapUrl,
  situationTypeOptions,
  statusClass,
  vehicleTypeOptions,
  type JobStatus,
  type LoadState,
  type SituationType,
  type VehicleType,
} from './jobShared'

type AssignedOperator = {
  operatorId: string
  displayName: string
} | null

type AdminJobSummary = {
  jobId: string
  publicReference: string
  status: JobStatus
  origin: string
  vehicleType: VehicleType
  situationType: SituationType
  requestedAt: string
  acceptedAt: string | null
  enRouteAt: string | null
  arrivedAt: string | null
  completedAt: string | null
  operator: AssignedOperator
  awaitingDispatchConfirmation: boolean
}

type AdminJobDetail = {
  jobId: string
  publicReference: string
  status: JobStatus
  origin: string
  vehicleType: VehicleType
  situationType: SituationType
  notes: string | null
  location: {
    latitude: number
    longitude: number
    accuracyMeters: number | null
  }
  requestedAt: string
  acceptedAt: string | null
  enRouteAt: string | null
  arrivedAt: string | null
  completedAt: string | null
  completionNotes: string | null
  cancellationReason: string | null
  operator: AssignedOperator
  operatorLocation: {
    capturedAt: string
    stale: boolean
  } | null
  awaitingDispatchConfirmation: boolean
  timeline: {
    fromStatus: string | null
    toStatus: string
    actorType: string
    reasonCode: string | null
    createdAt: string
  }[]
}

// jobId null means "show the awaiting-dispatch queue" without changing the selected job.
export type JobFocusRequest = { jobId: string | null; nonce: number }

type DetailState = 'idle' | 'loading' | 'ready' | 'not-found' | 'error'
type JobView = 'awaiting' | 'all'

const JOB_POLL_INTERVAL_MS = 15_000
const JOB_LIST_LIMIT = 50
const CANCEL_REASON_MAX = 80

// Mirrors the backend transition table: statuses with an allowed transition to CANCELLED.
const CANCELLABLE_STATUSES: JobStatus[] = [
  'REQUESTED',
  'DISPATCHING',
  'OFFERED',
  'ACCEPTED',
  'EN_ROUTE',
  'ARRIVED',
  'NO_OPERATOR_AVAILABLE',
]

function jobListPath(params: Record<string, string>) {
  return `/v1/admin/jobs?${new URLSearchParams({ limit: String(JOB_LIST_LIMIT), ...params }).toString()}`
}

function formatCount(count: number) {
  return count >= JOB_LIST_LIMIT ? `${JOB_LIST_LIMIT}+` : String(count)
}

export function AdminJobsSection({
  handleAccessError,
  focusRequest,
  onAwaitingCountChange,
}: {
  handleAccessError: (error: unknown) => boolean
  focusRequest: JobFocusRequest | null
  onAwaitingCountChange?: (count: number) => void
}) {
  const visible = usePageVisible()
  const [view, setView] = useState<JobView>('awaiting')
  const [statusFilter, setStatusFilter] = useState<JobStatus | 'ALL'>('ALL')
  const [jobs, setJobs] = useState<AdminJobSummary[]>([])
  const [awaitingCount, setAwaitingCount] = useState<number | null>(null)
  const [listState, setListState] = useState<LoadState>('loading')
  const [listError, setListError] = useState('')
  const [listRefresh, setListRefresh] = useState(0)
  const [lastLoadedAt, setLastLoadedAt] = useState<number | null>(null)
  const [selectedJobId, setSelectedJobId] = useState<string | null>(null)
  const [detail, setDetail] = useState<AdminJobDetail | null>(null)
  const [detailState, setDetailState] = useState<DetailState>('idle')
  const [detailError, setDetailError] = useState('')
  const [detailRefresh, setDetailRefresh] = useState(0)
  const [actionNotice, setActionNotice] = useState('')
  const [online, setOnline] = useState(() => navigator.onLine)
  const [clock, setClock] = useState(() => Date.now())
  const [handledFocusNonce, setHandledFocusNonce] = useState<number | null>(null)

  // A focus request (for example after creating a job from a satellite message) selects that job
  // and switches to the awaiting-dispatch view. Adjusted during render instead of in an effect.
  if (focusRequest && focusRequest.nonce !== handledFocusNonce) {
    setHandledFocusNonce(focusRequest.nonce)
    if (view !== 'awaiting') {
      setView('awaiting')
      setJobs([])
      setListState('loading')
    }
    setListRefresh((current) => current + 1)
    if (focusRequest.jobId && focusRequest.jobId !== selectedJobId) {
      setSelectedJobId(focusRequest.jobId)
      setDetail(null)
      setDetailState('loading')
      setDetailError('')
      setActionNotice('')
    } else if (focusRequest.jobId) {
      setDetailRefresh((current) => current + 1)
    }
  }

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
    const run = async () => {
      const params: Record<string, string> = view === 'awaiting'
        ? { awaitingDispatch: 'true' }
        : statusFilter === 'ALL' ? {} : { status: statusFilter }
      try {
        const [loaded, awaiting] = await Promise.all([
          apiRequest<AdminJobSummary[]>(jobListPath(params)),
          view === 'awaiting' ? Promise.resolve(null) : apiRequest<AdminJobSummary[]>(jobListPath({ awaitingDispatch: 'true' })),
        ])
        if (stopped) return
        setJobs(loaded)
        setAwaitingCount((awaiting ?? loaded).length)
        onAwaitingCountChange?.((awaiting ?? loaded).length)
        setListState(loaded.length ? 'ready' : 'empty')
        setListError('')
        setLastLoadedAt(Date.now())
        setClock(Date.now())
      } catch (requestError) {
        if (stopped) return
        if (handleAccessError(requestError)) return
        setListError(errorMessage(requestError))
        setListState((current) => current === 'ready' ? current : 'error')
      }
      if (!stopped) timeoutId = window.setTimeout(run, JOB_POLL_INTERVAL_MS)
    }
    void run()
    return () => {
      stopped = true
      if (timeoutId) window.clearTimeout(timeoutId)
    }
  }, [handleAccessError, listRefresh, onAwaitingCountChange, online, statusFilter, view, visible])

  useEffect(() => {
    if (!selectedJobId || !online || !visible) return
    let stopped = false
    let timeoutId: number | undefined
    const run = async () => {
      try {
        const loaded = await apiRequest<AdminJobDetail>(`/v1/admin/jobs/${encodeURIComponent(selectedJobId)}`)
        if (stopped) return
        setDetail(loaded)
        setDetailState('ready')
        setDetailError('')
      } catch (requestError) {
        if (stopped) return
        if (requestError instanceof ApiError && requestError.code === 'JOB_NOT_FOUND') {
          setDetail(null)
          setDetailState('not-found')
          setDetailError('')
          return
        }
        if (handleAccessError(requestError)) return
        setDetailError(errorMessage(requestError))
        setDetailState((current) => current === 'ready' ? current : 'error')
      }
      if (!stopped) timeoutId = window.setTimeout(run, JOB_POLL_INTERVAL_MS)
    }
    void run()
    return () => {
      stopped = true
      if (timeoutId) window.clearTimeout(timeoutId)
    }
  }, [detailRefresh, handleAccessError, online, selectedJobId, visible])

  function changeView(next: JobView) {
    if (next === view) return
    setView(next)
    setJobs([])
    setListState('loading')
    setListError('')
  }

  function changeFilter(next: JobStatus | 'ALL') {
    if (next === statusFilter) return
    setStatusFilter(next)
    setJobs([])
    setListState('loading')
    setListError('')
  }

  function refreshList() {
    setListError('')
    if (listState === 'error') setListState('loading')
    setListRefresh((current) => current + 1)
  }

  function selectJob(jobId: string) {
    setActionNotice('')
    if (jobId === selectedJobId) {
      setDetailRefresh((current) => current + 1)
      return
    }
    setSelectedJobId(jobId)
    setDetail(null)
    setDetailState('loading')
    setDetailError('')
  }

  function retryDetail() {
    setDetailError('')
    if (detailState === 'error') setDetailState('loading')
    setDetailRefresh((current) => current + 1)
  }

  function refreshAll() {
    setDetailRefresh((current) => current + 1)
    setListRefresh((current) => current + 1)
  }

  function applyActionResult(updated: AdminJobDetail, notice: string) {
    setDetail(updated)
    setDetailState('ready')
    setDetailError('')
    setActionNotice(notice)
    setListRefresh((current) => current + 1)
  }

  return (
    <>
      <header className="portal-header" id="jobs">
        <div>
          <p className="eyebrow">Job operations</p>
          <h2>Confirm satellite rescues, monitor operator progress, and review status history.</h2>
        </div>
        <button className="secondary-button" disabled={!online} onClick={refreshList} type="button">
          Refresh jobs
        </button>
      </header>

      {!online && (
        <div className="offline-banner" role="status">
          <strong>You are offline.</strong> Job polling and admin actions are paused. The last loaded jobs remain visible; reconnect to refresh.
        </div>
      )}

      <section className="admin-grid">
        <article className="form-panel message-log-panel">
          <div className="panel-heading">
            <div>
              <p className="eyebrow">Job log</p>
              <h3>Recovery jobs</h3>
            </div>
            <div className="filter-tabs" role="group" aria-label="Job view">
              <button
                aria-pressed={view === 'awaiting'}
                className={view === 'awaiting' ? 'active' : ''}
                onClick={() => changeView('awaiting')}
                type="button"
              >
                Awaiting dispatch
                {awaitingCount !== null && (
                  <span className={`count-badge ${awaitingCount > 0 ? 'attention' : ''}`}>
                    <span className="visually-hidden">: </span>{formatCount(awaitingCount)}
                  </span>
                )}
              </button>
              <button
                aria-pressed={view === 'all'}
                className={view === 'all' ? 'active' : ''}
                onClick={() => changeView('all')}
                type="button"
              >
                All jobs
              </button>
            </div>
          </div>
          {view === 'all' && (
            <label className="compact-select">
              Status
              <select
                onChange={(event) => changeFilter(event.target.value as JobStatus | 'ALL')}
                value={statusFilter}
              >
                <option value="ALL">All statuses</option>
                {jobStatusOptions.map((status) => (
                  <option key={status} value={status}>{humanize(status)}</option>
                ))}
              </select>
            </label>
          )}
          <p className="field-help">
            {view === 'awaiting'
              ? 'Satellite rescues wait here until an admin confirms dispatch.'
              : `Newest ${JOB_LIST_LIMIT} jobs.`}
            {' '}Refreshes every 15 seconds{lastLoadedAt ? ` · updated ${formatAge(lastLoadedAt, clock)}` : ''}.
          </p>

          {listError && (
            <div className="inline-state error-state" role="alert">
              <p>{listState === 'ready' ? `Latest refresh failed: ${listError}` : `Jobs could not be loaded: ${listError}`}</p>
              <button className="text-button" disabled={!online} onClick={refreshList} type="button">Retry now</button>
            </div>
          )}
          {listState === 'loading' && <p className="inline-state" role="status">Loading jobs…</p>}
          {listState === 'empty' && (
            <div className="inline-state empty-state">
              <strong>{view === 'awaiting' ? 'Nothing awaiting dispatch' : 'No jobs'}</strong>
              <p>
                {view === 'awaiting'
                  ? 'No rescues are waiting for admin dispatch confirmation.'
                  : statusFilter === 'ALL'
                    ? 'No recovery jobs have been created yet.'
                    : `There are no jobs with status ${humanize(statusFilter)}.`}
              </p>
            </div>
          )}

          {listState === 'ready' && jobs.length > 0 && (
            <ul className="satellite-message-list job-list" aria-label="Recovery jobs">
              {jobs.map((job) => (
                <li key={job.jobId}>
                  <button
                    aria-current={selectedJobId === job.jobId ? 'true' : undefined}
                    className={`satellite-message-row ${selectedJobId === job.jobId ? 'selected' : ''} ${job.awaitingDispatchConfirmation ? 'awaiting' : ''}`}
                    onClick={() => selectJob(job.jobId)}
                    type="button"
                  >
                    <span className={`status-pill ${statusClass(job.status)}`}>{humanize(job.status)}</span>
                    <strong>{job.publicReference}</strong>
                    <span>{formatDate(job.requestedAt)}</span>
                    <p>
                      {job.awaitingDispatchConfirmation && <span className="awaiting-flag">Awaiting dispatch · </span>}
                      {humanize(job.origin)} · {humanize(job.vehicleType)} · {humanize(job.situationType)} · {job.operator ? job.operator.displayName : 'Unassigned'}
                    </p>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </article>

        <article className="form-panel detail-panel" aria-busy={detailState === 'loading'} id="job-detail">
          <div className="panel-heading">
            <div>
              <p className="eyebrow">Job detail</p>
              <h3>{detail ? detail.publicReference : 'Job inspection'}</h3>
            </div>
            {detail && <span className={`status-pill ${statusClass(detail.status)}`}>{humanize(detail.status)}</span>}
          </div>

          <div aria-live="polite">
            {actionNotice && <p className="success-message action-notice">{actionNotice}</p>}
          </div>

          {detailState === 'idle' && <p className="inline-state">Select a job to inspect its progress, operator, and timeline.</p>}
          {detailState === 'loading' && <p className="inline-state" role="status">Loading job detail…</p>}
          {detailState === 'not-found' && (
            <div className="inline-state empty-state" role="alert">
              <strong>Job not found</strong>
              <p>This job no longer exists or the reference is invalid.</p>
            </div>
          )}
          {detailError && (
            <div className="inline-state error-state" role="alert">
              <p>{detailState === 'ready' ? `Latest refresh failed: ${detailError}` : `Job detail could not be loaded: ${detailError}`}</p>
              <button className="text-button" disabled={!online} onClick={retryDetail} type="button">Retry now</button>
            </div>
          )}

          {detail && detailState === 'ready' && (
            <div className="satellite-detail">
              {detail.awaitingDispatchConfirmation && (
                <DispatchConfirmation
                  detail={detail}
                  handleAccessError={handleAccessError}
                  key={`dispatch-${detail.jobId}`}
                  onDone={(updated) => applyActionResult(updated, `Job ${updated.publicReference} confirmed and sent to dispatch.`)}
                  onRefresh={refreshAll}
                  online={online}
                />
              )}

              <dl className="detail-grid">
                <div>
                  <dt>Channel</dt>
                  <dd>{humanize(detail.origin)}</dd>
                </div>
                <div>
                  <dt>Vehicle / situation</dt>
                  <dd>{humanize(detail.vehicleType)} · {humanize(detail.situationType)}</dd>
                </div>
                <div>
                  <dt>Requested</dt>
                  <dd>{formatDate(detail.requestedAt)}</dd>
                </div>
                <div>
                  <dt>Accepted</dt>
                  <dd>{formatDate(detail.acceptedAt)}</dd>
                </div>
                <div>
                  <dt>En route</dt>
                  <dd>{formatDate(detail.enRouteAt)}</dd>
                </div>
                <div>
                  <dt>Arrived</dt>
                  <dd>{formatDate(detail.arrivedAt)}</dd>
                </div>
                <div>
                  <dt>Completed</dt>
                  <dd>{formatDate(detail.completedAt)}</dd>
                </div>
                <div>
                  <dt>Operator</dt>
                  <dd>{detail.operator ? detail.operator.displayName : 'Unassigned'}</dd>
                </div>
              </dl>

              <div className="parse-result">
                <strong>Operator location</strong>
                {!detail.operator ? (
                  <p className="muted">No operator is assigned.</p>
                ) : !detail.operatorLocation ? (
                  <p className="muted">The assigned operator has not reported a location.</p>
                ) : detail.operatorLocation.stale ? (
                  <p className="form-error">
                    Stale: last update {formatAge(detail.operatorLocation.capturedAt, clock)} ({formatDate(detail.operatorLocation.capturedAt)}).
                  </p>
                ) : (
                  <p>Updated {formatAge(detail.operatorLocation.capturedAt, clock)} ({formatDate(detail.operatorLocation.capturedAt)}).</p>
                )}
              </div>

              <div className="parse-result">
                <strong>Recovery location</strong>
                <p>
                  <a href={mapUrl(detail.location)} rel="noreferrer" target="_blank">
                    Open rider location in map<span className="visually-hidden"> (opens in a new tab)</span>
                  </a>
                  {detail.location.accuracyMeters ? ` · ±${Math.round(detail.location.accuracyMeters)} m` : ''}
                </p>
              </div>

              <div className="raw-message">
                <strong>Rider notes</strong>
                <p>{detail.notes?.trim() || 'No rider notes.'}</p>
              </div>

              {detail.completionNotes && (
                <div className="raw-message">
                  <strong>Completion notes</strong>
                  <p>{detail.completionNotes}</p>
                </div>
              )}

              {detail.cancellationReason && (
                <div className="parse-result">
                  <strong>Cancellation reason</strong>
                  <p className="form-error">{detail.cancellationReason}</p>
                </div>
              )}

              <div className="parse-result">
                <strong>Status timeline</strong>
                {detail.timeline.length === 0 ? (
                  <p className="muted">No status changes have been recorded.</p>
                ) : (
                  <ol className="job-timeline">
                    {detail.timeline.map((entry, index) => (
                      <li key={`${entry.createdAt}-${entry.toStatus}-${index}`}>
                        <strong>
                          {entry.fromStatus ? `${humanize(entry.fromStatus)} → ` : ''}{humanize(entry.toStatus)}
                        </strong>
                        <span>
                          {formatDate(entry.createdAt)} · {humanize(entry.actorType)}
                          {entry.reasonCode ? ` · ${entry.reasonCode}` : ''}
                        </span>
                      </li>
                    ))}
                  </ol>
                )}
              </div>

              {CANCELLABLE_STATUSES.includes(detail.status) && (
                <AdminCancelJob
                  detail={detail}
                  handleAccessError={handleAccessError}
                  key={`cancel-${detail.jobId}`}
                  onDone={(updated) => applyActionResult(updated, `Job ${updated.publicReference} was cancelled.`)}
                  onRefresh={refreshAll}
                  online={online}
                />
              )}
            </div>
          )}
        </article>
      </section>
    </>
  )
}

type ActionProps = {
  detail: AdminJobDetail
  online: boolean
  handleAccessError: (error: unknown) => boolean
  onDone: (updated: AdminJobDetail) => void
  onRefresh: () => void
}

/** Maps admin job action failures to an inline message; refreshes when server state moved on. */
function adminActionError(
  requestError: unknown,
  action: 'dispatch' | 'cancel',
  handleAccessError: (error: unknown) => boolean,
  onRefresh: () => void,
): string | null {
  if (requestError instanceof ApiError) {
    switch (requestError.code) {
      case 'CONCURRENT_UPDATE':
        onRefresh()
        return CONCURRENT_UPDATE_MESSAGE
      case 'JOB_INVALID_STATE':
        onRefresh()
        return action === 'dispatch'
          ? 'This job can no longer be dispatched from its current status. The latest details were loaded.'
          : 'This job can no longer be cancelled from its current status. The latest details were loaded.'
      case 'JOB_NOT_FOUND':
        onRefresh()
        return 'This job no longer exists.'
      case 'VALIDATION_FAILED': {
        const detail = Object.values(requestError.details).join(' ')
        return detail ? `${requestError.message} ${detail}` : requestError.message
      }
    }
  }
  if (handleAccessError(requestError)) return null
  return `${errorMessage(requestError)} Check your connection and retry.`
}

function DispatchConfirmation({ detail, online, handleAccessError, onDone, onRefresh }: ActionProps) {
  const [vehicleType, setVehicleType] = useState<VehicleType>(detail.vehicleType)
  const [situationType, setSituationType] = useState<SituationType>(detail.situationType)
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) return
    if (!confirming) {
      setConfirming(true)
      return
    }
    setBusy(true)
    setError('')
    try {
      const body: { vehicleType?: VehicleType; situationType?: SituationType } = {}
      if (vehicleType !== detail.vehicleType) body.vehicleType = vehicleType
      if (situationType !== detail.situationType) body.situationType = situationType
      const updated = await apiRequest<AdminJobDetail>(`/v1/admin/jobs/${encodeURIComponent(detail.jobId)}/dispatch`, {
        method: 'POST',
        body: JSON.stringify(body),
      })
      onDone(updated)
    } catch (requestError) {
      const message = adminActionError(requestError, 'dispatch', handleAccessError, onRefresh)
      if (message) setError(message)
      setConfirming(false)
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="admin-action-panel dispatch-confirmation" onSubmit={submit}>
      <div>
        <strong>Confirm &amp; dispatch</strong>
        <p className="field-help">
          This {humanize(detail.origin).toLowerCase()} rescue is waiting for admin confirmation. Check the vehicle and situation, then send it to operators.
        </p>
      </div>
      <div className="field-grid">
        <label>
          Vehicle type
          <select
            disabled={busy}
            onChange={(event) => {
              setVehicleType(event.target.value as VehicleType)
              setConfirming(false)
            }}
            value={vehicleType}
          >
            {vehicleTypeOptions.map((option) => (
              <option key={option} value={option}>{humanize(option)}</option>
            ))}
          </select>
        </label>
        <label>
          Situation type
          <select
            disabled={busy}
            onChange={(event) => {
              setSituationType(event.target.value as SituationType)
              setConfirming(false)
            }}
            value={situationType}
          >
            {situationTypeOptions.map((option) => (
              <option key={option} value={option}>{humanize(option)}</option>
            ))}
          </select>
        </label>
      </div>
      {vehicleType === 'OTHER' && (
        <p className="field-help warning-note">Only fully equipped operators will be offered this job.</p>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}
      {confirming && (
        <p className="success-message" role="status">
          Dispatch {detail.publicReference} as {humanize(vehicleType)} · {humanize(situationType)}? Operators will start receiving offers.
        </p>
      )}
      <div className="button-row">
        <button className="primary-button" disabled={busy || !online} type="submit">
          {busy ? 'Dispatching…' : confirming ? 'Yes, dispatch now' : 'Confirm & dispatch'}
        </button>
        {confirming && (
          <button className="text-button" disabled={busy} onClick={() => setConfirming(false)} type="button">
            Back
          </button>
        )}
      </div>
    </form>
  )
}

function AdminCancelJob({ detail, online, handleAccessError, onDone, onRefresh }: ActionProps) {
  const [open, setOpen] = useState(false)
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const trimmed = reason.trim()
    if (busy) return
    if (!trimmed) {
      setError('Enter a cancellation reason.')
      return
    }
    setBusy(true)
    setError('')
    try {
      const updated = await apiRequest<AdminJobDetail>(`/v1/admin/jobs/${encodeURIComponent(detail.jobId)}/cancel`, {
        method: 'POST',
        body: JSON.stringify({ reason: trimmed }),
      })
      onDone(updated)
    } catch (requestError) {
      const message = adminActionError(requestError, 'cancel', handleAccessError, onRefresh)
      if (message) setError(message)
    } finally {
      setBusy(false)
    }
  }

  if (!open) {
    return (
      <div className="cancel-job">
        <button className="text-button danger" disabled={!online} onClick={() => setOpen(true)} type="button">
          Cancel this job…
        </button>
      </div>
    )
  }

  return (
    <form className="cancel-job admin-action-panel" onSubmit={submit}>
      <strong>Cancel {detail.publicReference}</strong>
      <p className="field-help">
        {detail.operator
          ? `Assigned operator: ${detail.operator.displayName}. This cannot be undone.`
          : 'The rescue request will be closed. This cannot be undone.'}
      </p>
      <label>
        Cancellation reason
        <input
          autoFocus
          disabled={busy}
          maxLength={CANCEL_REASON_MAX}
          onChange={(event) => setReason(event.target.value)}
          placeholder="Duplicate satellite request"
          required
          value={reason}
        />
      </label>
      {error && <p className="form-error" role="alert">{error}</p>}
      <div className="button-row">
        <button className="secondary-button danger" disabled={busy || !online || !reason.trim()} type="submit">
          {busy ? 'Cancelling…' : 'Confirm cancellation'}
        </button>
        <button
          className="text-button"
          disabled={busy}
          onClick={() => {
            setOpen(false)
            setReason('')
            setError('')
          }}
          type="button"
        >
          Keep job
        </button>
      </div>
    </form>
  )
}
