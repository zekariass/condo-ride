/** Pieces of the running-trip screens (Figma D04, D05, D05a, D06). */
import { useState, type ReactNode } from 'react';
import { Alert, Linking, Platform, Pressable, StyleSheet, View } from 'react-native';

import type { ManifestPassenger } from '@/api/run-types';
import { Notice } from '@/components/driver/parts';
import { Sheet } from '@/components/trips/parts';
import { AppText, Avatar, Button, Card, Icon, type IconName } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { allowLocation, record, runQueue } from '@/running/runs';
import { useOffline, useSharing, useUnsent } from '@/running/hooks';
import type { StoredAction } from '@/running/store';
import { refusalText, riderName, seatsAndFare } from '@/running/texts';
import { problemsOf, type RunStop, type RunView } from '@/running/view';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';

/** Runs an action that is written to the phone first, and says so when that fails: nothing is shown as done then. */
export function useKeep(): (action: () => void) => void {
  const { m } = useI18n();
  return (action) => {
    try {
      action();
    } catch {
      Alert.alert(m.run.notKept);
    }
  };
}

export function SmallButton({ label, tone = 'soft', icon, disabled, hint, onPress }: {
  label: string;
  tone?: 'soft' | 'solid' | 'outline';
  icon?: IconName;
  disabled?: boolean;
  hint?: string;
  onPress: () => void;
}) {
  const fg = tone === 'solid' ? colors.onTeal : tone === 'soft' ? colors.teal : colors.dark;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityHint={hint}
      accessibilityState={{ disabled: !!disabled }}
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [styles.small, styles[tone], (pressed || disabled) && styles.faded]}>
      {icon ? <Icon name={icon} size={16} color={fg} /> : null}
      <AppText variant="captionStrong" color={fg} align="center">
        {label}
      </AppText>
    </Pressable>
  );
}

export function RiderRow({ rider, title, detail, tone = 'gray', right, children }: {
  rider: Pick<ManifestPassenger, 'firstName' | 'seats' | 'payable' | 'paymentMethod'> & { code?: string };
  /** Instead of the name alone, for example "Pick up …". */
  title?: string;
  detail?: string;
  tone?: 'gray' | 'success' | 'amber';
  right?: ReactNode;
  /** Buttons, under the name so that they stay large. */
  children?: ReactNode;
}) {
  const i18n = useI18n();
  const name = riderName(rider, i18n.m);
  const color = { gray: colors.gray, success: colors.success, amber: colors.amberDark }[tone];
  return (
    <View style={styles.rider}>
      <View style={styles.riderTop}>
        <Avatar name={name} size={36} />
        <View style={styles.flex}>
          <AppText variant="bodyStrong">{title ?? name}</AppText>
          <AppText variant="caption" color={color}>
            {detail ?? seatsAndFare(rider, i18n.m, i18n)}
          </AppText>
        </View>
        {right}
      </View>
      {children ? <View style={styles.actions}>{children}</View> : null}
    </View>
  );
}

/** Without a code the name and the booking code have to match. */
export function ByHandSheet({ rider, onConfirm, onClose }: { rider: ManifestPassenger; onConfirm: () => void; onClose: () => void }) {
  const { m } = useI18n();
  return (
    <Sheet
      title={m.run.byHandTitle}
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" label={m.run.byHandConfirm} onPress={onConfirm} />
          <Button variant="soft" label={m.run.back} onPress={onClose} />
        </>
      }>
      <AppText variant="body">{interpolate(m.run.byHandBody, { name: riderName(rider, m), code: rider.code })}</AppText>
    </Sheet>
  );
}

export function DoneMark() {
  return (
    <View style={styles.done}>
      <Icon name="tick" size={16} color={colors.success} />
    </View>
  );
}

