import { useState } from 'react';
import {
  Alert,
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
  type JobView,
} from './api';

export type TrackedJob = JobView | CreateRescueResponse;

function hasDetail(job: TrackedJob): job is JobView {
  return 'requestedAt' in job;
}

function messageFor(error: unknown) {
  if (error instanceof ApiError || error instanceof Error) return error.message;
  return 'The request could not be completed. Check your connection and try again.';
}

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
      copy: 'An operator is assigned. The current API does not provide the rider app with an operator name, phone number, vehicle, or arrival estimate.',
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
    return { title: 'Recovery complete', copy: 'This recovery request is complete.' };
  }
  return {
    title: status.replaceAll('_', ' ').toLowerCase().replace(/^\w/, (letter) => letter.toUpperCase()),
    copy: 'Your latest rescue status is shown below. Keep your phone available while the request remains active.',
  };
}

export function JobStatusScreen({
  error,
  job,
  lastUpdatedAt,
  onBack,
  onRefresh,
  onUpdated,
  refreshing,
}: {
  error: string;
  job: TrackedJob;
  lastUpdatedAt: number | null;
  onBack: () => void;
  onRefresh: () => void;
  onUpdated: (job: JobView) => void;
  refreshing: boolean;
}) {
  const [cancelReason, setCancelReason] = useState('');
  const [cancelling, setCancelling] = useState(false);
  const [cancelError, setCancelError] = useState('');
  const content = presentation(job.status);
  const canCancel = ['REQUESTED', 'DISPATCHING', 'OFFERED', 'ACCEPTED', 'NO_OPERATOR_AVAILABLE'].includes(job.status);

  function confirmCancel() {
    const reason = cancelReason.trim();
    if (!reason) {
      setCancelError('Enter a brief cancellation reason.');
      return;
    }
    Alert.alert(
      job.status === 'ACCEPTED' ? 'Cancel after operator acceptance?' : 'Cancel rescue request?',
      job.status === 'ACCEPTED'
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
      setCancelError(messageFor(requestError));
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

        {hasDetail(job) ? (
          <View style={styles.detailsCard}>
            <Detail label="Requested" value={new Date(job.requestedAt).toLocaleString()} />
            {job.acceptedAt ? <Detail label="Accepted" value={new Date(job.acceptedAt).toLocaleString()} /> : null}
            <Detail label="Vehicle type" value={job.vehicleType.replaceAll('_', ' ')} />
            <Detail label="Situation" value={job.situationType.replaceAll('_', ' ')} />
            <Detail
              label="Location"
              value={`${job.location.latitude.toFixed(6)}, ${job.location.longitude.toFixed(6)}${
                job.location.accuracyMeters ? ` · approximately ${Math.round(job.location.accuracyMeters)} m` : ''
              }`}
            />
            {job.notes ? <Detail label="Notes" value={job.notes} /> : null}
            {job.status === 'ACCEPTED' && job.operatorId ? (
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

        <Text style={styles.safety}>
          TrailRescue coordinates recovery operators and is not emergency services. If anyone is injured or in immediate danger, contact local emergency services.
        </Text>
      </ScrollView>
    </SafeAreaView>
  );
}

function Detail({ label, value }: { label: string; value: string }) {
  return (
    <View style={styles.detail}>
      <Text style={styles.detailLabel}>{label}</Text>
      <Text style={styles.detailValue}>{value}</Text>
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
  safety: { color: '#68756d', fontSize: 12, lineHeight: 18 },
});
