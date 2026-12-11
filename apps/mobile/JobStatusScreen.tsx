import { useEffect, useState } from 'react';
import {
  Alert,
  Linking,
  Platform,
  Pressable,
  SafeAreaView,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import {
  ApiError,
  apiRequest,
  clearActiveJobId,
  type CreateRescueResponse,
  type JobStatus,
  type JobTracking,
  type JobView,
  type OperatorLocation,
} from './api';

export type TrackedJob = JobView | CreateRescueResponse;

function hasDetail(job: TrackedJob): job is JobView {
  return 'requestedAt' in job;
}

function messageFor(error: unknown) {
  if (error instanceof ApiError || error instanceof Error) return error.message;
  return 'The request could not be completed. Check your connection and try again.';
}

// Client-side fallback matching the API freshness window, so a location that ages while polling
// is failing (offline, backgrounded) is still flagged even if the last server response said fresh.
const LOCATION_STALE_AFTER_MS = 10 * 60 * 1000;
// If the job snapshot itself has not refreshed for this long, the ETA in it is no longer trustworthy.
const SNAPSHOT_STALE_AFTER_MS = 2 * 60 * 1000;

const operatorAssignedStatuses: JobStatus[] = ['ACCEPTED', 'EN_ROUTE', 'ARRIVED'];
const cancellableStatuses: JobStatus[] = [
  'REQUESTED',
  'DISPATCHING',
  'OFFERED',
  'ACCEPTED',
  'EN_ROUTE',
  'ARRIVED',
  'NO_OPERATOR_AVAILABLE',
];
const dismissibleStatuses: JobStatus[] = ['COMPLETED', 'PAID', 'CANCELLED'];

function presentation(status: JobStatus) {
  if (status === 'REQUESTED' || status === 'DISPATCHING' || status === 'OFFERED') {
    return {
      title: 'Looking for an operator',
      copy: 'Your request is active. Keep your phone available and move only if remaining here becomes unsafe.',
    };
  }
  if (status === 'ACCEPTED') {
    return {
      title: 'An operator accepted',
      copy: 'An operator has accepted your request and is preparing to head out. Their contact details appear below when available. Stay with your vehicle if it is safe and keep your phone available.',
    };
  }
  if (status === 'EN_ROUTE') {
    return {
      title: 'Operator is on the way',
      copy: 'Your operator is travelling to your reported location. Any arrival time shown is an approximate estimate; terrain and conditions can change it.',
    };
  }
  if (status === 'ARRIVED') {
    return {
      title: 'Operator has arrived',
      copy: 'Your operator reports arriving at your reported location. If it is safe, make yourself visible. Call them if you cannot see each other.',
    };
  }
  if (status === 'NO_OPERATOR_AVAILABLE') {
    return {
      title: 'No operator is available',
      copy: 'No operator accepted within the dispatch window. Do not remain in an unsafe location. Seek another safe recovery option, and contact emergency services if anyone is injured or in danger.',
    };
  }
  if (status === 'CANCELLED') {
    return {
      title: 'Request cancelled',
      copy: 'This recovery request is closed. No operator should be expected through this request.',
    };
  }
  if (status === 'COMPLETED' || status === 'PAID') {
    return {
      title: 'Rescue completed',
      copy: 'The operator marked this recovery complete. If you need help again, start a new request from rider home.',
    };
  }
  return {
    title: status.replaceAll('_', ' ').toLowerCase().replace(/^\w/, (letter) => letter.toUpperCase()),
    copy: 'Your latest rescue status is shown below. Keep your phone available while the request remains active.',
  };
}

function formatAgo(timestampMs: number, nowMs: number) {
  const minutes = Math.floor(Math.max(0, nowMs - timestampMs) / 60000);
  if (minutes < 1) return 'less than a minute ago';
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  return `${hours} hr${hours === 1 ? '' : 's'} ago`;
}

function formatTimestamp(value: string) {
  return new Date(value).toLocaleString();
}

function dialablePhone(phone: string) {
  // Keep a leading + and digits only so the tel: URL is well-formed on both platforms.
  const trimmed = phone.trim();
  return `${trimmed.startsWith('+') ? '+' : ''}${trimmed.replace(/[^0-9]/g, '')}`;
}

function openStreetMapUrl(location: OperatorLocation) {
  const { latitude, longitude } = location;
  return `https://www.openstreetmap.org/?mlat=${latitude}&mlon=${longitude}#map=15/${latitude}/${longitude}`;
}

function platformMapUrl(location: OperatorLocation) {
  const { latitude, longitude } = location;
  // Explicit per-platform handlers: Apple Maps on iOS, the geo: intent on Android, OpenStreetMap elsewhere.
  const label = encodeURIComponent('Approximate operator location');
  if (Platform.OS === 'ios') return `https://maps.apple.com/?ll=${latitude},${longitude}&q=${label}`;
  if (Platform.OS === 'android') return `geo:${latitude},${longitude}?q=${latitude},${longitude}(${label})`;
  return openStreetMapUrl(location);
}

async function callOperator(phone: string) {
  const dialable = dialablePhone(phone);
  try {
    if (dialable.replace('+', '').length === 0) throw new Error('No dialable number');
    await Linking.openURL(`tel:${dialable}`);
  } catch {
    // Simulators, tablets, and some restricted devices cannot place calls.
    Alert.alert(
      'Could not start a call',
      `This device could not open the phone dialer. Dial ${phone} manually. If anyone is injured or in immediate danger, contact local emergency services.`,
    );
  }
}

async function openOperatorMap(location: OperatorLocation) {
  try {
    await Linking.openURL(platformMapUrl(location));
  } catch {
    try {
      await Linking.openURL(openStreetMapUrl(location));
    } catch {
      Alert.alert('Could not open a map', 'No map application or browser is available on this device.');
    }
  }
}

export function JobStatusScreen({
  error,
  job,
  lastUpdatedAt,
  onBack,
  onDone,
  onRefresh,
  onUpdated,
  refreshing,
}: {
  error: string;
  job: TrackedJob;
  lastUpdatedAt: number | null;
  onBack: () => void;
  onDone: () => void;
  onRefresh: () => void;
  onUpdated: (job: JobView) => void;
  refreshing: boolean;
}) {
  const [cancelReason, setCancelReason] = useState('');
  const [cancelling, setCancelling] = useState(false);
  const [cancelError, setCancelError] = useState('');
  const content = presentation(job.status);
  const canCancel = cancellableStatuses.includes(job.status);
  const canDismiss = dismissibleStatuses.includes(job.status);
  const operatorAssigned = operatorAssignedStatuses.includes(job.status);
  const tracking = hasDetail(job) && operatorAssigned ? job.tracking : null;

  function confirmCancel() {
    const reason = cancelReason.trim();
    if (!reason) {
      setCancelError('Enter a brief cancellation reason.');
      return;
    }
    Alert.alert(
      operatorAssigned ? 'Cancel after operator acceptance?' : 'Cancel rescue request?',
      job.status === 'ARRIVED'
        ? 'Your operator reports being at your location. They will no longer be expected to help through this job.'
        : job.status === 'EN_ROUTE'
          ? 'Your operator is already on the way. They will no longer be expected to respond through this job.'
          : operatorAssigned
            ? 'The assigned operator will no longer be expected to respond through this job.'
            : 'Dispatch will stop for this request.',
      [
        { text: 'Keep request', style: 'cancel' },
        {
          text: 'Cancel request',
          style: 'destructive',
          onPress: () => void cancel(reason),
        },
      ],
    );
  }

  async function cancel(reason: string) {
    setCancelling(true);
    setCancelError('');
    try {
      const cancelled = await apiRequest<JobView>(`/v1/jobs/${job.jobId}/cancel`, {
        method: 'POST',
        body: JSON.stringify({ reason }),
      });
      await clearActiveJobId();
      onUpdated(cancelled);
    } catch (requestError) {
      if (requestError instanceof ApiError && requestError.code === 'JOB_INVALID_STATE') {
        // The job moved on (for example it was completed or already cancelled by an earlier
        // attempt whose response was lost). Load the current state instead of retrying blindly.
        setCancelError('This request can no longer be cancelled. Showing its latest status.');
        onRefresh();
      } else if (requestError instanceof ApiError && requestError.code === 'CONCURRENT_UPDATE') {
        // Another change (usually an operator status update) landed at the same moment.
        setCancelError('This job was just updated; check the status and try again if needed.');
        onRefresh();
      } else {
        setCancelError(`${messageFor(requestError)} Your request has not been cancelled yet; you can try again.`);
      }
    } finally {
      setCancelling(false);
    }
  }

  return (
    <SafeAreaView style={styles.safeArea}>
      <ScrollView contentContainerStyle={styles.page} keyboardShouldPersistTaps="handled">
        <Pressable onPress={onBack}><Text style={styles.back}>← Rider home</Text></Pressable>
        <Text style={styles.eyebrow}>Rescue status</Text>
        <Text style={styles.reference}>{job.publicReference}</Text>
        <View style={[styles.statusCard, job.status === 'NO_OPERATOR_AVAILABLE' && styles.statusCardWarning]}>
          <Text style={styles.statusTitle}>{content.title}</Text>
          <Text style={styles.statusCopy}>{content.copy}</Text>
          <View style={styles.pill}>
            <Text style={styles.pillText}>{job.status === 'OFFERED' ? 'DISPATCHING' : job.status.replaceAll('_', ' ')}</Text>
          </View>
        </View>

        <Text style={styles.safetyBanner}>
          TrailRescue coordinates recovery operators and is not emergency services. If anyone is injured or in immediate danger, call 911 or your local emergency number.
        </Text>

        {tracking ? (
          <TrackingCard lastUpdatedAt={lastUpdatedAt} status={job.status} tracking={tracking} />
        ) : null}

        {hasDetail(job) ? (
          <View style={styles.detailsCard}>
            <Detail label="Requested" value={formatTimestamp(job.requestedAt)} />
            {job.acceptedAt ? <Detail label="Accepted" value={formatTimestamp(job.acceptedAt)} /> : null}
            {job.enRouteAt ? <Detail label="On the way" value={formatTimestamp(job.enRouteAt)} /> : null}
            {job.arrivedAt ? <Detail label="Arrived" value={formatTimestamp(job.arrivedAt)} /> : null}
            {job.completedAt ? <Detail label="Completed" value={formatTimestamp(job.completedAt)} /> : null}
            {(job.status === 'COMPLETED' || job.status === 'PAID') && job.completionNotes ? (
              <Detail label="Operator completion notes" plain value={job.completionNotes} />
            ) : null}
            <Detail label="Vehicle type" value={job.vehicleType.replaceAll('_', ' ')} />
            <Detail label="Situation" value={job.situationType.replaceAll('_', ' ')} />
            <Detail
              label="Location"
              value={`${job.location.latitude.toFixed(6)}, ${job.location.longitude.toFixed(6)}${
                job.location.accuracyMeters ? ` · approximately ${Math.round(job.location.accuracyMeters)} m` : ''
              }`}
            />
            {job.notes ? <Detail label="Notes" plain value={job.notes} /> : null}
            {operatorAssigned && job.operatorId && !tracking ? (
              <Detail label="Operator assignment" value="Confirmed by TrailRescue" />
            ) : null}
          </View>
        ) : (
          <Text style={styles.help}>Full job details will appear when the next status refresh succeeds.</Text>
        )}

        <View style={styles.refreshRow}>
          <Text style={styles.help}>
            {lastUpdatedAt ? `Last updated ${new Date(lastUpdatedAt).toLocaleTimeString()}` : 'Waiting for first status update'}
          </Text>
          <Pressable disabled={refreshing} onPress={onRefresh}>
            <Text style={styles.refreshAction}>{refreshing ? 'Refreshing…' : 'Refresh now'}</Text>
          </Pressable>
        </View>
        {error ? <Text style={styles.error}>{error} Status updates will retry while the app is open.</Text> : null}

        {canCancel ? (
          <View style={styles.cancelCard}>
            <Text style={styles.cancelTitle}>
              {job.status === 'NO_OPERATOR_AVAILABLE' ? 'Close this request' : 'Need to cancel?'}
            </Text>
            <Text style={styles.help}>Provide a brief reason. Cancellation requires confirmation.</Text>
            <TextInput
              editable={!cancelling}
              maxLength={80}
              onChangeText={setCancelReason}
              placeholder="Reason for cancellation"
              placeholderTextColor="#8a958d"
              style={styles.input}
              value={cancelReason}
            />
            {cancelError ? <Text style={styles.error}>{cancelError}</Text> : null}
            <Pressable
              disabled={cancelling}
              onPress={confirmCancel}
              style={[styles.cancelButton, cancelling && styles.disabled]}
            >
              <Text style={styles.cancelButtonText}>{cancelling ? 'Cancelling…' : 'Cancel rescue request'}</Text>
            </Pressable>
          </View>
        ) : null}

        {canDismiss ? (
          <Pressable onPress={onDone} style={({ pressed }) => [styles.doneButton, pressed && styles.disabled]}>
            <Text style={styles.doneButtonText}>Done</Text>
          </Pressable>
        ) : null}
      </ScrollView>
    </SafeAreaView>
  );
}

function TrackingCard({
  lastUpdatedAt,
  status,
  tracking,
}: {
  lastUpdatedAt: number | null;
  status: JobStatus;
  tracking: JobTracking;
}) {
  const [now, setNow] = useState(() => Date.now());

  // Keep relative ages ("updated 4 min ago") honest even when polling is failing or paused.
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 15000);
    return () => clearInterval(timer);
  }, []);

  // The API only sends a location that is fresh and captured after acceptance, rounded to ~100 m.
  // A null location is the normal state right after acceptance, so it is not treated as an alarm there.
  const location = tracking.latestLocation;
  const capturedAtMs = location ? new Date(location.capturedAt).getTime() : NaN;
  const hasLocation = location !== null && !Number.isNaN(capturedAtMs);
  const locationAged = !hasLocation || now - capturedAtMs > LOCATION_STALE_AFTER_MS;
  const snapshotAged = lastUpdatedAt === null || now - lastUpdatedAt > SNAPSHOT_STALE_AFTER_MS;
  const showEta =
    status !== 'ARRIVED' && hasLocation && tracking.etaMinutes !== null && !tracking.stale && !locationAged && !snapshotAged;

  let freshness: { text: string; warn: boolean };
  if (!hasLocation) {
    if (status === 'ACCEPTED') {
      freshness = {
        text: "Waiting for the operator's location. It appears here after their next location update, along with an arrival estimate.",
        warn: false,
      };
    } else if (status === 'EN_ROUTE') {
      freshness = {
        text: 'Operator location unavailable right now. Operators often lose signal on the trail. Call the operator if you need an update.',
        warn: true,
      };
    } else {
      freshness = { text: 'Operator location is not shown. Call the operator if you cannot find each other.', warn: false };
    }
  } else if (locationAged) {
    // Fresh when the server sent it, but status updates have not refreshed since.
    freshness = {
      text: `Operator location last updated ${formatAgo(capturedAtMs, now)} and may be out of date. Call the operator if you need an update.`,
      warn: true,
    };
  } else {
    freshness = { text: `Approximate operator location updated ${formatAgo(capturedAtMs, now)}`, warn: false };
  }

  return (
    <View style={styles.trackingCard}>
      <Text style={styles.detailLabel}>Your operator</Text>
      <Text style={styles.operatorName}>{tracking.operatorDisplayName}</Text>
      <Pressable
        accessibilityHint="Opens the phone dialer"
        accessibilityRole="button"
        onPress={() => void callOperator(tracking.operatorPhone)}
        style={({ pressed }) => [styles.callButton, pressed && styles.disabled]}
      >
        <Text style={styles.callButtonText}>Call {tracking.operatorPhone}</Text>
      </Pressable>

      {status !== 'ARRIVED' && hasLocation ? (
        showEta ? (
          <View style={styles.etaBlock}>
            <Text style={styles.etaValue}>About {tracking.etaMinutes} min (estimate, straight-line)</Text>
            <Text style={styles.note}>Based on straight-line distance. Trail conditions can make the actual arrival much later.</Text>
          </View>
        ) : (
          <Text style={styles.note}>
            {snapshotAged && !locationAged
              ? 'Arrival estimate hidden because status updates have not refreshed recently.'
              : 'Arrival estimate unavailable.'}
          </Text>
        )
      ) : null}

      <Text style={freshness.warn ? styles.warning : styles.note}>{freshness.text}</Text>

      {location && hasLocation ? (
        <Pressable accessibilityRole="link" onPress={() => void openOperatorMap(location)}>
          <Text style={styles.refreshAction}>View approximate operator location on map</Text>
        </Pressable>
      ) : null}
    </View>
  );
}

