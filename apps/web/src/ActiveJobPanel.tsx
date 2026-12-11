import { useState, type FormEvent } from 'react'
import { ApiError, apiRequest } from './api'
import { JobDetails } from './JobDetails'
import {
  CONCURRENT_UPDATE_MESSAGE,
  OPERATOR_NOT_APPROVED_MESSAGE,
  errorMessage,
  formatAge,
  formatTime,
  humanize,
  statusClass,
  type Job,
  type LoadState,
} from './jobShared'

export type LocationSharingState = {
  status: 'idle' | 'sending' | 'sent' | 'denied' | 'error' | 'unsupported'
  lastSentAt: number | null
  message: string
}

type JobAction = 'en-route' | 'arrived' | 'complete' | 'cancel'

const COMPLETION_NOTES_MAX = 500
const CANCEL_REASON_MAX = 80

const actionPendingLabel: Record<JobAction, string> = {
  'en-route': 'Marking en route…',
  arrived: 'Marking arrived…',
  complete: 'Completing job…',
  cancel: 'Cancelling job…',
}

export function ActiveJobPanel({
  job,
  loadState,
  loadError,
  online,
  clock,
  locationSharing,
  locationSharingActive,
  onRetryLoad,
  onJobUpdated,
  onJobClosed,
  onResumeLocationSharing,
  handleAccessError,
}: {
  job: Job | null
  loadState: LoadState
  loadError: string
  online: boolean
  clock: number
  locationSharing: LocationSharingState
  locationSharingActive: boolean
  onRetryLoad: () => Promise<void>
  onJobUpdated: (job: Job) => void
  onJobClosed: () => void
  onResumeLocationSharing: () => void
  handleAccessError: (error: unknown) => boolean
}) {
  const [action, setAction] = useState<JobAction | ''>('')
  const [actionError, setActionError] = useState('')
  const [completionNotes, setCompletionNotes] = useState('')
  const [cancelOpen, setCancelOpen] = useState(false)
  const [cancelReason, setCancelReason] = useState('')
  const [closedNotice, setClosedNotice] = useState('')
  const [trackedJob, setTrackedJob] = useState<{ jobId: string; publicReference: string } | null>(
    job ? { jobId: job.jobId, publicReference: job.publicReference } : null,
  )

  // Reset per-job form state when the active job changes (adjusting state during render rather
  // than in an effect). If the job disappears without a local action, say so explicitly.
  if ((job?.jobId ?? null) !== (trackedJob?.jobId ?? null)) {
    setTrackedJob(job ? { jobId: job.jobId, publicReference: job.publicReference } : null)
    setActionError('')
    setCancelOpen(false)
    setCancelReason('')
    setCompletionNotes('')
    if (job) {
      setClosedNotice('')
    } else if (trackedJob && !closedNotice) {
      setClosedNotice(`Job ${trackedJob.publicReference} is no longer active. It may have been cancelled or closed by dispatch.`)
    }
  }

  async function runAction(nextAction: JobAction, path: string, body?: unknown) {
    if (!job || action) return
    setAction(nextAction)
    setActionError('')
    setClosedNotice('')
    try {
      const updated = await apiRequest<Job>(path, {
        method: 'POST',
        body: body === undefined ? undefined : JSON.stringify(body),
      })
      if (nextAction === 'complete' || nextAction === 'cancel') {
        setClosedNotice(
          nextAction === 'complete'
            ? `Job ${updated.publicReference} completed. You are back online for dispatch.`
            : `Job ${updated.publicReference} was cancelled.`,
        )
        setCompletionNotes('')
        setCancelReason('')
        setCancelOpen(false)
        onJobClosed()
      } else {
        onJobUpdated(updated)
      }
    } catch (requestError) {
      if (requestError instanceof ApiError && requestError.code === 'CONCURRENT_UPDATE') {
        setActionError(CONCURRENT_UPDATE_MESSAGE)
        void onRetryLoad()
      } else if (requestError instanceof ApiError && requestError.code === 'JOB_INVALID_STATE') {
        setActionError('This job changed status before your update was recorded. The latest job details are shown below.')
        void onRetryLoad()
      } else if (requestError instanceof ApiError && requestError.code === 'OPERATOR_NOT_APPROVED') {
        // Account-level restriction, not a portal-wide authorization failure: keep the job visible.
        setActionError(OPERATOR_NOT_APPROVED_MESSAGE)
      } else if (requestError instanceof ApiError && requestError.code === 'JOB_NOT_FOUND') {
        // Progress endpoints return 404 for jobs not assigned to this operator.
        setActionError('This job is no longer available or is not assigned to you.')
        void onRetryLoad()
      } else if (requestError instanceof ApiError && requestError.code === 'JOB_ACCESS_DENIED') {
        setActionError('You are no longer assigned to this job.')
        void onRetryLoad()
      } else if (requestError instanceof ApiError && requestError.code === 'VALIDATION_FAILED') {
        const detail = requestError.details.notes ?? requestError.details.reason
        setActionError(detail ? `${requestError.message} ${detail}` : requestError.message)
      } else if (!handleAccessError(requestError)) {
        setActionError(`${errorMessage(requestError)} Check your connection and retry.`)
      }
    } finally {
      setAction('')
    }
  }

  function submitCompletion(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!job) return
    const notes = completionNotes.trim()
    void runAction('complete', `/v1/operator/jobs/${job.jobId}/complete`, { notes: notes || null })
  }

  function submitCancel(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!job) return
    const reason = cancelReason.trim()
    if (!reason) {
      setActionError('Enter a cancellation reason before cancelling the job.')
      return
    }
    void runAction('cancel', `/v1/jobs/${job.jobId}/cancel`, { reason })
  }

  const busy = Boolean(action)
  const actionsDisabled = busy || !online
  const progress = job
    ? [
        { label: 'Accepted', at: job.acceptedAt },
        { label: 'En route', at: job.enRouteAt },
        { label: 'Arrived', at: job.arrivedAt },
      ]
    : []

  return (
    <article className="form-panel dispatch-panel" id="active-job">
      <div className="panel-heading">
        <div>
          <p className="eyebrow">Assigned recovery</p>
          <h3>Active job</h3>
        </div>
        {job && <span className={`status-pill ${statusClass(job.status)}`}>{humanize(job.status)}</span>}
      </div>

      <div aria-live="polite" className="live-region">
        {closedNotice && !job && <p className="success-message">{closedNotice}</p>}
        {busy && action && <p className="visually-hidden">{actionPendingLabel[action]}</p>}
      </div>

      {loadError && (
        <div className="inline-state error-state" role="alert">
          <p>{loadError}</p>
          <button className="text-button" onClick={() => void onRetryLoad()} type="button">Retry now</button>
        </div>
      )}
      {loadState === 'loading' && !job && <p className="inline-state" role="status">Loading active job…</p>}
      {loadState === 'empty' && !job && (
        <div className="inline-state empty-state">
          <strong>No active job</strong>
          <p>Accepted recovery details and rider contact information will appear here.</p>
          <button className="text-button" onClick={() => void onRetryLoad()} type="button">Check again</button>
        </div>
      )}

      {job && (
        <>
          <ol className="job-progress" aria-label="Job progress">
            {progress.map((step) => (
              <li className={step.at ? 'complete' : ''} key={step.label}>
                <span aria-hidden="true">{step.at ? '✓' : '○'}</span>
                <strong>{step.label}</strong>
                <span>{step.at ? formatTime(step.at) : 'Pending'}</span>
              </li>
            ))}
          </ol>

          <div className="job-actions">
            {actionError && <p className="form-error" role="alert">{actionError}</p>}
            {!online && <p className="field-help">You are offline. Reconnect to update job progress.</p>}
            {(job.status === 'ACCEPTED' || job.status === 'EN_ROUTE') && (
              <div className="button-row">
                {job.status === 'ACCEPTED' && (
                  <button
                    className="primary-button"
                    disabled={actionsDisabled}
                    onClick={() => void runAction('en-route', `/v1/operator/jobs/${job.jobId}/en-route`)}
                    type="button"
                  >
                    {action === 'en-route' ? 'Marking en route…' : 'Mark en route'}
                  </button>
                )}
                <button
                  className={job.status === 'EN_ROUTE' ? 'primary-button' : 'secondary-button'}
                  disabled={actionsDisabled}
                  onClick={() => void runAction('arrived', `/v1/operator/jobs/${job.jobId}/arrived`)}
                  type="button"
                >
                  {action === 'arrived' ? 'Marking arrived…' : 'Mark arrived'}
                </button>
              </div>
            )}
            {job.status === 'ARRIVED' && (
              <form className="complete-form" onSubmit={submitCompletion}>
                <label>
                  Completion notes (optional)
                  <textarea
                    aria-describedby="completion-notes-count"
                    maxLength={COMPLETION_NOTES_MAX}
                    onChange={(event) => setCompletionNotes(event.target.value)}
                    placeholder="Vehicle recovered to trailhead parking"
                    rows={3}
                    value={completionNotes}
                  />
                </label>
                <p className="field-help" id="completion-notes-count">
                  {completionNotes.length}/{COMPLETION_NOTES_MAX} characters
                </p>
                <button className="primary-button" disabled={actionsDisabled} type="submit">
                  {action === 'complete' ? 'Completing job…' : 'Complete job'}
                </button>
              </form>
            )}
          </div>

          <div className="location-sharing">
            <strong>Location sharing</strong>
            {locationSharingActive ? (
              <p>Your location is sent to TrailRescue every 30 seconds while you travel to the rider, to keep their ETA current.</p>
            ) : job.status === 'ARRIVED' ? (
              <p>Automatic location updates stopped because you have arrived.</p>
            ) : !online ? (
              <p>Automatic location updates are paused while you are offline and resume when you reconnect.</p>
            ) : null}
            {locationSharing.lastSentAt && (
              <p>Last sent {formatAge(locationSharing.lastSentAt, clock)} ({formatTime(locationSharing.lastSentAt)}).</p>
            )}
            {locationSharing.status === 'sending' && <p>Sending location…</p>}
            {locationSharing.status === 'denied' && (
              <div className="form-error" role="alert">
                <p>Location permission is blocked, so automatic updates are paused. Allow location access for this site in your browser settings, then resume.</p>
                <button className="text-button" onClick={onResumeLocationSharing} type="button">Resume location sharing</button>
              </div>
            )}
            {(locationSharing.status === 'error' || locationSharing.status === 'unsupported') && locationSharing.message && (
              <p className="form-error">{locationSharing.message}</p>
            )}
          </div>

          <JobDetails job={job} accepted />

          <div className="cancel-job">
            {!cancelOpen ? (
              <button
                className="text-button danger"
                disabled={actionsDisabled}
                onClick={() => {
                  setCancelOpen(true)
                  setActionError('')
                }}
                type="button"
              >
                Cancel this job…
              </button>
            ) : (
              <form className="decline-form" onSubmit={submitCancel}>
                <label>
                  Cancellation reason
                  <input
                    autoFocus
                    maxLength={CANCEL_REASON_MAX}
                    onChange={(event) => setCancelReason(event.target.value)}
                    placeholder="Unsafe trail conditions"
                    required
                    value={cancelReason}
                  />
                </label>
                <div className="button-row">
                  <button className="secondary-button danger" disabled={actionsDisabled || !cancelReason.trim()} type="submit">
                    {action === 'cancel' ? 'Cancelling…' : 'Confirm cancellation'}
                  </button>
                  <button
                    className="text-button"
                    disabled={busy}
                    onClick={() => {
                      setCancelOpen(false)
                      setCancelReason('')
                    }}
                    type="button"
                  >
                    Keep job
                  </button>
                </div>
              </form>
            )}
          </div>
        </>
      )}
    </article>
  )
}
