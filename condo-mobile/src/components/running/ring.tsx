/** The waiting time as a ring (Figma 25:2), from two half circles: the app has no drawing library. */
import { StyleSheet, View } from 'react-native';

import { AppText } from '@/components/ui';
import { colors } from '@/theme/tokens';

const SIZE = 84;
const WIDTH = 7;

/** `share` 1 = full. Each half shows the part of a half circle that is turned into it. */
export function WaitRing({ share, value, label, spoken }: { share: number; value: string; label: string; spoken: string }) {
  const degrees = share * 360;
  const turn = (to: number) => ({ transform: [{ rotate: `${to - 135}deg` }] });
  return (
    <View style={styles.ring} accessible accessibilityRole="timer" accessibilityLabel={spoken}>
      <View style={[styles.circle, styles.track]} />
      {degrees > 0 ? (
        <View style={[styles.half, styles.right]}>
          <View style={[styles.circle, styles.arc, styles.inRight, turn(Math.min(degrees, 180))]} />
        </View>
      ) : null}
      {degrees > 180 ? (
        <View style={styles.half}>
          <View style={[styles.circle, styles.arc, turn(degrees)]} />
        </View>
      ) : null}
      <AppText variant="heading">{value}</AppText>
      <AppText variant="micro" color={colors.gray}>
        {label}
      </AppText>
    </View>
  );
}

const styles = StyleSheet.create({
  ring: { width: SIZE, height: SIZE, alignItems: 'center', justifyContent: 'center' },
  circle: { position: 'absolute', width: SIZE, height: SIZE, borderRadius: SIZE / 2, borderWidth: WIDTH },
  track: { borderColor: colors.amberLight },
  arc: { left: 0, top: 0, borderTopColor: colors.amber, borderRightColor: colors.amber, borderBottomColor: 'transparent', borderLeftColor: 'transparent' },
  half: { position: 'absolute', left: 0, top: 0, width: SIZE / 2, height: SIZE, overflow: 'hidden' },
  right: { left: SIZE / 2 },
  inRight: { left: -SIZE / 2 },
});
