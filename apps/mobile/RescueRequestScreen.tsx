import * as Location from 'expo-location';
import { useMemo, useState } from 'react';
import {
  ActivityIndicator,
  KeyboardAvoidingView,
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
  saveActiveJobId,
  type CreateRescueResponse,
  type RiderProfile,
  type SituationType,
  type Vehicle,
} from './api';

type RescueLocation = {
  latitude: number;
  longitude: number;
  accuracyMeters: number;
  capturedAt: number;
  source: 'device' | 'manual';
};

type RescueBody = {
  vehicleId: string;
  vehicleType: Vehicle['type'];
  situationType: SituationType;
  notes: string | null;
  location: {
    latitude: number;
    longitude: number;
    accuracyMeters: number;
  };
};

const situations: { value: Exclude<SituationType, 'OTHER'>; label: string }[] = [
  { value: 'MECHANICAL_BREAKDOWN', label: 'Mechanical breakdown' },
  { value: 'STUCK', label: 'Stuck' },
  { value: 'ROLLOVER', label: 'Rollover' },
  { value: 'FLAT_TIRE', label: 'Flat tire' },
  { value: 'OUT_OF_FUEL', label: 'Out of fuel' },
  { value: 'ACCIDENT', label: 'Accident without immediate danger' },
];

function messageFor(error: unknown) {
  if (error instanceof ApiError || error instanceof Error) return error.message;
  return 'The request could not be completed. Check your connection and try again.';
}

function createUuid() {
  if (typeof globalThis.crypto?.randomUUID === 'function') return globalThis.crypto.randomUUID();
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (character) => {
    const random = Math.floor(Math.random() * 16);
    const value = character === 'x' ? random : (random & 0x3) | 0x8;
    return value.toString(16);
  });
}

function vehicleName(vehicle: Vehicle) {
  return [vehicle.year, vehicle.make, vehicle.model].filter(Boolean).join(' ') || vehicle.type.replaceAll('_', ' ');
}

function Choice({
  active,
  disabled = false,
  label,
  onPress,
}: {
  active: boolean;
  disabled?: boolean;
  label: string;
  onPress: () => void;
}) {
  return (
    <Pressable
      disabled={disabled}
      onPress={onPress}
      style={[styles.choice, active && styles.choiceActive, disabled && styles.disabled]}
    >
      <Text style={[styles.choiceText, active && styles.choiceTextActive]}>{label}</Text>
    </Pressable>
  );
}

function PrimaryButton({
  children,
  disabled = false,
  onPress,
  secondary = false,
}: {
  children: string;
  disabled?: boolean;
  onPress: () => void;
  secondary?: boolean;
}) {
  return (
    <Pressable
      disabled={disabled}
      onPress={onPress}
      style={[styles.button, secondary && styles.buttonSecondary, disabled && styles.disabled]}
    >
      <Text style={[styles.buttonText, secondary && styles.buttonTextSecondary]}>{children}</Text>
    </Pressable>
  );
}

