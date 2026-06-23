import './App.css'

const queueItems = [
  { label: 'Pending operators', value: 4, tone: 'warning' },
  { label: 'Satellite review', value: 1, tone: 'danger' },
  { label: 'Manual dispatch', value: 2, tone: 'danger' },
]

const jobs = [
  {
    ref: 'TR-1027',
    status: 'Dispatching',
    vehicle: 'Motorcycle',
    location: 'Kitchener-Waterloo',
    eta: 'Awaiting accept',
  },
  {
    ref: 'TR-1026',
    status: 'En route',
    vehicle: 'UTV',
    location: 'Guelph Lake trails',
    eta: '32 min',
  },
  {
    ref: 'TR-1025',
    status: 'Payment pending',
    vehicle: '4x4',
    location: 'Hydroline access road',
    eta: 'Complete',
  },
]

function App() {
  return (
    <main className="app-shell">
      <aside className="sidebar" aria-label="TrailRescue navigation">
        <div>
          <p className="eyebrow">TrailRescue</p>
          <h1>Operations</h1>
        </div>
        <nav>
          <a className="active" href="#dashboard">Dashboard</a>
          <a href="#jobs">Jobs</a>
          <a href="#operators">Operators</a>
          <a href="#satellite">Satellite</a>
          <a href="#payments">Payments</a>
        </nav>
      </aside>

      <section className="content" id="dashboard">
        <header className="topbar">
          <div>
            <p className="eyebrow">Pilot region</p>
            <h2>Ontario launch desk</h2>
          </div>
          <button className="primary-button" type="button">Create manual job</button>
        </header>

        <section className="status-grid" aria-label="Operations queues">
          {queueItems.map((item) => (
            <article className={`metric ${item.tone}`} key={item.label}>
              <span>{item.label}</span>
              <strong>{item.value}</strong>
            </article>
          ))}
        </section>

        <section className="workspace">
          <div className="map-panel" aria-label="Dispatch map overview">
            <div className="map-line line-a" />
            <div className="map-line line-b" />
            <div className="pin rider">R</div>
            <div className="pin operator">O</div>
            <div className="pin satellite">S</div>
          </div>

          <section className="job-panel" id="jobs">
            <div className="panel-heading">
              <h3>Active jobs</h3>
              <span>3 open</span>
            </div>
            <div className="job-list">
              {jobs.map((job) => (
                <article className="job-row" key={job.ref}>
                  <div>
                    <strong>{job.ref}</strong>
                    <span>{job.vehicle} · {job.location}</span>
                  </div>
                  <div>
                    <span className="status-chip">{job.status}</span>
                    <span>{job.eta}</span>
                  </div>
                </article>
              ))}
            </div>
          </section>
        </section>
      </section>
    </main>
  )
}

export default App

