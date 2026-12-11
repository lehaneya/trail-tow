import { StatusBar } from 'expo-status-bar';
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import {
  ActivityIndicator,
  Alert,
  AppState,
  type AppStateStatus,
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
  clearActiveJobId,
  clearSession,
  getStoredActiveJobId,
  getSession,
  logout,
  saveActiveJobId,
  saveSession,
  type AuthSession,
  type CreateRescueResponse,
  type JobStatus,
  type JobView,
  type RiderProfile,
  type Vehicle,
  type VehicleType,
} from './api';
import { JobStatusScreen, type TrackedJob } from './JobStatusScreen';
import { RescueRequestScreen } from './RescueRequestScreen';

const vehicleTypes: { value: VehicleType; label: string }[] = [
  { value: 'MOTORCYCLE', label: 'Motorcycle' },
  { value: 'DIRT_BIKE', label: 'Dirt bike' },
  { value: 'ATV', label: 'ATV' },
  { value: 'UTV', label: 'UTV' },
  { value: 'FOUR_BY_FOUR', label: '4x4' },
  { value: 'OTHER', label: 'Other' },
];

function messageFor(error: unknown) {
  if (error instanceof ApiError || error instanceof Error) return error.message;
  return 'Something went wrong. Please try again.';
}

// Status changes worth surfacing to the rider even when they are on another screen.
const attentionJobStatuses = new Set<JobStatus>([
  'ACCEPTED',
  'ARRIVED',
  'COMPLETED',
  'CANCELLED',
  'NO_OPERATOR_AVAILABLE',
]);

type RiderScreen = 'home' | 'profile' | 'vehicle' | 'rescue' | 'status';

const terminalJobStatuses = new Set<JobStatus>([
  'COMPLETED',
  'PAID',
  'PAYMENT_FAILED',
  'DISPUTED',
  'NO_OPERATOR_AVAILABLE',
  'CANCELLED',
]);

function Field({
  label,
  value,
  onChangeText,
  ...props
}: {
  label: string;
  value: string;
  onChangeText: (value: string) => void;
} & React.ComponentProps<typeof TextInput>) {
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      <TextInput
        onChangeText={onChangeText}
        placeholderTextColor="#8a958d"
        style={styles.input}
        value={value}
        {...props}
      />
    </View>
  );
}

function ActionButton({
  children,
  disabled,
  onPress,
  secondary = false,
}: {
  children: ReactNode;
  disabled?: boolean;
  onPress: () => void;
  secondary?: boolean;
}) {
  return (
    <Pressable
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [
        styles.actionButton,
        secondary && styles.secondaryButton,
        (pressed || disabled) && styles.buttonMuted,
      ]}
    >
      <Text style={[styles.actionButtonText, secondary && styles.secondaryButtonText]}>{children}</Text>
    </Pressable>
  );
}

