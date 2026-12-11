import { formatDate, humanize, isRiderContactAvailable, mapUrl, type Job } from './jobShared'

export function JobDetails({ job, accepted }: { job: Job; accepted: boolean }) {
  const contact = job.riderContact
  return (
    <div className="job-details">
      <dl className="detail-grid">
        <div>
          <dt>Reference</dt>
          <dd>{job.publicReference}</dd>
        </div>
        <div>
          <dt>Status</dt>
          <dd>{humanize(job.status)}</dd>
        </div>
        <div>
          <dt>Vehicle</dt>
          <dd>{humanize(job.vehicleType)}</dd>
        </div>
        <div>
          <dt>Situation</dt>
          <dd>{humanize(job.situationType)}</dd>
        </div>
        <div>
          <dt>Requested</dt>
          <dd>{formatDate(job.requestedAt)}</dd>
        </div>
        <div>
          <dt>Request channel</dt>
          <dd>{humanize(job.origin)}</dd>
        </div>
      </dl>
      <div className="job-location">
        <strong>Recovery location</strong>
        <p>
          {job.location.latitude.toFixed(5)}, {job.location.longitude.toFixed(5)}
          {job.location.accuracyMeters ? ` · ±${Math.round(job.location.accuracyMeters)} m` : ''}
        </p>
        <a href={mapUrl(job.location)} rel="noreferrer" target="_blank">
          {accepted ? 'Navigate to recovery location' : 'Open location in map'}
          <span className="visually-hidden"> (opens in a new tab)</span>
        </a>
      </div>
      <div className="job-notes">
        <strong>Rider notes</strong>
        <p>{job.notes?.trim() || 'No additional notes were provided.'}</p>
      </div>
      {accepted && (
        <div className="contact-card">
          <strong>Rider contact</strong>
          {contact && isRiderContactAvailable(contact) ? (
            <>
              {contact.fullName && <p>{contact.fullName}</p>}
              {contact.phone && <a href={`tel:${contact.phone}`}>Call {contact.phone}</a>}
              {contact.emergencyContactName && (
                <p className="muted">
                  Emergency contact: {contact.emergencyContactName}
                  {contact.emergencyContactPhone && (
                    <>
                      {' · '}
                      <a href={`tel:${contact.emergencyContactPhone}`}>{contact.emergencyContactPhone}</a>
                    </>
                  )}
                </p>
              )}
            </>
          ) : job.origin.startsWith('SATELLITE') ? (
            <p className="muted">
              Contact via satellite messaging. This rider requested help by satellite and has no phone contact on file; coordinate through TrailRescue dispatch.
            </p>
          ) : (
            <p className="muted">Contact details are not available for this job.</p>
          )}
        </div>
      )}
    </div>
  )
}
