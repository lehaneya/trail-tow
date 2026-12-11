import * as SecureStore from 'expo-secure-store';

export type AuthSession = {
  accessToken: string;
  refreshToken: string;
  expiresInSeconds: number;
  user: {
    id: string;
    email: string;
    fullName: string;
    roles: ('RIDER' | 'OPERATOR' | 'ADMIN')[];
  };
};

export type VehicleType = 'MOTORCYCLE' | 'ATV' | 'UTV' | 'FOUR_BY_FOUR' | 'DIRT_BIKE' | 'OTHER';
export type SituationType =
  | 'MECHANICAL_BREAKDOWN'
  | 'STUCK'
  | 'ROLLOVER'
  | 'FLAT_TIRE'
  | 'OUT_OF_FUEL'
  | 'ACCIDENT'
  | 'OTHER';
export type JobStatus =
  | 'DRAFT'
  | 'REQUESTED'
  | 'DISPATCHING'
  | 'OFFERED'
  | 'ACCEPTED'
  | 'EN_ROUTE'
  | 'ARRIVED'
  | 'COMPLETED'
  | 'PAYMENT_PENDING'
  | 'PAID'
  | 'PAYMENT_FAILED'
  | 'DISPUTED'
  | 'NO_OPERATOR_AVAILABLE'
  | 'MANUAL_DISPATCH'
  | 'CANCELLED';

export type Vehicle = {
  id: string;
  type: VehicleType;
  make: string | null;
  model: string | null;
  year: number | null;
  color: string | null;
  notes: string | null;
};

export type RiderProfile = {
  email: string;
  fullName: string;
  phone: string | null;
  emergencyContactName: string | null;
  emergencyContactPhone: string | null;
  vehicles: Vehicle[];
};

export type JobView = {
  jobId: string;
  publicReference: string;
  status: JobStatus;
  origin: 'APP' | 'SATELLITE_SMS' | 'SATELLITE_EMAIL' | 'ADMIN';
  vehicleId: string;
  vehicleType: VehicleType;
  situationType: SituationType;
  notes: string | null;
  location: {
    latitude: number;
    longitude: number;
    accuracyMeters: number | null;
  };
  riderContact: {
    fullName: string;
    phone: string | null;
    emergencyContactName: string | null;
    emergencyContactPhone: string | null;
  } | null;
  requestedAt: string;
  acceptedAt: string | null;
  enRouteAt: string | null;
  arrivedAt: string | null;
  completedAt: string | null;
  completionNotes: string | null;
  operatorId: string | null;
  /**
   * Assigned-operator progress. The API returns it only to the job's own rider while the job is
   * ACCEPTED, EN_ROUTE or ARRIVED; it is null in every other state.
   */
  tracking: JobTracking | null;
};

/** Rounded by the API to 3 decimals (~100 m) for privacy. Display only as an approximate point. */
export type OperatorLocation = {
  latitude: number;
  longitude: number;
  /** Always null from the API; do not display or depend on it. */
  accuracyMeters: null;
  capturedAt: string;
};

export type JobTracking = {
  operatorDisplayName: string;
  operatorPhone: string;
  latestLocation: OperatorLocation | null;
  /**
   * True when no usable location exists. latestLocation is non-null only when it is fresh and was
   * captured at or after acceptedAt; otherwise it is null, stale is true and etaMinutes is null.
   */
  stale: boolean;
  /** Straight-line estimate rounded to 5-minute steps; null when stale or missing. */
  etaMinutes: number | null;
  etaApproximate: boolean;
};

export type CreateRescueResponse = {
  jobId: string;
  publicReference: string;
  status: JobStatus;
  message: string;
};

type ApiErrorBody = {
  code?: string;
  message?: string;
};

const SESSION_KEY = 'trailrescue.rider.session';
const ACTIVE_JOB_KEY = 'trailrescue.rider.active-job-id';
const API_URL = process.env.EXPO_PUBLIC_TRAILRESCUE_API_URL ?? 'http://10.0.2.2:8080';
let refreshInFlight: Promise<AuthSession | null> | null = null;

export class ApiError extends Error {
  code: string;
  status: number;

  constructor(status: number, body: ApiErrorBody) {
    super(body.message ?? 'The request could not be completed.');
    this.name = 'ApiError';
    this.status = status;
    this.code = body.code ?? 'REQUEST_FAILED';
  }
}

export async function getSession(): Promise<AuthSession | null> {
  const value = await SecureStore.getItemAsync(SESSION_KEY);
  if (!value) return null;
  try {
    return JSON.parse(value) as AuthSession;
  } catch {
    await SecureStore.deleteItemAsync(SESSION_KEY);
    return null;
  }
}

export async function saveSession(session: AuthSession) {
  await SecureStore.setItemAsync(SESSION_KEY, JSON.stringify(session));
}

export async function clearSession() {
  await SecureStore.deleteItemAsync(SESSION_KEY);
}

export async function getStoredActiveJobId(): Promise<string | null> {
  return SecureStore.getItemAsync(ACTIVE_JOB_KEY);
}

export async function saveActiveJobId(jobId: string) {
  await SecureStore.setItemAsync(ACTIVE_JOB_KEY, jobId);
}

export async function clearActiveJobId() {
  await SecureStore.deleteItemAsync(ACTIVE_JOB_KEY);
}

async function parseResponse<T>(response: Response): Promise<T> {
  if (!response.ok) {
    let body: ApiErrorBody = {};
    try {
      body = (await response.json()) as ApiErrorBody;
    } catch {
      // Keep the stable fallback when a device network layer returns non-JSON.
    }
    throw new ApiError(response.status, body);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

async function performRefresh(): Promise<AuthSession | null> {
  const session = await getSession();
  if (!session) return null;

  const response = await fetch(`${API_URL}/v1/auth/refresh`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ refreshToken: session.refreshToken }),
  });
  if (response.status === 401) {
    await clearSession();
    return null;
  }

  const refreshed = await parseResponse<AuthSession>(response);
  await saveSession(refreshed);
  return refreshed;
}

async function refreshSession(): Promise<AuthSession | null> {
  if (!refreshInFlight) {
    refreshInFlight = performRefresh().finally(() => {
      refreshInFlight = null;
    });
  }
  return refreshInFlight;
}

export async function apiRequest<T>(
  path: string,
  options: RequestInit = {},
  authenticated = true,
  retryAfterRefresh = true,
): Promise<T> {
  const session = await getSession();
  const headers = new Headers(options.headers);
  if (options.body) headers.set('Content-Type', 'application/json');
  if (authenticated && session) headers.set('Authorization', `Bearer ${session.accessToken}`);

  const response = await fetch(`${API_URL}${path}`, { ...options, headers });
  if (response.status === 401 && authenticated && retryAfterRefresh) {
    const refreshed = await refreshSession();
    if (refreshed) return apiRequest<T>(path, options, authenticated, false);
  }
  return parseResponse<T>(response);
}

export async function logout() {
  const session = await getSession();
  await clearSession();
  if (!session) return;
  try {
    await apiRequest<void>(
      '/v1/auth/logout',
      { method: 'POST', body: JSON.stringify({ refreshToken: session.refreshToken }) },
      false,
    );
  } catch {
    // Device logout remains complete when the API is unreachable.
  }
}