function AuthScreen({ onAuthenticated }: { onAuthenticated: (session: AuthSession) => void }) {
  const [mode, setMode] = useState<'login' | 'register' | 'forgot'>('login');
  const [fullName, setFullName] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  async function submit() {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      if (mode === 'forgot') {
        await apiRequest<void>(
          '/v1/auth/forgot-password',
          { method: 'POST', body: JSON.stringify({ email }) },
          false,
        );
        setNotice('If that account exists, a reset link is on its way.');
        return;
      }

      const session = await apiRequest<AuthSession>(
        mode === 'login' ? '/v1/auth/login' : '/v1/auth/register',
        {
          method: 'POST',
          body: JSON.stringify(
            mode === 'login'
              ? { email, password }
              : { role: 'RIDER', email, password, fullName, phone },
          ),
        },
        false,
      );
      if (!session.user.roles.includes('RIDER')) throw new Error('This app requires a rider account.');
      await saveSession(session);
      onAuthenticated(session);
    } catch (requestError) {
      setError(messageFor(requestError));
    } finally {
      setBusy(false);
    }
  }

  return (
    <KeyboardAvoidingView
      behavior={Platform.OS === 'ios' ? 'padding' : undefined}
      style={styles.authPage}
    >
      <StatusBar style="light" />
      <ScrollView contentContainerStyle={styles.authContent} keyboardShouldPersistTaps="handled">
        <View style={styles.logo}><Text style={styles.logoText}>TR</Text></View>
        <Text style={styles.eyebrowLight}>TrailRescue rider</Text>
        <Text style={styles.authTitle}>
          {mode === 'register'
            ? 'Create your trail-ready profile.'
            : mode === 'forgot'
              ? 'Recover your account.'
              : 'Help starts with a prepared profile.'}
        </Text>
        <Text style={styles.authCopy}>
          Save your contact and vehicle details before you need off-road recovery.
        </Text>

        <View style={styles.authCard}>
          {mode !== 'forgot' && (
            <View style={styles.segmented}>
              <Pressable
                onPress={() => setMode('login')}
                style={[styles.segment, mode === 'login' && styles.segmentActive]}
              >
                <Text style={[styles.segmentText, mode === 'login' && styles.segmentTextActive]}>Sign in</Text>
              </Pressable>
              <Pressable
                onPress={() => setMode('register')}
                style={[styles.segment, mode === 'register' && styles.segmentActive]}
              >
                <Text style={[styles.segmentText, mode === 'register' && styles.segmentTextActive]}>Create account</Text>
              </Pressable>
            </View>
          )}
          <Text style={styles.cardTitle}>
            {mode === 'forgot' ? 'Reset password' : mode === 'register' ? 'Rider account' : 'Welcome back'}
          </Text>
          {mode === 'register' && (
            <>
              <Field autoComplete="name" label="Full name" onChangeText={setFullName} value={fullName} />
              <Field
                autoComplete="tel"
                keyboardType="phone-pad"
                label="Phone"
                onChangeText={setPhone}
                value={phone}
              />
            </>
          )}
          <Field
            autoCapitalize="none"
            autoComplete="email"
            keyboardType="email-address"
            label="Email"
            onChangeText={setEmail}
            value={email}
          />
          {mode !== 'forgot' && (
            <Field
              autoCapitalize="none"
              autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
              label="Password"
              onChangeText={setPassword}
              secureTextEntry
              value={password}
            />
          )}
          {error ? <Text style={styles.error}>{error}</Text> : null}
          {notice ? <Text style={styles.notice}>{notice}</Text> : null}
          <ActionButton disabled={busy} onPress={() => void submit()}>
            {busy ? 'Working…' : mode === 'forgot' ? 'Send reset link' : mode === 'login' ? 'Sign in' : 'Create account'}
          </ActionButton>
          <Pressable onPress={() => setMode(mode === 'forgot' ? 'login' : 'forgot')}>
            <Text style={styles.textAction}>{mode === 'forgot' ? 'Back to sign in' : 'Forgot password?'}</Text>
          </Pressable>
        </View>
        <Text style={styles.safetyCopy}>
          TrailRescue coordinates recovery operators. If anyone is injured or in danger, contact emergency services.
        </Text>
      </ScrollView>
    </KeyboardAvoidingView>
  );
}

