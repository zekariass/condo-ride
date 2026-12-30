/** Pieces of the trips screens (Figma D02a, D03a–h, D13, D14). */
import type { ReactNode } from 'react';
import { KeyboardAvoidingView, Modal, Platform, Pressable, ScrollView, StyleSheet, Switch, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { ApiError, NETWORK_ERROR } from '@/api/client';
import { AppText, Button, Card, EmptyState, Icon, type IconName } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';

export function Sheet({ title, gray, onClose, footer, children }: { title: string; /** Under white cards. */ gray?: boolean; onClose: () => void; footer?: ReactNode; children: ReactNode }) {
  const { m } = useI18n();
  return (
    <Modal transparent animationType="slide" onRequestClose={onClose}>
      <Pressable style={styles.scrim} accessibilityRole="button" accessibilityLabel={m.drive.close} onPress={onClose} />
      <KeyboardAvoidingView pointerEvents="box-none" style={styles.flex} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <SafeAreaView edges={['bottom']} style={[styles.sheet, gray && styles.sheetGray]} accessibilityViewIsModal>
          <View style={styles.sheetHandle} />
          <ScrollView style={styles.sheetScroll} contentContainerStyle={styles.sheetBody} keyboardShouldPersistTaps="handled">
            <AppText variant="heading" accessibilityRole="header">
              {title}
            </AppText>
            {children}
          </ScrollView>
          {footer ? <View style={styles.sheetFooter}>{footer}</View> : null}
        </SafeAreaView>
      </KeyboardAvoidingView>
    </Modal>
  );
}

/** One of several choices, full width. */
export function OptionRow({ title, detail, selected, onPress }: { title: string; detail?: string; selected: boolean; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="radio"
      accessibilityState={{ selected }}
      accessibilityLabel={detail ? `${title}. ${detail}` : title}
      onPress={onPress}
      style={[styles.option, selected && styles.optionSelected]}>
      <View style={styles.flex}>
        <AppText variant="bodyStrong">{title}</AppText>
        {detail ? (
          <AppText variant="caption" color={colors.gray}>
            {detail}
          </AppText>
        ) : null}
      </View>
      {selected ? <Icon name="tick" size={18} color={colors.teal} /> : null}
    </Pressable>
  );
}

export function SwitchRow({ title, detail, value, disabled, onChange }: {
  title: string;
  detail?: string;
  value: boolean;
  disabled?: boolean;
  onChange: (value: boolean) => void;
}) {
  return (
    <View style={styles.row}>
      <View style={styles.flex}>
        <AppText variant="bodyStrong">{title}</AppText>
        {detail ? (
          <AppText variant="caption" color={colors.gray}>
            {detail}
          </AppText>
        ) : null}
      </View>
      <Toggle label={title} hint={detail} value={value} disabled={disabled} onChange={onChange} />
    </View>
  );
}

export function Toggle({ label, hint, value, disabled, onChange }: { label: string; hint?: string; value: boolean; disabled?: boolean; onChange: (value: boolean) => void }) {
  return (
    <Switch
      accessibilityLabel={label}
      accessibilityHint={hint}
      value={value}
      disabled={disabled}
      onValueChange={onChange}
      trackColor={{ true: colors.teal, false: colors.line }}
      thumbColor={colors.white}
      ios_backgroundColor={colors.line}
      // On iOS it would stick to the top of its row.
      style={styles.toggle}
    />
  );
}

/** `gray`: not the main thing of its card. */
export function RoundButton({ icon, label, gray, disabled, onPress }: { icon: IconName; label: string; gray?: boolean; disabled?: boolean; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ disabled: !!disabled }}
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [styles.round, gray && styles.roundGray, (pressed || disabled) && styles.faded]}>
      <Icon name={icon} size={18} color={gray ? colors.dark : colors.teal} />
    </Pressable>
  );
}

/** − value +, where the value itself opens the full picker. */
export function TimeStepper({ value, label, onEarlier, onLater, onOpen }: {
  value: string;
  label: string;
  onEarlier: () => void;
  onLater: () => void;
  onOpen: () => void;
}) {
  const { m } = useI18n();
  return (
    <View style={styles.stepper}>
      <RoundButton icon="minus" label={m.trips.earlier} onPress={onEarlier} />
      <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityValue={{ text: value }} onPress={onOpen} style={styles.stepperValue}>
        <AppText variant="clock" align="center" numberOfLines={1} adjustsFontSizeToFit>
          {value}
        </AppText>
      </Pressable>
      <RoundButton icon="plus" label={m.trips.laterTime} onPress={onLater} />
    </View>
  );
}

/** Booked seats filled, free ones empty, as the driver counts them. */
export function DriverSeats({ booked, total }: { booked: number; total: number }) {
  const { m } = useI18n();
  return (
    <View style={styles.seats} accessible accessibilityLabel={interpolate(m.trips.bookedOf, { booked, total })}>
      {Array.from({ length: total }, (_, i) => (
        <View key={i} style={[styles.seat, i < booked ? styles.seatBooked : null]} />
      ))}
    </View>
  );
}

