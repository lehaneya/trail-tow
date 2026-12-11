export type UserRole = 'RIDER' | 'OPERATOR' | 'ADMIN'

export type AuthSession = {
  accessToken: string
  refreshToken: string
  expiresInSeconds: number
  user: {
    id: string
    email: string
    fullName: string
    roles: UserRole[]
  }
}

export type OperatorCapability =
  | 'RECOVER_MOTORCYCLE'
  | 'RECOVER_ATV'
  | 'RECOVER_UTV'
  | 'RECOVER_FOUR_BY_FOUR'
  | 'RECOVER_OVERLANDER'
  | 'RECOVER_HEAVY_EQUIPMENT'
  | 'HAS_WINCH'
  | 'HAS_FLATBED'
  | 'HAS_TRAILER'
  | 'HAS_OFF_ROAD_RECOVERY_TRUCK'

export type OperatorProfile = {
  id: string
  email: string
  businessName: string
  contactName: string
  phone: string
  regionCode: string
  verificationStatus: 'PENDING' | 'APPROVED' | 'REJECTED' | 'SUSPENDED'
  availabilityStatus: 'ONLINE' | 'OFFLINE' | 'BUSY'
  capabilities: OperatorCapability[]
  maxRecoveryDistanceKmFromTrailhead: number | null
  baseRateCentsPerHour: number | null
  currency: string | null
  readiness: {
    profileComplete: boolean
    capabilitiesComplete: boolean
    approved: boolean
    paymentsReady: boolean
    serviceZoneReady: boolean
    locationReady: boolean
    readyToGoOnline: boolean
    missingRequirements: string[]
  }
}

export type ApiErrorBody = {
  code?: string
  message?: string
  details?: Record<string, string>
}

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? ''
const SESSION_KEY = 'trailrescue.operator.session'

function readStoredSession(): AuthSession | null {
  try {
    const value = localStorage.getItem(SESSION_KEY)
    if (!value) return null
    return JSON.parse(value) as AuthSession
  } catch {
    try {
      localStorage.removeItem(SESSION_KEY)
    } catch {
      // Storage can be unavailable in restricted browser modes; fall back to memory only.
    }
    return null
  }
}

function persistSession(session: AuthSession) {
  try {
    localStorage.setItem(SESSION_KEY, JSON.stringify(session))
  } catch {
    // The in-memory session remains usable for the current tab if durable storage is unavailable.
  }
}

function removeStoredSession() {
  try {
    localStorage.removeItem(SESSION_KEY)
  } catch {
    // Local logout should not fail when browser storage is unavailable.
  }
}

let currentSession: AuthSession | null = readStoredSession()
let sessionRevision = 0
let refreshInFlight: Promise<AuthSession | null> | null = null

export class ApiError extends Error {
  code: string
  status: number
  details: Record<string, string>

  constructor(status: number, body: ApiErrorBody) {
    super(body.message ?? 'The request could not be completed.')
    this.name = 'ApiError'
    this.status = status
    this.code = body.code ?? 'REQUEST_FAILED'
    this.details = body.details ?? {}
  }
}

export function getSession(): AuthSession | null {
  return currentSession
}

export function saveSession(session: AuthSession) {
  currentSession = session
  persistSession(session)
  sessionRevision += 1
}

export function clearSession() {
  currentSession = null
  removeStoredSession()
  sessionRevision += 1
}

async function parseResponse<T>(response: Response): Promise<T> {
  if (!response.ok) {
    let body: ApiErrorBody = {}
    try {
      body = (await response.json()) as ApiErrorBody
    } catch {
      // Preserve the stable fallback error when a proxy or network layer returns non-JSON.
    }
    throw new ApiError(response.status, body)
  }

  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

async function refreshSession(): Promise<AuthSession | null> {
  if (refreshInFlight) return refreshInFlight

  const session = getSession()
  if (!session) return null
  const revision = sessionRevision

  refreshInFlight = (async () => {
    const response = await fetch(`${API_BASE_URL}/v1/auth/refresh`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken: session.refreshToken }),
    })

    if (!response.ok) {
      if (revision === sessionRevision && getSession()?.refreshToken === session.refreshToken) {
        clearSession()
      }
      return null
    }

    const refreshed = (await response.json()) as AuthSession
    if (revision !== sessionRevision || getSession()?.refreshToken !== session.refreshToken) {
      return null
    }
    saveSession(refreshed)
    return refreshed
  })()

  try {
    return await refreshInFlight
  } finally {
    refreshInFlight = null
  }
}

export async function apiRequest<T>(
  path: string,
  options: RequestInit = {},
  authenticated = true,
  retryAfterRefresh = true,
): Promise<T> {
  const session = getSession()
  const headers = new Headers(options.headers)
  if (options.body) headers.set('Content-Type', 'application/json')
  if (authenticated && session) headers.set('Authorization', `Bearer ${session.accessToken}`)

  const response = await fetch(`${API_BASE_URL}${path}`, { ...options, headers })
  if (response.status === 401 && authenticated && retryAfterRefresh) {
    const refreshed = await refreshSession()
    if (refreshed) return apiRequest<T>(path, options, authenticated, false)
  }

  return parseResponse<T>(response)
}

export async function logout() {
  const session = getSession()
  clearSession()
  if (!session) return

  try {
    await apiRequest<void>(
      '/v1/auth/logout',
      { method: 'POST', body: JSON.stringify({ refreshToken: session.refreshToken }) },
      false,
    )
  } catch {
    // Local logout must still succeed if the API is unavailable.
  }
}