function RiderApp({ onSignedOut }: { onSignedOut: () => void }) {
  const [profile, setProfile] = useState<RiderProfile | null>(null);
  const [screen, setScreen] = useState<RiderScreen>('home');
  const [editingVehicle, setEditingVehicle] = useState<Vehicle | null>(null);
  const [error, setError] = useState('');
  const [activeJob, setActiveJob] = useState<TrackedJob | null>(null);
  const [jobError, setJobError] = useState('');
  const [jobRefreshing, setJobRefreshing] = useState(false);
  const [lastJobUpdateAt, setLastJobUpdateAt] = useState<number | null>(null);
  const [appState, setAppState] = useState<AppStateStatus>(AppState.currentState);
  const [jobAttention, setJobAttention] = useState(false);
  const activeJobRef = useRef<TrackedJob | null>(null);
  const screenRef = useRef<RiderScreen>('home');
  // Bumped whenever the rider replaces or dismisses the tracked job, so any refresh (restore or
  // poll) that started before that point is discarded instead of bringing the old job back.
  const jobGenerationRef = useRef(0);
  const jobRequestInFlight = useRef(false);
  const hasActiveRescue = activeJob !== null && !terminalJobStatuses.has(activeJob.status);

  useEffect(() => {
    activeJobRef.current = activeJob;
  }, [activeJob]);

  useEffect(() => {
    screenRef.current = screen;
    if (screen === 'status') setJobAttention(false);
  }, [screen]);

  const handleUnauthenticated = useCallback(async () => {
    await clearSession();
    onSignedOut();
  }, [onSignedOut]);

  const recordJob = useCallback(async (job: TrackedJob) => {
    activeJobRef.current = job;
    setActiveJob(job);
    setLastJobUpdateAt(Date.now());
    setJobError('');
    if (terminalJobStatuses.has(job.status)) await clearActiveJobId();
    else await saveActiveJobId(job.jobId);
  }, []);

  const refreshJob = useCallback(async (mode: 'restore' | 'poll') => {
    if (jobRequestInFlight.current) return;
    jobRequestInFlight.current = true;
    const generation = jobGenerationRef.current;
    setJobRefreshing(true);
    try {
      let loaded: JobView | null = null;
      if (mode === 'restore') {
        try {
          loaded = await apiRequest<JobView>('/v1/rider/jobs/active');
        } catch (requestError) {
          if (
            requestError instanceof ApiError &&
            requestError.status === 404 &&
            requestError.code === 'ACTIVE_JOB_NOT_FOUND'
          ) {
            const storedJobId = await getStoredActiveJobId();
            if (storedJobId) {
              try {
                loaded = await apiRequest<JobView>(`/v1/jobs/${storedJobId}`);
              } catch (storedError) {
                if (
                  storedError instanceof ApiError &&
                  storedError.status === 404 &&
                  storedError.code === 'JOB_NOT_FOUND'
                ) {
                  await clearActiveJobId();
                } else {
                  throw storedError;
                }
              }
            }
          } else {
            throw requestError;
          }
        }
      } else {
        const current = activeJobRef.current;
        if (current) loaded = await apiRequest<JobView>(`/v1/jobs/${current.jobId}`);
      }

      // A refresh that was in flight when the rider dismissed or replaced the job must not bring it back.
      if (generation !== jobGenerationRef.current) return;
      if (loaded && mode === 'poll' && activeJobRef.current?.jobId !== loaded.jobId) loaded = null;
      if (loaded) {
        const previous = activeJobRef.current;
        const isNewJob = !previous || previous.jobId !== loaded.jobId;
        const statusChanged = isNewJob || previous.status !== loaded.status;
        await recordJob(loaded);
        // Navigate only for a newly restored job or a status change that needs attention, and only
        // from home. Never pull the rider off a form; show the in-progress banner there instead.
        const needsAttention = statusChanged && (isNewJob ? mode === 'restore' : attentionJobStatuses.has(loaded.status));
        if (needsAttention) {
          if (screenRef.current === 'home') setScreen('status');
          else if (screenRef.current !== 'status') setJobAttention(true);
        }
      }
    } catch (requestError) {
      if (requestError instanceof ApiError && requestError.status === 401) {
        await handleUnauthenticated();
        return;
      }
      if (generation !== jobGenerationRef.current) return;
      setJobError(messageFor(requestError));
    } finally {
      jobRequestInFlight.current = false;
      setJobRefreshing(false);
    }
  }, [handleUnauthenticated, recordJob]);

  const loadProfile = useCallback(async () => {
    try {
      setProfile(await apiRequest<RiderProfile>('/v1/rider/profile'));
      setError('');
    } catch (requestError) {
      if (requestError instanceof ApiError && requestError.status === 401) {
        await handleUnauthenticated();
        return;
      }
      setError(messageFor(requestError));
    }
  }, [handleUnauthenticated]);

  useEffect(() => {
    void Promise.allSettled([loadProfile(), refreshJob('restore')]);
  }, [loadProfile, refreshJob]);

  useEffect(() => {
    const subscription = AppState.addEventListener('change', (nextState) => {
      setAppState(nextState);
      if (nextState === 'active') void refreshJob('restore');
    });
    return () => subscription.remove();
  }, [refreshJob]);

  useEffect(() => {
    if (!activeJob || appState !== 'active' || terminalJobStatuses.has(activeJob.status)) return;
    let cancelled = false;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const poll = async () => {
      await refreshJob('poll');
      if (!cancelled) timer = setTimeout(poll, 5000);
    };
    timer = setTimeout(poll, 1500);
    return () => {
      cancelled = true;
      if (timer) clearTimeout(timer);
    };
  }, [activeJob?.jobId, activeJob?.status, appState, refreshJob]);

  // Only offered for closed jobs (completed, paid, cancelled). Forget the job locally so rider home
  // offers a fresh request; the backend remains the record of the job.
  async function dismissJob() {
    jobGenerationRef.current += 1;
    activeJobRef.current = null;
    setJobAttention(false);
    setActiveJob(null);
    setLastJobUpdateAt(null);
    setJobError('');
    setScreen('home');
    try {
      await clearActiveJobId();
    } catch {
      // recordJob already cleared it when the terminal status arrived; a failure here only means a
      // later restore may show the closed job again, which is safe.
    }
  }

  async function signOut() {
    await logout();
    onSignedOut();
  }

  if (!profile) {
    return (
      <SafeAreaView style={styles.loadingPage}>
        <StatusBar style="light" />
        <ActivityIndicator color="#d9e361" size="large" />
        <Text style={styles.loadingText}>{error || 'Loading rider profile…'}</Text>
        {error ? <ActionButton onPress={() => void loadProfile()}>Try again</ActionButton> : null}
      </SafeAreaView>
    );
  }

  // Shown on profile, vehicle and rescue screens so the rider can keep editing while a rescue
  // progresses; polling continues in the background regardless of screen.
  const rescueBanner =
    hasActiveRescue || jobAttention ? (
      <SafeAreaView style={styles.rescueBannerArea}>
        <Pressable
          accessibilityRole="button"
          onPress={() => setScreen('status')}
          style={({ pressed }) => [styles.rescueBanner, jobAttention && styles.rescueBannerAttention, pressed && styles.cardPressed]}
        >
          <Text style={styles.rescueBannerText}>
            {jobAttention && activeJob
              ? `Rescue update: ${activeJob.status.replaceAll('_', ' ').toLowerCase()} — view status`
              : 'Rescue in progress — view status'}
          </Text>
        </Pressable>
      </SafeAreaView>
    ) : null;

  function withBanner(content: ReactNode) {
    if (!rescueBanner) return content;
    return (
      <View style={styles.bannerLayout}>
        {rescueBanner}
        {content}
      </View>
    );
  }

  if (screen === 'profile') {
    return withBanner(
      <ProfileScreen
        onBack={() => setScreen('home')}
        onSaved={setProfile}
        profile={profile}
      />,
    );
  }

  if (screen === 'vehicle') {
    return withBanner(
      <VehicleScreen
        onBack={() => {
          setEditingVehicle(null);
          setScreen('home');
        }}
        onChanged={(changedProfile) => {
          setProfile(changedProfile);
          setEditingVehicle(null);
          setScreen('home');
        }}
        profile={profile}
        vehicle={editingVehicle}
      />,
    );
  }

  if (screen === 'rescue') {
    return withBanner(
      <RescueRequestScreen
        onActiveConflict={() => {
          setScreen('home');
          void refreshJob('restore');
        }}
        onBack={() => setScreen('home')}
        onCreated={(created: CreateRescueResponse) => {
          jobGenerationRef.current += 1;
          void recordJob(created);
          setScreen('status');
          setTimeout(() => void refreshJob('poll'), 0);
        }}
        onNeedVehicle={() => {
          setEditingVehicle(null);
          setScreen('vehicle');
        }}
        profile={profile}
      />,
    );
  }

  if (screen === 'status' && activeJob) {
    return (
      <JobStatusScreen
        error={jobError}
        job={activeJob}
        lastUpdatedAt={lastJobUpdateAt}
        onBack={() => setScreen('home')}
        onDone={() => void dismissJob()}
        onRefresh={() => void refreshJob('poll')}
        onUpdated={(updated) => void recordJob(updated)}
        refreshing={jobRefreshing}
      />
    );
  }

  return (
    <SafeAreaView style={styles.safeArea}>
      <StatusBar style="dark" />
      <ScrollView contentContainerStyle={styles.container}>
        <View style={styles.header}>
          <View>
            <Text style={styles.eyebrow}>TrailRescue</Text>
            <Text style={styles.title}>Ready when the trail is not.</Text>
          </View>
          <Pressable onPress={() => void signOut()}><Text style={styles.signOut}>Sign out</Text></Pressable>
        </View>

        <View style={styles.mapCard}>
          <View style={styles.topographyOne} />
          <View style={styles.topographyTwo} />
          <View style={styles.locationPin}><Text style={styles.locationPinText}>R</Text></View>
          <Text style={styles.mapLabel}>Location is captured only when you start a rescue request. No map or background tracking is enabled.</Text>
        </View>

        <Pressable
          onPress={() => setScreen(hasActiveRescue ? 'status' : 'rescue')}
          style={({ pressed }) => [styles.rescueButton, pressed && styles.cardPressed]}
        >
          <Text style={styles.rescueButtonText}>{hasActiveRescue ? 'View rescue status' : 'Request rescue'}</Text>
          <Text style={styles.rescueButtonHint}>
            {hasActiveRescue ? activeJob.publicReference : 'For vehicle recovery when it is safe to wait'}
          </Text>
        </Pressable>

        {activeJob && !hasActiveRescue ? (
          <Pressable onPress={() => setScreen('status')} style={styles.emptyCard}>
            <Text style={styles.emptyTitle}>Last request: {activeJob.status.replaceAll('_', ' ')}</Text>
            <Text style={styles.emptyCopy}>{activeJob.publicReference} · View the final status and safety guidance.</Text>
          </Pressable>
        ) : null}

        {jobError && !activeJob ? (
          <View style={styles.emptyCard}>
            <Text style={styles.emptyTitle}>Could not check rescue status</Text>
            <Text style={styles.emptyCopy}>{jobError}</Text>
            <ActionButton onPress={() => void refreshJob('restore')}>Try again</ActionButton>
          </View>
        ) : null}

        <View style={styles.readinessCard}>
          <Text style={styles.cardEyebrow}>Rider readiness</Text>
          <Text style={styles.cardTitle}>{profile.fullName}</Text>
          <View style={styles.readinessRow}>
            <View style={[styles.statusDot, profile.phone && styles.statusDotReady]} />
            <Text style={styles.readinessText}>{profile.phone ? 'Contact details ready' : 'Add a phone number'}</Text>
          </View>
          <View style={styles.readinessRow}>
            <View style={[styles.statusDot, profile.vehicles.length > 0 && styles.statusDotReady]} />
            <Text style={styles.readinessText}>
              {profile.vehicles.length > 0 ? `${profile.vehicles.length} saved vehicle${profile.vehicles.length === 1 ? '' : 's'}` : 'Add your first vehicle'}
            </Text>
          </View>
          <View style={styles.rowActions}>
            <ActionButton onPress={() => setScreen('profile')} secondary>Edit profile</ActionButton>
            <ActionButton
              onPress={() => {
                setEditingVehicle(null);
                setScreen('vehicle');
              }}
            >
              Add vehicle
            </ActionButton>
          </View>
        </View>

        <View style={styles.sectionHeader}>
          <Text style={styles.sectionTitle}>Saved vehicles</Text>
          <Text style={styles.sectionCount}>{profile.vehicles.length}</Text>
        </View>
        {profile.vehicles.length === 0 ? (
          <View style={styles.emptyCard}>
            <Text style={styles.emptyTitle}>No vehicles saved</Text>
            <Text style={styles.emptyCopy}>Vehicle details help an operator bring the right recovery equipment.</Text>
          </View>
        ) : (
          profile.vehicles.map((vehicle) => (
            <Pressable
              key={vehicle.id}
              onPress={() => {
                setEditingVehicle(vehicle);
                setScreen('vehicle');
              }}
              style={({ pressed }) => [styles.vehicleCard, pressed && styles.cardPressed]}
            >
              <View style={styles.vehicleIcon}><Text style={styles.vehicleIconText}>V</Text></View>
              <View style={styles.vehicleDetails}>
                <Text style={styles.vehicleName}>
                  {[vehicle.year, vehicle.make, vehicle.model].filter(Boolean).join(' ') || vehicleTypes.find((item) => item.value === vehicle.type)?.label}
                </Text>
                <Text style={styles.vehicleMeta}>{vehicle.type.replaceAll('_', ' ')}{vehicle.color ? ` · ${vehicle.color}` : ''}</Text>
              </View>
              <Text style={styles.chevron}>›</Text>
            </Pressable>
          ))
        )}
      </ScrollView>
    </SafeAreaView>
  );
}

