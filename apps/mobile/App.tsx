import { StatusBar } from 'expo-status-bar';
import { SafeAreaView, ScrollView, StyleSheet, Text, TouchableOpacity, View } from 'react-native';

const activeSteps = ['Request received', 'Finding operator', 'Awaiting accept'];

export default function App() {
  return (
    <SafeAreaView style={styles.safeArea}>
      <StatusBar style="dark" />
      <ScrollView contentContainerStyle={styles.container}>
        <View style={styles.header}>
          <View>
            <Text style={styles.eyebrow}>TrailRescue</Text>
            <Text style={styles.title}>Rider home</Text>
          </View>
          <View style={styles.signalBadge}>
            <Text style={styles.signalText}>GPS ready</Text>
          </View>
        </View>

        <View style={styles.mapCard}>
          <View style={styles.trailLineOne} />
          <View style={styles.trailLineTwo} />
          <View style={[styles.pin, styles.riderPin]}>
            <Text style={styles.pinText}>R</Text>
          </View>
          <View style={[styles.pin, styles.operatorPin]}>
            <Text style={styles.pinText}>O</Text>
          </View>
        </View>

        <TouchableOpacity style={styles.rescueButton} activeOpacity={0.85}>
          <Text style={styles.rescueButtonText}>Request rescue</Text>
        </TouchableOpacity>

        <View style={styles.card}>
          <Text style={styles.cardTitle}>Active request</Text>
          <View style={styles.timeline}>
            {activeSteps.map((step) => (
              <View style={styles.timelineRow} key={step}>
                <View style={styles.timelineDot} />
                <Text style={styles.timelineText}>{step}</Text>
              </View>
            ))}
          </View>
        </View>

        <View style={styles.grid}>
          <View style={styles.infoTile}>
            <Text style={styles.tileLabel}>Vehicle</Text>
            <Text style={styles.tileValue}>Motorcycle</Text>
          </View>
          <View style={styles.infoTile}>
            <Text style={styles.tileLabel}>Payment</Text>
            <Text style={styles.tileValue}>Ready</Text>
          </View>
        </View>

        <Text style={styles.disclaimer}>
          TrailRescue coordinates off-road recovery operators. If anyone is injured or in danger, call emergency services.
        </Text>
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safeArea: {
    flex: 1,
    backgroundColor: '#f4f6f2',
  },
  container: {
    gap: 18,
    padding: 20,
    paddingBottom: 36,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 16,
  },
  eyebrow: {
    color: '#42634e',
    fontSize: 13,
    fontWeight: '800',
    textTransform: 'uppercase',
  },
  title: {
    color: '#17211c',
    fontSize: 32,
    fontWeight: '900',
  },
  signalBadge: {
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 999,
    backgroundColor: '#e8f2d4',
  },
  signalText: {
    color: '#173c2a',
    fontWeight: '800',
  },
  mapCard: {
    position: 'relative',
    height: 280,
    overflow: 'hidden',
    borderRadius: 18,
    backgroundColor: '#e0e7d8',
  },
  trailLineOne: {
    position: 'absolute',
    top: 92,
    left: 24,
    width: 300,
    height: 8,
    borderRadius: 999,
    backgroundColor: '#a9b99f',
    transform: [{ rotate: '21deg' }],
  },
  trailLineTwo: {
    position: 'absolute',
    top: 188,
    left: 12,
    width: 320,
    height: 8,
    borderRadius: 999,
    backgroundColor: '#b7c4ad',
    transform: [{ rotate: '-16deg' }],
  },
  pin: {
    position: 'absolute',
    alignItems: 'center',
    justifyContent: 'center',
    width: 46,
    height: 46,
    borderWidth: 3,
    borderColor: '#ffffff',
    borderRadius: 999,
  },
  riderPin: {
    top: 126,
    left: '52%',
    backgroundColor: '#c84630',
  },
  operatorPin: {
    top: 72,
    left: '22%',
    backgroundColor: '#173c2a',
  },
  pinText: {
    color: '#ffffff',
    fontWeight: '900',
  },
  rescueButton: {
    alignItems: 'center',
    justifyContent: 'center',
    minHeight: 62,
    borderRadius: 12,
    backgroundColor: '#f49b32',
  },
  rescueButtonText: {
    color: '#1c1308',
    fontSize: 20,
    fontWeight: '900',
    textTransform: 'uppercase',
  },
  card: {
    gap: 14,
    padding: 18,
    borderRadius: 14,
    backgroundColor: '#ffffff',
  },
  cardTitle: {
    color: '#17211c',
    fontSize: 20,
    fontWeight: '900',
  },
  timeline: {
    gap: 12,
  },
  timelineRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  timelineDot: {
    width: 12,
    height: 12,
    borderRadius: 999,
    backgroundColor: '#173c2a',
  },
  timelineText: {
    color: '#35423a',
    fontSize: 16,
    fontWeight: '700',
  },
  grid: {
    flexDirection: 'row',
    gap: 12,
  },
  infoTile: {
    flex: 1,
    gap: 8,
    padding: 16,
    borderRadius: 14,
    backgroundColor: '#ffffff',
  },
  tileLabel: {
    color: '#6b776e',
    fontWeight: '700',
  },
  tileValue: {
    color: '#17211c',
    fontSize: 18,
    fontWeight: '900',
  },
  disclaimer: {
    color: '#5f6c64',
    fontSize: 13,
    lineHeight: 19,
  },
});