export function RescueRequestScreen({
  onActiveConflict,
  onBack,
  onCreated,
  onNeedVehicle,
  profile,
}: {
  onActiveConflict: () => void;
  onBack: () => void;
  onCreated: (job: CreateRescueResponse) => void;
  onNeedVehicle: () => void;
  profile: RiderProfile;
}) {
  const eligibleVehicles = useMemo(
    () => profile.vehicles.filter((vehicle) => vehicle.type !== 'OTHER'),
    [profile.vehicles],
  );
  const [step, setStep] = useState<'warning' | 'location' | 'details' | 'review'>('warning');
  const [location, setLocation] = useState<RescueLocation | null>(null);
  const [manualMode, setManualMode] = useState(false);
  const [manualLatitude, setManualLatitude] = useState('');
  const [manualLongitude, setManualLongitude] = useState('');
  const [manualAccuracy, setManualAccuracy] = useState('100');
  const [locationBusy, setLocationBusy] = useState(false);
  const [selectedVehicleId, setSelectedVehicleId] = useState(eligibleVehicles[0]?.id ?? '');
  const [situationType, setSituationType] =
    useState<Exclude<SituationType, 'OTHER'>>('MECHANICAL_BREAKDOWN');
  const [notes, setNotes] = useState('');
  const [accuracyAcknowledged, setAccuracyAcknowledged] = useState(false);
  const [disclaimerAccepted, setDisclaimerAccepted] = useState(false);
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [pendingSubmission, setPendingSubmission] = useState<{ key: string; body: RescueBody } | null>(null);

  const selectedVehicle = profile.vehicles.find((vehicle) => vehicle.id === selectedVehicleId) ?? null;
  const poorAccuracy = Boolean(location && location.accuracyMeters > 100);

  async function captureLocation() {
    setLocationBusy(true);
    setError('');
    try {
      const permission = await Location.requestForegroundPermissionsAsync();
      if (!permission.granted) {
        setManualMode(true);
        setError(
          Platform.OS === 'ios'
            ? 'Location access was not allowed. Enter coordinates manually, or enable TrailRescue in iOS Settings.'
            : 'Location access was not allowed. Enter coordinates manually, or enable TrailRescue in Android app settings.',
        );
        return;
      }
      const captured = await Location.getCurrentPositionAsync({ accuracy: Location.Accuracy.High });
      const accuracy = captured.coords.accuracy;
      if (!accuracy || accuracy <= 0) {
        setManualMode(true);
        setError('The device did not return a usable accuracy estimate. Enter coordinates manually or try again.');
        return;
      }
      if (accuracy > 500) {
        setError('Location accuracy is worse than 500 m. Move to a clearer area, try again, or enter coordinates manually.');
        return;
      }
      setLocation({
        latitude: captured.coords.latitude,
        longitude: captured.coords.longitude,
        accuracyMeters: accuracy,
        capturedAt: captured.timestamp,
        source: 'device',
      });
      setAccuracyAcknowledged(false);
      setManualMode(false);
    } catch (captureError) {
      setManualMode(true);
      setError(messageFor(captureError));
    } finally {
      setLocationBusy(false);
    }
  }

  function useManualLocation() {
    const latitude = Number(manualLatitude);
    const longitude = Number(manualLongitude);
    const accuracyMeters = Number(manualAccuracy);
    if (
      !Number.isFinite(latitude) ||
      latitude < -90 ||
      latitude > 90 ||
      !Number.isFinite(longitude) ||
      longitude < -180 ||
      longitude > 180
    ) {
      setError('Enter latitude from -90 to 90 and longitude from -180 to 180.');
      return;
    }
    if (!Number.isFinite(accuracyMeters) || accuracyMeters <= 0 || accuracyMeters > 500) {
      setError('Estimated accuracy must be greater than 0 and no more than 500 meters.');
      return;
    }
    setLocation({
      latitude,
      longitude,
      accuracyMeters,
      capturedAt: Date.now(),
      source: 'manual',
    });
    setAccuracyAcknowledged(false);
    setError('');
  }

  function proceedFromLocation() {
    if (!location) {
      setError('Capture your location or enter coordinates manually.');
      return;
    }
    if (poorAccuracy && !accuracyAcknowledged) {
      setError('Acknowledge the reduced accuracy before continuing.');
      return;
    }
    setError('');
    setStep('details');
  }

  function proceedToReview() {
    if (!selectedVehicle) {
      setError('Select a saved vehicle.');
      return;
    }
    setError('');
    setStep('review');
  }

  async function submit() {
    if (!location || !selectedVehicle || !disclaimerAccepted || submitting) return;
    const submission = pendingSubmission ?? {
      key: createUuid(),
      body: {
        vehicleId: selectedVehicle.id,
        vehicleType: selectedVehicle.type,
        situationType,
        notes: notes.trim() || null,
        location: {
          latitude: location.latitude,
          longitude: location.longitude,
          accuracyMeters: location.accuracyMeters,
        },
      },
    };
    setPendingSubmission(submission);
    setSubmitting(true);
    setError('');
    try {
      const created = await apiRequest<CreateRescueResponse>('/v1/rescue-requests', {
        method: 'POST',
        headers: { 'Idempotency-Key': submission.key },
        body: JSON.stringify(submission.body),
      });
      await saveActiveJobId(created.jobId);
      onCreated(created);
    } catch (requestError) {
      if (requestError instanceof ApiError && requestError.status === 409) {
        setPendingSubmission(null);
        if (requestError.code === 'RIDER_ACTIVE_JOB_EXISTS') {
          onActiveConflict();
          return;
        }
      }
      setError(messageFor(requestError));
    } finally {
      setSubmitting(false);
    }
  }

  function back() {
    setError('');
    if (step === 'warning') onBack();
    else if (step === 'location') setStep('warning');
    else if (step === 'details') setStep('location');
    else if (!pendingSubmission) setStep('details');
  }

  return (
    <SafeAreaView style={styles.safeArea}>
      <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : undefined} style={styles.flex}>
        <ScrollView contentContainerStyle={styles.page} keyboardShouldPersistTaps="handled">
          <Pressable disabled={submitting} onPress={back}>
            <Text style={styles.back}>← {step === 'warning' ? 'Rider home' : 'Previous step'}</Text>
          </Pressable>
          <Text style={styles.eyebrow}>Request trail recovery</Text>

          {step === 'warning' ? (
            <>
              <Text style={styles.title}>First, check for immediate danger.</Text>
              <View style={styles.warning}>
                <Text style={styles.warningTitle}>TrailRescue is not emergency services.</Text>
                <Text style={styles.warningText}>
                  If anyone is injured, in immediate danger, or needs police, fire, or medical help, contact local
                  emergency services now. Do not rely on this app for an emergency response.
                </Text>
              </View>
              <Text style={styles.copy}>
                Continue only when you need vehicle recovery and it is safe to wait for an available operator.
              </Text>
              <PrimaryButton onPress={() => setStep('location')}>Continue to location</PrimaryButton>
            </>
          ) : null}

          {step === 'location' ? (
            <>
              <Text style={styles.title}>Where should an operator find you?</Text>
              <Text style={styles.copy}>
                Capture your current position while you are at the recovery location. TrailRescue sends these
                coordinates to the backend for dispatch.
              </Text>
              <PrimaryButton disabled={locationBusy} onPress={() => void captureLocation()}>
                {locationBusy ? 'Capturing location…' : location ? 'Capture again' : 'Use device location'}
              </PrimaryButton>
              {locationBusy ? <ActivityIndicator color="#214b34" /> : null}

              {location ? (
                <View style={styles.summaryCard}>
                  <Text style={styles.cardTitle}>{location.source === 'device' ? 'Device location' : 'Manual location'}</Text>
                  <Text style={styles.mono}>{location.latitude.toFixed(6)}, {location.longitude.toFixed(6)}</Text>
                  <Text style={styles.meta}>Accuracy: approximately {Math.round(location.accuracyMeters)} m</Text>
                  <Text style={styles.meta}>Captured: {new Date(location.capturedAt).toLocaleString()}</Text>
                </View>
              ) : null}

              <Pressable onPress={() => setManualMode((current) => !current)}>
                <Text style={styles.textAction}>{manualMode ? 'Hide manual entry' : 'Enter coordinates manually'}</Text>
              </Pressable>
              {manualMode ? (
                <View style={styles.formCard}>
                  <LabeledInput
                    keyboardType="numbers-and-punctuation"
                    label="Latitude"
                    onChangeText={setManualLatitude}
                    placeholder="43.451600"
                    value={manualLatitude}
                  />
                  <LabeledInput
                    keyboardType="numbers-and-punctuation"
                    label="Longitude"
                    onChangeText={setManualLongitude}
                    placeholder="-80.492500"
                    value={manualLongitude}
                  />
                  <LabeledInput
                    keyboardType="decimal-pad"
                    label="Estimated accuracy (meters)"
                    onChangeText={setManualAccuracy}
                    value={manualAccuracy}
                  />
                  <Text style={styles.help}>
                    Manual coordinates are not independently verified. Enter an honest accuracy estimate up to 500 m.
                  </Text>
                  <PrimaryButton onPress={useManualLocation} secondary>Use manual coordinates</PrimaryButton>
                </View>
              ) : null}
              {poorAccuracy ? (
                <Pressable
                  onPress={() => setAccuracyAcknowledged((current) => !current)}
                  style={[styles.checkRow, accuracyAcknowledged && styles.checkRowActive]}
                >
                  <Text style={styles.check}>{accuracyAcknowledged ? '✓' : ''}</Text>
                  <Text style={styles.checkText}>
                    I understand this location is less accurate than 100 m and may make me harder to find.
                  </Text>
                </Pressable>
              ) : null}
              {error ? <Text style={styles.error}>{error}</Text> : null}
              <PrimaryButton
                disabled={!location || (poorAccuracy && !accuracyAcknowledged)}
                onPress={proceedFromLocation}
              >
                Continue to rescue details
              </PrimaryButton>
            </>
          ) : null}

          {step === 'details' ? (
            <>
              <Text style={styles.title}>Describe the recovery.</Text>
              <Text style={styles.label}>Saved vehicle</Text>
              <View style={styles.choiceGrid}>
                {eligibleVehicles.map((vehicle) => (
                  <Choice
                    active={selectedVehicleId === vehicle.id}
                    key={vehicle.id}
                    label={`${vehicleName(vehicle)} · ${vehicle.type.replaceAll('_', ' ')}`}
                    onPress={() => setSelectedVehicleId(vehicle.id)}
                  />
                ))}
              </View>
              {eligibleVehicles.length === 0 ? (
                <View style={styles.warning}>
                  <Text style={styles.warningTitle}>Add a supported vehicle first.</Text>
                  <Text style={styles.warningText}>
                    Automatic dispatch currently supports motorcycle, dirt bike, ATV, UTV, and 4x4 vehicle profiles.
                  </Text>
                  <PrimaryButton onPress={onNeedVehicle} secondary>Add vehicle</PrimaryButton>
                </View>
              ) : null}
              {profile.vehicles.some((vehicle) => vehicle.type === 'OTHER') ? (
                <Text style={styles.help}>Vehicles saved as “Other” cannot be automatically dispatched by the current API.</Text>
              ) : null}

              <Text style={styles.label}>Situation</Text>
              <View style={styles.choiceGrid}>
                {situations.map((situation) => (
                  <Choice
                    active={situationType === situation.value}
                    key={situation.value}
                    label={situation.label}
                    onPress={() => setSituationType(situation.value)}
                  />
                ))}
              </View>
              <LabeledInput
                label="Notes for dispatch (optional)"
                maxLength={255}
                multiline
                onChangeText={setNotes}
                placeholder="What happened, trail access details, hazards, or useful landmarks"
                value={notes}
              />
              <Text style={styles.help}>{notes.length}/255 characters</Text>
              {error ? <Text style={styles.error}>{error}</Text> : null}
              <PrimaryButton disabled={!selectedVehicle} onPress={proceedToReview}>Review request</PrimaryButton>
            </>
          ) : null}

          {step === 'review' && location && selectedVehicle ? (
            <>
              <Text style={styles.title}>Review before requesting.</Text>
              <View style={styles.summaryCard}>
                <ReviewRow label="Vehicle" value={vehicleName(selectedVehicle)} />
                <ReviewRow label="Situation" value={situations.find((item) => item.value === situationType)?.label ?? situationType} />
                <ReviewRow label="Coordinates" value={`${location.latitude.toFixed(6)}, ${location.longitude.toFixed(6)}`} />
                <ReviewRow label="Accuracy" value={`Approximately ${Math.round(location.accuracyMeters)} m`} />
                <ReviewRow label="Captured" value={new Date(location.capturedAt).toLocaleString()} />
                <ReviewRow label="Notes" value={notes.trim() || 'None'} />
              </View>
              <Pressable
                disabled={submitting}
                onPress={() => setDisclaimerAccepted((current) => !current)}
                style={[styles.checkRow, disclaimerAccepted && styles.checkRowActive]}
              >
                <Text style={styles.check}>{disclaimerAccepted ? '✓' : ''}</Text>
                <Text style={styles.checkText}>
                  I confirm the details are accurate, it is safe to wait, and I understand TrailRescue coordinates
                  independent recovery operators and is not emergency services.
                </Text>
              </Pressable>
              {pendingSubmission ? (
                <Text style={styles.help}>
                  This retry will use the same request identifier and exact request details to prevent duplicate jobs.
                </Text>
              ) : null}
              {error ? <Text style={styles.error}>{error}</Text> : null}
              <PrimaryButton disabled={!disclaimerAccepted || submitting} onPress={() => void submit()}>
                {submitting ? 'Sending request…' : pendingSubmission ? 'Retry same request' : 'Request rescue'}
              </PrimaryButton>
            </>
          ) : null}
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

function LabeledInput({
  label,
  ...props
}: { label: string } & React.ComponentProps<typeof TextInput>) {
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      <TextInput placeholderTextColor="#8a958d" style={styles.input} {...props} />
    </View>
  );
}