function Detail({ label, plain = false, value }: { label: string; plain?: boolean; value: string }) {
  return (
    <View style={styles.detail}>
      <Text style={styles.detailLabel}>{label}</Text>
      <Text style={[styles.detailValue, plain && styles.detailValuePlain]}>{value}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  safeArea: { flex: 1, backgroundColor: '#f3f4ed' },
  page: { gap: 17, padding: 20, paddingBottom: 48 },
  back: { marginBottom: 6, color: '#456650', fontWeight: '800' },
  eyebrow: { color: '#58715f', fontSize: 12, fontWeight: '900', letterSpacing: 1.2, textTransform: 'uppercase' },
  reference: { color: '#17211c', fontSize: 16, fontWeight: '900' },
  statusCard: { gap: 13, padding: 21, borderRadius: 16, backgroundColor: '#173f2c' },
  statusCardWarning: { backgroundColor: '#793329' },
  statusTitle: { color: '#f6f8f0', fontSize: 30, fontWeight: '900', letterSpacing: -0.8 },
  statusCopy: { color: '#d7e2d9', fontSize: 15, lineHeight: 22 },
  pill: { alignSelf: 'flex-start', paddingHorizontal: 10, paddingVertical: 6, borderRadius: 999, backgroundColor: 'rgba(255,255,255,0.14)' },
  pillText: { color: '#eef4ab', fontSize: 11, fontWeight: '900', letterSpacing: 0.7 },
  detailsCard: { gap: 13, padding: 18, borderWidth: 1, borderColor: '#d8dfd5', borderRadius: 14, backgroundColor: '#ffffff' },
  detail: { gap: 4, paddingBottom: 10, borderBottomWidth: 1, borderBottomColor: '#edf0ea' },
  detailLabel: { color: '#728078', fontSize: 11, fontWeight: '900', letterSpacing: 0.7, textTransform: 'uppercase' },
  detailValue: { color: '#26332b', fontSize: 15, fontWeight: '700', lineHeight: 21, textTransform: 'capitalize' },
  refreshRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 12 },
  refreshAction: { color: '#315e40', fontWeight: '900' },
  help: { flex: 1, color: '#68756d', fontSize: 12, lineHeight: 18 },
  error: { padding: 12, borderRadius: 8, color: '#8b3025', backgroundColor: '#fae8e4', lineHeight: 19 },
  cancelCard: { gap: 12, padding: 18, borderWidth: 1, borderColor: '#e2c4bd', borderRadius: 14, backgroundColor: '#fffaf8' },
  cancelTitle: { color: '#51332d', fontSize: 18, fontWeight: '900' },
  input: { minHeight: 50, paddingHorizontal: 14, borderWidth: 1, borderColor: '#d3c5c0', borderRadius: 9, color: '#17211c', backgroundColor: '#ffffff' },
  cancelButton: { alignItems: 'center', justifyContent: 'center', minHeight: 50, borderRadius: 9, backgroundColor: '#a23d30' },
  cancelButtonText: { color: '#ffffff', fontWeight: '900' },
  disabled: { opacity: 0.55 },
  note: { color: '#68756d', fontSize: 12, lineHeight: 18 },
  safetyBanner: { padding: 12, borderRadius: 10, color: '#4f3b16', backgroundColor: '#fbf1d9', fontSize: 13, fontWeight: '700', lineHeight: 19 },
  detailValuePlain: { textTransform: 'none' },
  trackingCard: { gap: 12, padding: 18, borderWidth: 1, borderColor: '#c9d8c4', borderRadius: 14, backgroundColor: '#ffffff' },
  operatorName: { color: '#17211c', fontSize: 22, fontWeight: '900' },
  callButton: { alignItems: 'center', justifyContent: 'center', minHeight: 50, borderRadius: 9, backgroundColor: '#23573b' },
  callButtonText: { color: '#ffffff', fontSize: 15, fontWeight: '900' },
  etaBlock: { gap: 4 },
  etaValue: { color: '#17211c', fontSize: 20, fontWeight: '900' },
  warning: { padding: 12, borderRadius: 8, color: '#6b4a0f', backgroundColor: '#fbefd2', lineHeight: 19 },
  doneButton: { alignItems: 'center', justifyContent: 'center', minHeight: 50, borderRadius: 9, backgroundColor: '#d9e361' },
  doneButtonText: { color: '#1e2717', fontSize: 15, fontWeight: '900' },
});