function ProfileScreen({
  profile,
  onBack,
  onSaved,
}: {
  profile: RiderProfile;
  onBack: () => void;
  onSaved: (profile: RiderProfile) => void;
}) {
  const [fullName, setFullName] = useState(profile.fullName);
  const [phone, setPhone] = useState(profile.phone ?? '');
  const [emergencyName, setEmergencyName] = useState(profile.emergencyContactName ?? '');
  const [emergencyPhone, setEmergencyPhone] = useState(profile.emergencyContactPhone ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function save() {
    setBusy(true);
    setError('');
    try {
      onSaved(await apiRequest<RiderProfile>('/v1/rider/profile', {
        method: 'PUT',
        body: JSON.stringify({
          fullName,
          phone,
          emergencyContactName: emergencyName,
          emergencyContactPhone: emergencyPhone,
        }),
      }));
      onBack();
    } catch (requestError) {
      setError(messageFor(requestError));
    } finally {
      setBusy(false);
    }
  }

  return (
    <SafeAreaView style={styles.safeArea}>
      <StatusBar style="dark" />
      <ScrollView contentContainerStyle={styles.formPage} keyboardShouldPersistTaps="handled">
        <Pressable onPress={onBack}><Text style={styles.back}>← Rider home</Text></Pressable>
        <Text style={styles.eyebrow}>Rider profile</Text>
        <Text style={styles.formTitle}>Contact details</Text>
        <Text style={styles.formCopy}>Keep this current so TrailRescue and an assigned operator can reach you.</Text>
        <View style={styles.formCard}>
          <Field autoComplete="name" label="Full name" onChangeText={setFullName} value={fullName} />
          <Field autoComplete="tel" keyboardType="phone-pad" label="Phone" onChangeText={setPhone} value={phone} />
          <View style={styles.divider} />
          <Text style={styles.subheading}>Emergency contact</Text>
          <Field label="Contact name" onChangeText={setEmergencyName} value={emergencyName} />
          <Field keyboardType="phone-pad" label="Contact phone" onChangeText={setEmergencyPhone} value={emergencyPhone} />
          {error ? <Text style={styles.error}>{error}</Text> : null}
          <ActionButton disabled={busy} onPress={() => void save()}>{busy ? 'Saving…' : 'Save profile'}</ActionButton>
        </View>
      </ScrollView>
    </SafeAreaView>
  );
}

function VehicleScreen({
  profile,
  vehicle,
  onBack,
  onChanged,
}: {
  profile: RiderProfile;
  vehicle: Vehicle | null;
  onBack: () => void;
  onChanged: (profile: RiderProfile) => void;
}) {
  const [type, setType] = useState<VehicleType>(vehicle?.type ?? 'MOTORCYCLE');
  const [make, setMake] = useState(vehicle?.make ?? '');
  const [model, setModel] = useState(vehicle?.model ?? '');
  const [year, setYear] = useState(vehicle?.year?.toString() ?? '');
  const [color, setColor] = useState(vehicle?.color ?? '');
  const [notes, setNotes] = useState(vehicle?.notes ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function reloadProfile() {
    onChanged(await apiRequest<RiderProfile>('/v1/rider/profile'));
  }

  async function save() {
    setBusy(true);
    setError('');
    try {
      await apiRequest<Vehicle>(vehicle ? `/v1/rider/vehicles/${vehicle.id}` : '/v1/rider/vehicles', {
        method: vehicle ? 'PUT' : 'POST',
        body: JSON.stringify({
          type,
          make,
          model,
          year: year ? Number(year) : null,
          color,
          notes,
        }),
      });
      await reloadProfile();
    } catch (requestError) {
      setError(messageFor(requestError));
    } finally {
      setBusy(false);
    }
  }

  function remove() {
    if (!vehicle) return;
    Alert.alert('Delete vehicle?', 'This removes it from your rider profile.', [
      { text: 'Cancel', style: 'cancel' },
      {
        text: 'Delete',
        style: 'destructive',
        onPress: async () => {
          setBusy(true);
          try {
            await apiRequest<void>(`/v1/rider/vehicles/${vehicle.id}`, { method: 'DELETE' });
            await reloadProfile();
          } catch (requestError) {
            setError(messageFor(requestError));
            setBusy(false);
          }
        },
      },
    ]);
  }

  return (
    <SafeAreaView style={styles.safeArea}>
      <StatusBar style="dark" />
      <ScrollView contentContainerStyle={styles.formPage} keyboardShouldPersistTaps="handled">
        <Pressable onPress={onBack}><Text style={styles.back}>← Rider home</Text></Pressable>
        <Text style={styles.eyebrow}>Vehicle profile</Text>
        <Text style={styles.formTitle}>{vehicle ? 'Edit vehicle' : 'Add a vehicle'}</Text>
        <Text style={styles.formCopy}>Accurate vehicle details help operators assess equipment and recovery options.</Text>
        <View style={styles.formCard}>
          <Text style={styles.label}>Vehicle type</Text>
          <View style={styles.chipGrid}>
            {vehicleTypes.map((option) => (
              <Pressable
                key={option.value}
                onPress={() => setType(option.value)}
                style={[styles.chip, type === option.value && styles.chipActive]}
              >
                <Text style={[styles.chipText, type === option.value && styles.chipTextActive]}>{option.label}</Text>
              </Pressable>
            ))}
          </View>
          <Field label="Make" onChangeText={setMake} placeholder="Honda" value={make} />
          <Field label="Model" onChangeText={setModel} placeholder="CRF300L" value={model} />
          <Field keyboardType="number-pad" label="Year" maxLength={4} onChangeText={setYear} placeholder="2024" value={year} />
          <Field label="Color" onChangeText={setColor} placeholder="Red" value={color} />
          <Field label="Recovery notes" multiline onChangeText={setNotes} placeholder="Modifications, tie-down points, or other useful details" value={notes} />
          {error ? <Text style={styles.error}>{error}</Text> : null}
          <ActionButton disabled={busy} onPress={() => void save()}>{busy ? 'Saving…' : 'Save vehicle'}</ActionButton>
          {vehicle ? (
            <Pressable disabled={busy} onPress={remove}><Text style={styles.deleteAction}>Delete vehicle</Text></Pressable>
          ) : null}
        </View>
        <Text style={styles.vehicleCount}>You currently have {profile.vehicles.length} saved vehicle{profile.vehicles.length === 1 ? '' : 's'}.</Text>
      </ScrollView>
    </SafeAreaView>
  );
}

export default function App() {
  const [session, setSession] = useState<AuthSession | null>(null);
  const [initializing, setInitializing] = useState(true);

  useEffect(() => {
    let active = true;
    getSession().then((storedSession) => {
      if (active) {
        setSession(storedSession);
        setInitializing(false);
      }
    });
    return () => {
      active = false;
    };
  }, []);

  if (initializing) {
    return (
      <SafeAreaView style={styles.loadingPage}>
        <StatusBar style="light" />
        <ActivityIndicator color="#d9e361" size="large" />
      </SafeAreaView>
    );
  }
  if (!session) return <AuthScreen onAuthenticated={setSession} />;
  return <RiderApp onSignedOut={() => setSession(null)} />;
}

const styles = StyleSheet.create({
  safeArea: { flex: 1, backgroundColor: '#f3f4ed' },
  bannerLayout: { flex: 1, backgroundColor: '#f3f4ed' },
  rescueBannerArea: { backgroundColor: '#173f2c' },
  rescueBanner: { paddingHorizontal: 16, paddingVertical: 12, backgroundColor: '#173f2c' },
  rescueBannerAttention: { backgroundColor: '#a5531f' },
  rescueBannerText: { color: '#f6f8f0', fontSize: 14, fontWeight: '900', textAlign: 'center' },
  container: { gap: 18, padding: 20, paddingBottom: 42 },
  loadingPage: { flex: 1, alignItems: 'center', justifyContent: 'center', gap: 20, padding: 30, backgroundColor: '#143b29' },
  loadingText: { color: '#e9efe9', fontSize: 16, textAlign: 'center' },
  authPage: { flex: 1, backgroundColor: '#123725' },
  authContent: { flexGrow: 1, padding: 24, paddingTop: 60, paddingBottom: 40 },
  logo: { alignItems: 'center', justifyContent: 'center', width: 54, height: 54, marginBottom: 26, borderWidth: 2, borderColor: '#d9e361', borderRadius: 16 },
  logoText: { color: '#eef4ab', fontSize: 18, fontWeight: '900' },
  eyebrowLight: { marginBottom: 10, color: '#cbd95a', fontSize: 12, fontWeight: '900', letterSpacing: 1.2, textTransform: 'uppercase' },
  authTitle: { marginBottom: 16, color: '#f5f8ee', fontSize: 38, fontWeight: '900', lineHeight: 41, letterSpacing: -1.4 },
  authCopy: { marginBottom: 28, color: '#bdccc2', fontSize: 16, lineHeight: 24 },
  authCard: { gap: 16, padding: 20, borderRadius: 18, backgroundColor: '#ffffff' },
  segmented: { flexDirection: 'row', gap: 4, padding: 4, borderRadius: 10, backgroundColor: '#eef0e8' },
  segment: { flex: 1, alignItems: 'center', paddingVertical: 11, borderRadius: 7 },
  segmentActive: { backgroundColor: '#ffffff' },
  segmentText: { color: '#6d7870', fontWeight: '800' },
  segmentTextActive: { color: '#173f2c' },
  safetyCopy: { marginTop: 22, color: '#9fb1a5', fontSize: 12, lineHeight: 18 },
  field: { gap: 7 },
  label: { color: '#3d4b42', fontSize: 13, fontWeight: '800' },
  input: { minHeight: 50, paddingHorizontal: 14, borderWidth: 1, borderColor: '#ccd4ca', borderRadius: 9, color: '#17211c', backgroundColor: '#fafbf7' },
  actionButton: { alignItems: 'center', justifyContent: 'center', minHeight: 50, paddingHorizontal: 18, borderRadius: 9, backgroundColor: '#d9e361' },
  secondaryButton: { borderWidth: 1, borderColor: '#c8d0c6', backgroundColor: '#ffffff' },
  actionButtonText: { color: '#1e2717', fontSize: 15, fontWeight: '900' },
  secondaryButtonText: { color: '#234a33' },
  buttonMuted: { opacity: 0.58 },
  textAction: { paddingVertical: 4, color: '#42634e', fontWeight: '800', textAlign: 'center' },
  error: { padding: 12, borderRadius: 8, color: '#8b3025', backgroundColor: '#fae8e4', lineHeight: 19 },
  notice: { padding: 12, borderRadius: 8, color: '#285d3e', backgroundColor: '#edf4df', lineHeight: 19 },
  header: { flexDirection: 'row', alignItems: 'flex-start', justifyContent: 'space-between', gap: 14 },
  eyebrow: { marginBottom: 7, color: '#58715f', fontSize: 12, fontWeight: '900', letterSpacing: 1.2, textTransform: 'uppercase' },
  title: { maxWidth: 280, color: '#17211c', fontSize: 31, fontWeight: '900', lineHeight: 33, letterSpacing: -1 },
  signOut: { paddingTop: 4, color: '#557260', fontSize: 13, fontWeight: '800' },
  mapCard: { position: 'relative', overflow: 'hidden', height: 230, borderRadius: 18, backgroundColor: '#dfe7d6' },
  topographyOne: { position: 'absolute', top: 40, left: -35, width: 310, height: 170, borderWidth: 2, borderColor: '#bdcbb3', borderRadius: 150, transform: [{ rotate: '18deg' }] },
  topographyTwo: { position: 'absolute', top: 80, right: -50, width: 260, height: 120, borderWidth: 2, borderColor: '#c7d2bf', borderRadius: 130, transform: [{ rotate: '-13deg' }] },
  locationPin: { position: 'absolute', top: 84, left: '46%', alignItems: 'center', justifyContent: 'center', width: 46, height: 46, borderWidth: 4, borderColor: '#ffffff', borderRadius: 24, backgroundColor: '#c84a34' },
  locationPinText: { color: '#ffffff', fontWeight: '900' },
  mapLabel: { position: 'absolute', right: 14, bottom: 12, left: 14, padding: 9, borderRadius: 8, color: '#e7eee9', fontSize: 11, lineHeight: 16, backgroundColor: 'rgba(20,59,41,0.86)' },
  rescueButton: { alignItems: 'center', justifyContent: 'center', minHeight: 72, borderRadius: 13, backgroundColor: '#eda04a', opacity: 0.68 },
  rescueButtonText: { color: '#2b1b0b', fontSize: 19, fontWeight: '900', textTransform: 'uppercase' },
  rescueButtonHint: { marginTop: 3, color: '#684820', fontSize: 11, fontWeight: '700' },
  readinessCard: { gap: 13, padding: 19, borderWidth: 1, borderColor: '#dce1d6', borderRadius: 15, backgroundColor: '#ffffff' },
  cardEyebrow: { color: '#74802a', fontSize: 11, fontWeight: '900', letterSpacing: 1, textTransform: 'uppercase' },
  cardTitle: { color: '#17211c', fontSize: 23, fontWeight: '900', letterSpacing: -0.5 },
  readinessRow: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  statusDot: { width: 12, height: 12, borderWidth: 2, borderColor: '#9ba49e', borderRadius: 6 },
  statusDotReady: { borderColor: '#3e8155', backgroundColor: '#3e8155' },
  readinessText: { color: '#4e5b53', fontWeight: '700' },
  rowActions: { flexDirection: 'row', gap: 10, marginTop: 4 },
  sectionHeader: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginTop: 8 },
  sectionTitle: { color: '#17211c', fontSize: 20, fontWeight: '900' },
  sectionCount: { color: '#68736b', fontWeight: '800' },
  emptyCard: { gap: 8, padding: 20, borderWidth: 1, borderStyle: 'dashed', borderColor: '#cbd2c8', borderRadius: 14, backgroundColor: '#fafbf7' },
  emptyTitle: { color: '#2c3931', fontSize: 17, fontWeight: '900' },
  emptyCopy: { color: '#68736b', lineHeight: 21 },
  vehicleCard: { flexDirection: 'row', alignItems: 'center', gap: 13, padding: 15, borderWidth: 1, borderColor: '#dde2d8', borderRadius: 14, backgroundColor: '#ffffff' },
  cardPressed: { opacity: 0.7 },
  vehicleIcon: { alignItems: 'center', justifyContent: 'center', width: 43, height: 43, borderRadius: 12, backgroundColor: '#e9efdd' },
  vehicleIconText: { color: '#315d40', fontWeight: '900' },
  vehicleDetails: { flex: 1, gap: 4 },
  vehicleName: { color: '#1f2b24', fontSize: 16, fontWeight: '900' },
  vehicleMeta: { color: '#707b73', fontSize: 12, textTransform: 'capitalize' },
  chevron: { color: '#768078', fontSize: 28 },
  formPage: { padding: 20, paddingBottom: 44 },
  back: { marginBottom: 26, color: '#456650', fontWeight: '800' },
  formTitle: { marginBottom: 10, color: '#17211c', fontSize: 34, fontWeight: '900', letterSpacing: -1.1 },
  formCopy: { marginBottom: 22, color: '#68736b', fontSize: 15, lineHeight: 22 },
  formCard: { gap: 17, padding: 19, borderWidth: 1, borderColor: '#dce1d6', borderRadius: 15, backgroundColor: '#ffffff' },
  divider: { height: 1, marginVertical: 3, backgroundColor: '#e7eae3' },
  subheading: { color: '#233129', fontSize: 17, fontWeight: '900' },
  chipGrid: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  chip: { paddingHorizontal: 12, paddingVertical: 10, borderWidth: 1, borderColor: '#cdd4ca', borderRadius: 999, backgroundColor: '#fafbf7' },
  chipActive: { borderColor: '#23573b', backgroundColor: '#23573b' },
  chipText: { color: '#536058', fontSize: 13, fontWeight: '800' },
  chipTextActive: { color: '#ffffff' },
  deleteAction: { paddingVertical: 8, color: '#a13f31', fontWeight: '800', textAlign: 'center' },
  vehicleCount: { marginTop: 16, color: '#7a847d', fontSize: 12, textAlign: 'center' },
});