export function Overline({ children }: { children: string }) {
  return (
    <AppText variant="microStrong" color={colors.gray} style={styles.overline}>
      {children}
    </AppText>
  );
}

export function KeyValue({ label, value, strong }: { label: string; value: string; strong?: boolean }) {
  return (
    <View style={styles.keyValue} accessible accessibilityLabel={`${label}: ${value}`}>
      <AppText variant={strong ? 'section' : 'label'} color={strong ? colors.dark : colors.gray} style={[styles.keyLabel, !strong && styles.regular]}>
        {label}
      </AppText>
      <AppText variant={strong ? 'field' : 'label'} color={strong ? colors.teal : colors.dark} align="right" style={[styles.keyText, strong && styles.bold]}>
        {value}
      </AppText>
    </View>
  );
}

export function Divider() {
  return <View style={styles.divider} />;
}

/** Tappable card that leads to another screen. */
export function LinkCard({ icon, title, detail, outlined, onPress }: { icon: IconName; title: string; detail?: string; outlined?: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={detail ? `${title}. ${detail}` : title} onPress={onPress}>
      <Card outlined={outlined} style={styles.linkCard}>
        <View style={styles.tile}>
          <Icon name={icon} size={20} color={colors.teal} />
        </View>
        <View style={styles.flex}>
          <AppText variant="bodyStrong">{title}</AppText>
          {detail ? (
            <AppText variant="caption" color={colors.gray}>
              {detail}
            </AppText>
          ) : null}
        </View>
        <Icon name="chevronRight" size={16} color={colors.gray} />
      </Card>
    </Pressable>
  );
}

export function LoadFailed({ title, error, busy, onRetry }: { title: string; error: unknown; busy: boolean; onRetry: () => void }) {
  const { m } = useI18n();
  const offline = error instanceof ApiError && error.code === NETWORK_ERROR;
  return (
    <>
      <EmptyState icon={offline ? 'wifiOff' : 'alert'} title={title} body={offline ? m.drive.loadFailedBody : m.drive.errorGeneric} />
      <Button variant="secondary" label={m.common.retry} loading={busy} onPress={onRetry} />
    </>
  );
}

const styles = StyleSheet.create({
  toggle: { alignSelf: 'center' },
  flex: { flex: 1 },
  scrim: { ...StyleSheet.absoluteFill, backgroundColor: colors.scrim },
  sheet: {
    marginTop: 'auto',
    maxHeight: '88%',
    backgroundColor: colors.white,
    borderTopLeftRadius: radius.xl,
    borderTopRightRadius: radius.xl,
  },
  sheetGray: { backgroundColor: colors.bg },
  sheetScroll: { flexGrow: 0 },
  sheetHandle: { alignSelf: 'center', marginTop: spacing.sm + 2, width: 36, height: 4, borderRadius: 2, backgroundColor: colors.handle },
  sheetBody: { padding: spacing.xl, gap: spacing.md },
  sheetFooter: { paddingHorizontal: spacing.xl, paddingBottom: spacing.md, gap: spacing.sm },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget },
  option: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.md,
    minHeight: touchTarget + 8,
    padding: spacing.md,
    borderRadius: radius.md,
    borderWidth: 2,
    borderColor: colors.line,
    backgroundColor: colors.white,
  },
  optionSelected: { borderColor: colors.teal },
  round: {
    width: 44,
    height: 44,
    borderRadius: 22,
    backgroundColor: colors.tealBg,
    alignItems: 'center',
    justifyContent: 'center',
  },
  roundGray: { backgroundColor: colors.bg },
  faded: { opacity: 0.4 },
  stepper: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  stepperValue: { flex: 1, minHeight: touchTarget, justifyContent: 'center' },
  seats: { flexDirection: 'row', flexWrap: 'wrap', gap: 3, maxWidth: 76, justifyContent: 'flex-end' },
  seat: { width: 10, height: 13, borderRadius: 3, backgroundColor: colors.line },
  seatBooked: { backgroundColor: colors.teal },
  overline: { textTransform: 'uppercase', letterSpacing: 0.7 },
  keyValue: { flexDirection: 'row', alignItems: 'baseline', justifyContent: 'space-between', gap: spacing.md },
  regular: { fontWeight: '400' },
  bold: { fontWeight: '700' },
  keyLabel: { flexShrink: 1 },
  keyText: { flexShrink: 1 },
  divider: { height: 1, backgroundColor: colors.line },
  linkCard: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.md },
  tile: { width: 40, height: 40, borderRadius: radius.md, backgroundColor: colors.tealBg, alignItems: 'center', justifyContent: 'center' },
});
