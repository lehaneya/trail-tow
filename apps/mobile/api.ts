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

type ApiErrorBody = {
  code?: string;
  message?: string;
};

const SESSION_KEY = 'trailrescue.rider.session';
const API_URL = process.env.EXPO_PUBLIC_TRAILRESCUE_API_URL ?? 'http://10.0.2.2:8080';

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

async function refreshSession(): Promise<AuthSession | null> {
  const session = await getSession();
  if (!session) return null;

  const response = await fetch(`${API_URL}/v1/auth/refresh`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ refreshToken: session.refreshToken }),
  });
  if (!response.ok) {
    await clearSession();
    return null;
  }

  const refreshed = (await response.json()) as AuthSession;
  await saveSession(refreshed);
  return refreshed;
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