/** What was paid; both answers can be corrected until the trip is completed. */
export function CashButtons({ rideId, rider }: { rideId: string; rider: ManifestPassenger }) {
  const { m, language } = useI18n();
  const keep = useKeep();
  const [changing, setChanging] = useState(false);
  if (rider.paymentMethod !== 'CASH') return null;
  const amount = formatMoney(rider.payable, language);
  const answer = (paid: boolean) =>
    keep(() => {
      setChanging(false);
      // The same answer again would be refused.
      if (rider.cashCollectionStatus === (paid ? 'COLLECTED' : 'NOT_COLLECTED')) return;
      record(
        rideId,
        paid
          ? { type: 'CASH_COLLECTED', bookingId: rider.bookingId, amountMinor: rider.payable.amountMinor }
          : { type: 'CASH_NOT_COLLECTED', bookingId: rider.bookingId },
      );
    });
  if (rider.cashCollectionStatus === 'PENDING' || changing) {
    return (
      <>
        <SmallButton tone="solid" icon="cash" label={interpolate(m.run.gotCash, { amount })} onPress={() => answer(true)} />
        <SmallButton tone="outline" label={m.run.noCash} onPress={() => answer(false)} />
      </>
    );
  }
  const got = rider.cashCollectionStatus === 'COLLECTED';
  return (
    <View style={styles.cash}>
      <AppText variant="captionStrong" color={got ? colors.success : colors.amberDark} style={styles.shrink}>
        {interpolate(got ? m.run.cashGot : m.run.cashNot, { amount })}
      </AppText>
      <Pressable accessibilityRole="button" onPress={() => setChanging(true)} style={styles.link}>
        <AppText variant="captionStrong" color={colors.teal}>
          {m.run.change}
        </AppText>
      </Pressable>
    </View>
  );
}

/** Said all the time while it is shared, and when it is not although it should be. */
export function LocationNotice({ rideId }: { rideId: string }) {
  const { m } = useI18n();
  const sharing = useSharing();
  const [settings, setSettings] = useState(false);
  if (sharing === 'sharing') return <Notice icon="location" body={m.run.sharing} />;
  if (sharing !== 'denied') return null;
  return (
    <View style={styles.notice}>
      <Notice tone="warning" icon="location" title={m.run.notSharing} body={m.run.notSharingBody} />
      <Button
        variant="soft"
        label={settings ? m.run.openSettings : m.run.allowLocation}
        onPress={() => {
          if (settings) void Linking.openSettings();
          else void allowLocation(rideId).then((result) => setSettings(result === 'settings'));
        }}
      />
    </View>
  );
}

export function SyncNotice() {
  const { m } = useI18n();
  const offline = useOffline();
  const unsent = useUnsent();
  if (offline) {
    const body = unsent === 0 ? m.run.offlineNone : unsent === 1 ? m.run.offlineOne : interpolate(m.run.offlineMany, { count: unsent });
    return <Notice tone="warning" icon="wifiOff" title={m.run.offlineTitle} body={body} />;
  }
  return unsent > 0 ? (
    <AppText variant="caption" color={colors.gray} accessibilityLiveRegion="polite">
      {m.run.sending}
    </AppText>
  ) : null;
}