function ReviewRow({ label, value }: { label: string; value: string }) {
  return (
    <View style={styles.reviewRow}>
      <Text style={styles.reviewLabel}>{label}</Text>
      <Text style={styles.reviewValue}>{value}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  safeArea: { flex: 1, backgroundColor: '#f3f4ed' },
  page: { gap: 18, padding: 20, paddingBottom: 48 },
  back: { marginBottom: 6, color: '#456650', fontWeight: '800' },
  eyebrow: { color: '#58715f', fontSize: 12, fontWeight: '900', letterSpacing: 1.2, textTransform: 'uppercase' },
  title: { color: '#17211c', fontSize: 34, fontWeight: '900', letterSpacing: -1.1, lineHeight: 38 },
  copy: { color: '#59675e', fontSize: 15, lineHeight: 22 },
  warning: { gap: 10, padding: 18, borderWidth: 1, borderColor: '#e5b2a8', borderRadius: 14, backgroundColor: '#fff0ec' },
  warningTitle: { color: '#7d2d23', fontSize: 18, fontWeight: '900' },
  warningText: { color: '#6f4039', lineHeight: 21 },
  button: { alignItems: 'center', justifyContent: 'center', minHeight: 52, paddingHorizontal: 16, borderRadius: 10, backgroundColor: '#d9e361' },
  buttonSecondary: { borderWidth: 1, borderColor: '#bfc9bd', backgroundColor: '#ffffff' },
  buttonText: { color: '#1e2717', fontSize: 15, fontWeight: '900', textAlign: 'center' },
  buttonTextSecondary: { color: '#234a33' },
  disabled: { opacity: 0.5 },
  textAction: { color: '#356145', fontWeight: '900', textAlign: 'center' },
  summaryCard: { gap: 8, padding: 18, borderWidth: 1, borderColor: '#d7dfd4', borderRadius: 14, backgroundColor: '#ffffff' },
  cardTitle: { color: '#24342a', fontSize: 18, fontWeight: '900' },
  mono: { color: '#203d2b', fontFamily: Platform.select({ ios: 'Menlo', android: 'monospace' }), fontSize: 14 },
  meta: { color: '#647168', fontSize: 13 },
  formCard: { gap: 15, padding: 17, borderWidth: 1, borderColor: '#d7dfd4', borderRadius: 14, backgroundColor: '#ffffff' },
  field: { gap: 7 },
  label: { color: '#3d4b42', fontSize: 13, fontWeight: '900' },
  input: { minHeight: 50, paddingHorizontal: 14, paddingVertical: 12, borderWidth: 1, borderColor: '#ccd4ca', borderRadius: 9, color: '#17211c', backgroundColor: '#fafbf7', textAlignVertical: 'top' },
  help: { color: '#69756d', fontSize: 12, lineHeight: 18 },
  choiceGrid: { gap: 9 },
  choice: { padding: 14, borderWidth: 1, borderColor: '#cbd4c9', borderRadius: 10, backgroundColor: '#ffffff' },
  choiceActive: { borderColor: '#23573b', backgroundColor: '#23573b' },
  choiceText: { color: '#4a574f', fontWeight: '800', textTransform: 'capitalize' },
  choiceTextActive: { color: '#ffffff' },
  checkRow: { flexDirection: 'row', alignItems: 'flex-start', gap: 11, padding: 15, borderWidth: 1, borderColor: '#ccd5ca', borderRadius: 11, backgroundColor: '#ffffff' },
  checkRowActive: { borderColor: '#3c7550', backgroundColor: '#edf5e9' },
  check: { width: 23, height: 23, borderWidth: 2, borderColor: '#5c7865', borderRadius: 5, color: '#ffffff', fontWeight: '900', lineHeight: 19, textAlign: 'center', backgroundColor: '#3c7550' },
  checkText: { flex: 1, color: '#445148', lineHeight: 20 },
  error: { padding: 12, borderRadius: 8, color: '#8b3025', backgroundColor: '#fae8e4', lineHeight: 19 },
  reviewRow: { gap: 4, paddingBottom: 10, borderBottomWidth: 1, borderBottomColor: '#edf0ea' },
  reviewLabel: { color: '#718078', fontSize: 11, fontWeight: '900', letterSpacing: 0.7, textTransform: 'uppercase' },
  reviewValue: { color: '#243129', fontSize: 15, fontWeight: '700', lineHeight: 21 },
});
