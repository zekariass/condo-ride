/** Pieces of the trips screens (Figma D02a, D03a–h, D13, D14). */
import type { ReactNode } from 'react';
import { KeyboardAvoidingView, Modal, Platform, Pressable, ScrollView, StyleSheet, Switch, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { ApiError, NETWORK_ERROR } from '@/api/client';
import { AppText, Button, Card, EmptyState, Icon, type IconName } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';

export function Sheet({ title, onClose, footer, children }: { title: string; onClose: () => void; footer?: ReactNode; children: ReactNode }) {
  const { m } = useI18n();
  return (
    <Modal transparent animationType="slide" onRequestClose={onClose}>
      <Pressable style={styles.scrim} accessibilityRole="button" accessibilityLabel={m.drive.close} onPress={onClose} />
      <KeyboardAvoidingView pointerEvents="box-none" style={styles.flex} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <SafeAreaView edges={['bottom']} style={styles.sheet} accessibilityViewIsModal>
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
    />
  );
}

export function RoundButton({ icon, label, disabled, onPress }: { icon: IconName; label: string; disabled?: boolean; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ disabled: !!disabled }}
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [styles.round, (pressed || disabled) && styles.faded]}>
      <Icon name={icon} size={18} color={colors.teal} />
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
        <AppText variant="title" align="center" numberOfLines={1} adjustsFontSizeToFit>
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
    <AppText variant="captionStrong" color={colors.gray}>
      {children}
    </AppText>
  );
}

export function KeyValue({ label, value, strong }: { label: string; value: string; strong?: boolean }) {
  return (
    <View style={styles.keyValue} accessible accessibilityLabel={`${label}: ${value}`}>
      <AppText variant={strong ? 'bodyStrong' : 'caption'} color={strong ? colors.dark : colors.gray} style={styles.keyLabel}>
        {label}
      </AppText>
      <AppText variant={strong ? 'heading' : 'captionStrong'} color={strong ? colors.teal : colors.dark} align="right" style={styles.keyText}>
        {value}
      </AppText>
    </View>
  );
}

export function Divider() {
  return <View style={styles.divider} />;
}

/** Tappable card that leads to another screen. */
export function LinkCard({ icon, title, detail, onPress }: { icon: IconName; title: string; detail?: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={detail ? `${title}. ${detail}` : title} onPress={onPress}>
      <Card style={styles.linkCard}>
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
  flex: { flex: 1 },
  scrim: { ...StyleSheet.absoluteFill, backgroundColor: colors.scrim },
  sheet: {
    marginTop: 'auto',
    maxHeight: '88%',
    backgroundColor: colors.white,
    borderTopLeftRadius: radius.xl,
    borderTopRightRadius: radius.xl,
  },
  sheetScroll: { flexGrow: 0 },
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
  faded: { opacity: 0.4 },
  stepper: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  stepperValue: { flex: 1, minHeight: touchTarget, justifyContent: 'center' },
  seats: { flexDirection: 'row', flexWrap: 'wrap', gap: 3, maxWidth: 76, justifyContent: 'flex-end' },
  seat: { width: 10, height: 13, borderRadius: 3, backgroundColor: colors.line },
  seatBooked: { backgroundColor: colors.teal },
  keyValue: { flexDirection: 'row', alignItems: 'baseline', justifyContent: 'space-between', gap: spacing.md },
  keyLabel: { flexShrink: 1 },
  keyText: { flexShrink: 1 },
  divider: { height: 1, backgroundColor: colors.line },
  linkCard: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.md },
  tile: { width: 40, height: 40, borderRadius: radius.md, backgroundColor: colors.tealBg, alignItems: 'center', justifyContent: 'center' },
});