/** Refused actions with what to do next. Riders who keep the trip from starting or ending are settled right here. */
export function Problems({ view, actions }: { view: RunView; actions: StoredAction[] }) {
  const i18n = useI18n();
  const { m } = i18n;
  const keep = useKeep();
  const [byHand, setByHand] = useState<string | null>(null);
  const rideId = view.ride.id;
  return problemsOf(actions).map(({ key, ids, cause, bookingId }) => {
    const rider = view.passengers.find((p) => p.bookingId === bookingId);
    const { title, body } = refusalText(cause, rider ? riderName(rider, m) : null, m, i18n);
    const command = cause.type === 'READY' || cause.type === 'START' || cause.type === 'COMPLETE';
    const open = view.passengers.filter((p) => cause.bookingIds?.includes(p.bookingId) && p.status === 'CONFIRMED');
    // After five wrong codes the server refuses the right one too: only the check by hand is left.
    const codeRefused = cause.code === 'CODE_INVALID' && rider?.status === 'CONFIRMED' ? rider : null;
    return (
      <Card key={key} style={styles.problem}>
        <Notice tone="danger" title={title} body={body} />
        {open.map((p) => (
          <RiderRow key={p.bookingId} rider={p} detail={`${riderName({ code: p.code }, m)} · ${seatsAndFare(p, m, i18n)}`}>
            <SmallButton label={m.run.checkIn} onPress={() => keep(() => record(rideId, { type: 'BOARDED', bookingId: p.bookingId, method: 'MANUAL' }))} />
            <SmallButton tone="outline" label={m.run.noShow} onPress={() => keep(() => record(rideId, { type: 'NO_SHOW', bookingId: p.bookingId }))} />
          </RiderRow>
        ))}
        {codeRefused ? <Button variant="secondary" label={m.run.byHand} onPress={() => setByHand(codeRefused.bookingId)} /> : null}
        {codeRefused && byHand === codeRefused.bookingId ? (
          <ByHandSheet
            rider={codeRefused}
            onClose={() => setByHand(null)}
            onConfirm={() =>
              keep(() => {
                setByHand(null);
                record(rideId, { type: 'BOARDED', bookingId: codeRefused.bookingId, method: 'MANUAL' });
                runQueue.dismiss(rideId, ids);
              })
            }
          />
        ) : null}
        {command ? (
          <Button variant="secondary" icon="retry" label={m.run.tryAgain} disabled={open.length > 0} onPress={() => keep(() => runQueue.retry(cause))} />
        ) : (
          <Button variant="soft" label={m.run.gotIt} onPress={() => keep(() => runQueue.dismiss(rideId, ids))} />
        )}
      </Card>
    );
  });
}

/** The phone's own maps app does the navigation; the app has no map yet (W-9). */
export function useDirections(by: 'car' | 'foot' = 'car'): (stop: Pick<RunStop, 'location'>) => void {
  const { m } = useI18n();
  return ({ location }) => {
    if (!location) return;
    const to = `${location.lat},${location.lng}`;
    const walk = by === 'foot';
    const web = `https://www.google.com/maps/dir/?api=1&travelmode=${walk ? 'walking' : 'driving'}&destination=${to}`;
    const app = Platform.select({
      ios: `https://maps.apple.com/?dirflg=${walk ? 'w' : 'd'}&daddr=${to}`,
      android: `google.navigation:q=${to}${walk ? '&mode=w' : ''}`,
      default: web,
    });
    Linking.openURL(app)
      .catch(() => Linking.openURL(web))
      .catch(() => Alert.alert(m.run.directionsFailed));
  };
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shrink: { flexShrink: 1 },
  small: {
    minHeight: touchTarget - 4,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: spacing.xs + spacing.xxs,
    paddingHorizontal: spacing.md,
    paddingVertical: spacing.sm,
    borderRadius: radius.md,
    borderWidth: 1.5,
    flexGrow: 1,
    flexShrink: 1,
  },
  soft: { backgroundColor: colors.tealBg, borderColor: colors.tealBg },
  solid: { backgroundColor: colors.teal, borderColor: colors.teal },
  outline: { backgroundColor: colors.white, borderColor: colors.line },
  faded: { opacity: 0.45 },
  rider: { gap: spacing.sm },
  riderTop: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  actions: { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: spacing.sm },
  done: { width: 32, height: 32, borderRadius: 16, backgroundColor: colors.successLight, alignItems: 'center', justifyContent: 'center' },
  // A line of its own: beside a button the amount would be squeezed.
  cash: { width: '100%', flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: spacing.sm },
  link: { minHeight: touchTarget - 4, justifyContent: 'center', paddingHorizontal: spacing.sm },
  notice: { gap: spacing.sm },
  problem: { gap: spacing.md, padding: spacing.md },
});
