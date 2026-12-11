import { ApiError } from './api'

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
  | 'CANCELLED'

export const jobStatusOptions: JobStatus[] = [
  'REQUESTED',
  'DISPATCHING',
  'OFFERED',
  'ACCEPTED',
  'EN_ROUTE',
  'ARRIVED',
  'COMPLETED',
  'CANCELLED',
  'NO_OPERATOR_AVAILABLE',
  'MANUAL_DISPATCH',
  'PAYMENT_PENDING',
  'PAID',
  'PAYMENT_FAILED',
  'DISPUTED',
  'DRAFT',
]

export type JobLocation = {
  latitude: number
  longitude: number
  accuracyMeters: number | null
}

export type Job = {
  jobId: string
  publicReference: string
  status: JobStatus
  origin: string
  vehicleId: string | null
  vehicleType: string
  situationType: string
  notes: string | null
  location: JobLocation
  // Satellite SMS jobs return the object with every field null.
  riderContact: {
    fullName: string | null
    phone: string | null
    emergencyContactName: string | null
    emergencyContactPhone: string | null
  } | null
  requestedAt: string
  acceptedAt: string | null
  enRouteAt: string | null
  arrivedAt: string | null
  completedAt: string | null
  completionNotes: string | null
  operatorId: string | null
  tracking: unknown
}

export const CONCURRENT_UPDATE_MESSAGE = 'Someone else updated this job; refreshed — try again if needed.'
export const OPERATOR_NOT_APPROVED_MESSAGE = "Your operator account isn't approved; contact TrailRescue support."

export const vehicleTypeOptions = ['OTHER', 'ATV', 'UTV', 'FOUR_BY_FOUR', 'MOTORCYCLE', 'DIRT_BIKE'] as const
export type VehicleType = (typeof vehicleTypeOptions)[number]

export const situationTypeOptions = [
  'OTHER',
  'MECHANICAL_BREAKDOWN',
  'STUCK',
  'ROLLOVER',
  'FLAT_TIRE',
  'OUT_OF_FUEL',
  'ACCIDENT',
] as const
export type SituationType = (typeof situationTypeOptions)[number]

export type LoadState = 'loading' | 'ready' | 'empty' | 'error'

export function errorMessage(error: unknown) {
  if (error instanceof ApiError) return error.message
  if (error instanceof Error) return error.message
  return 'Something went wrong. Please try again.'
}

export function humanize(value: string) {
  return value.toLowerCase().replaceAll('_', ' ').replace(/\b\w/g, (letter) => letter.toUpperCase())
}

export function formatDate(value: string | null) {
  if (!value) return 'Not available'
  return new Intl.DateTimeFormat(undefined, {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(new Date(value))
}

export function formatTime(value: string | number | null) {
  if (value == null) return 'Not available'
  return new Intl.DateTimeFormat(undefined, { timeStyle: 'short' }).format(new Date(value))
}

/** Coarse "N min ago" text relative to a caller-supplied clock so render stays pure. */
export function formatAge(value: string | number, now: number) {
  const seconds = Math.max(0, Math.round((now - new Date(value).getTime()) / 1000))
  if (seconds < 45) return 'just now'
  const minutes = Math.round(seconds / 60)
  if (minutes < 60) return `${minutes} min ago`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours} h ${minutes % 60} min ago`
  return `on ${formatDate(new Date(value).toISOString())}`
}

export function mapUrl(location: Pick<JobLocation, 'latitude' | 'longitude'>) {
  return `https://www.openstreetmap.org/?mlat=${encodeURIComponent(location.latitude)}&mlon=${encodeURIComponent(location.longitude)}#map=15/${encodeURIComponent(location.latitude)}/${encodeURIComponent(location.longitude)}`
}

export function statusClass(status: string) {
  return status.toLowerCase().replaceAll('_', '-')
}

export function isRiderContactAvailable(contact: Job['riderContact']) {
  return Boolean(contact && (contact.fullName || contact.phone))
}
