/**
 * D05a Somebody asks to join on the way (Figma 46:399): one request at a time, soonest pickup first, readable and
 * tappable at a glance. Nothing is accepted without the driver's tap.
 */
import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, Vibration, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useRouter } from 'expo-router';

import { moneyChanged } from '@/api/earnings';
import { queryClient } from '@/api/queries';
import { rideKeys } from '@/api/rides';
import { runApi, runKeys, useJoinRequests } from '@/api/runs';
import type { JoinRequest } from '@/api/run-types';
import { DriverSeats } from '@/components/trips/parts';
import { AppText, Icon } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { createDecider, type Answer, type Decision } from '@/running/decide';
import { openRequests } from '@/running/requests';
import { minutesText, minutesTo, riderName } from '@/running/texts';
import { clockText, secondsLeft } from '@/running/timing';
import type { RunView } from '@/running/view';
import { colors, radius, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';
import { useDevParams } from '@/trips/dev-params';

import { RiderRow, SmallButton } from './parts';

const ATTENTION = [0, 500, 200, 500];
/** A tap meant for the previous request must not answer the next one. */
const SETTLE_MS = 600;

const decide = createDecider({
  newKey: () => Crypto.randomUUID(),
  send: (bookingId, answer, key) => (answer === 'accept' ? runApi.accept(bookingId, key) : runApi.reject(bookingId, key)),
});

/** Development only. */
let pressedLink: string | undefined;

export interface Decided {
  decision: Decision;
  request: JoinRequest;
}

/** Asks the server every 5 s while the ride is on its way, and gets the driver's attention once for each request. */
export function useRequests(view: RunView, now: number): JoinRequest[] {
  // By the server's word: before it knows of the start, nobody can ask to join.
  const query = useJoinRequests(view.ride.id, view.ride.status === 'IN_PROGRESS' && view.status === 'IN_PROGRESS');
  const items = view.status === 'IN_PROGRESS' ? openRequests(query.data ?? [], now) : [];
  const seen = useRef(new Set<string>());
  const ids = items.map((item) => item.bookingId).join();
  const announce = useEffectEvent(() => {
    const fresh = items.filter((item) => !seen.current.has(item.bookingId));
    fresh.forEach((item) => seen.current.add(item.bookingId));
    if (fresh.length > 0) Vibration.vibrate(ATTENTION);
  });
  useEffect(() => announce(), [ids]);
  return items;
}

/** `key` it by booking. */
export function JoinRequestPanel({ view, request, more, now, onDecided }: {
  view: RunView;
  request: JoinRequest;
  more: number;
  now: number;
  onDecided: (decided: Decided) => void;
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const dev = useDevParams();
  const router = useRouter();
  const [busy, setBusy] = useState<Answer | null>(null);
  const [trouble, setTrouble] = useState<'unknown' | 'cash' | null>(null);
  const [armed, setArmed] = useState(false);
  useEffect(() => {
    const timer = setTimeout(() => setArmed(true), SETTLE_MS);
    return () => clearTimeout(timer);
  }, []);
  const left = secondsLeft(request.expiresAt, now);
  const minutes = minutesText(minutesTo(request.estimatedPickupAt, now), m);
  const ahead =
    request.stopsAway <= 0
      ? interpolate(m.run.requestNext, { minutes })
      : request.stopsAway === 1
        ? interpolate(m.run.requestStop, { minutes })
        : interpolate(m.run.requestStops, { count: request.stopsAway, minutes });

  const answer = async (choice: Answer) => {
    if (busy) return;
    setBusy(choice);
    setTrouble(null);
    const decision = await decide(request.bookingId, choice);
    if (decision === 'unknown' || decision === 'cash') {
      setBusy(null);
      setTrouble(decision);
      if (decision === 'cash') moneyChanged();
      return;
    }
    queryClient.setQueryData<JoinRequest[]>(runKeys.requests(view.ride.id), (old) =>
      old?.filter((item) => item.bookingId !== request.bookingId),
    );
    void queryClient.invalidateQueries({ queryKey: rideKeys.rides });
    onDecided({ decision, request });
  };
  const press = useEffectEvent((what: string) => {
    if (what === 'accept') void answer('accept');
    if (what === 'decline') void answer('reject');
  });
  useEffect(() => {
    if (!__DEV__ || !dev.press) return;
    const { press: what, link } = dev;
    const timer = setTimeout(() => {
      // One link answers one request, not the next one too.
      if (pressedLink === link) return;
      pressedLink = link;
      press(what);
    }, SETTLE_MS);
    return () => clearTimeout(timer);
  }, [dev]);

  return (
    <View style={styles.panel} accessibilityLiveRegion="assertive">
      <View style={styles.top}>
        <View style={styles.flex}>
          <AppText variant="microStrong" color={left <= 30 ? colors.danger : colors.gray} style={styles.overline}>
            {interpolate(m.run.requestOverline, { time: clockText(left) })}
          </AppText>
          <AppText variant="title" accessibilityRole="header">
            {nameOf(request.pickup, language)}
          </AppText>
        </View>
        <View style={styles.right}>
          <AppText variant="title" color={colors.teal}>
            {`+${formatMoney(request.payable, language)}`}
          </AppText>
          <AppText variant="small" color={colors.gray} align="right">
            {ahead}
          </AppText>
        </View>
      </View>
      <View style={styles.rider}>
        <RiderRow
          rider={request}
          title={interpolate(m.run.requestTo, { name: riderName(request, m), stop: nameOf(request.dropoff, language) })}
          detail={`${request.seats === 1 ? m.run.seatOne : interpolate(m.trips.seatCount, { count: request.seats })} · ${request.paymentMethod === 'CASH' ? m.trips.paymentCash : m.run.paidInApp}`}
        />
      </View>
      <View style={styles.seats}>
        <Icon name="people" size={16} color={colors.gray} />
        <AppText variant="caption" color={colors.gray} style={styles.flex}>
          {[
            interpolate(m.run.onBoard, { count: view.onBoard, total: view.ride.seatsTotal }),
            more === 0 ? null : more === 1 ? m.run.requestMore : interpolate(m.run.requestsMore, { count: more }),
          ]
            .filter(Boolean)
            .join(' · ')}
        </AppText>
        <DriverSeats booked={view.onBoard} total={view.ride.seatsTotal} />
      </View>
      {trouble ? (
        <AppText variant="captionStrong" color={colors.danger} accessibilityRole="alert">
          {trouble === 'cash' ? m.run.requestCash : m.run.requestUnknown}
        </AppText>
      ) : null}
      {trouble === 'cash' ? <SmallButton label={m.run.requestCashLink} onPress={() => router.push('/driving/commission')} /> : null}
      <View style={styles.choice}>
        <BigButton label={m.run.decline} busy={busy === 'reject'} disabled={!!busy || !armed} onPress={() => void answer('reject')} />
        <BigButton primary label={m.run.accept} busy={busy === 'accept'} disabled={!!busy || !armed} onPress={() => void answer('accept')} />
      </View>
    </View>
  );
}

function BigButton({ label, primary, busy, disabled, onPress }: { label: string; primary?: boolean; busy: boolean; disabled: boolean; onPress: () => void }) {
  const fg = primary ? colors.onTeal : colors.dark;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ disabled, busy }}
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [styles.big, primary ? styles.accept : styles.decline, (pressed || disabled) && styles.faded]}>
      {busy ? <ActivityIndicator color={fg} /> : primary ? <Icon name="tick" size={22} color={fg} /> : null}
      <AppText variant="heading" color={fg} align="center">
        {label}
      </AppText>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  overline: { textTransform: 'uppercase', letterSpacing: 0.6 },
  panel: { gap: spacing.md },
  top: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
  right: { alignItems: 'flex-end', flexShrink: 1 },
  rider: { backgroundColor: colors.bg, borderRadius: 14, padding: spacing.md },
  seats: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  choice: { flexDirection: 'row', gap: spacing.md },
  big: { flex: 1, height: 72, borderRadius: radius.button, flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: spacing.sm },
  accept: { backgroundColor: colors.teal },
  decline: { backgroundColor: colors.bg },
  faded: { opacity: 0.6 },
});
