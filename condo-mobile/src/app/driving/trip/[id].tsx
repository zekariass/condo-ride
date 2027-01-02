import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { ApiError } from '@/api/client';
import { rideApi, tripsChanged, useRide, useRoutes } from '@/api/rides';
import type { DriverRide } from '@/api/ride-types';
import type { RunRide } from '@/api/run-types';
import { runApi } from '@/api/runs';
import { ChatsCard } from '@/components/contact/parts';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { GetHelp } from '@/components/support/parts';
import { Divider, DriverSeats, KeyValue, LinkCard, LoadFailed, OptionRow, Overline, Sheet } from '@/components/trips/parts';
import { AppText, Button, Card, EmptyState, StatusPill } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDate, formatMoney, formatTime } from '@/lib/format';
import { useSession } from '@/session/session';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { reverseOf } from '@/trips/draft';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { outcomeUnknown } from '@/trips/submit';
import { CANCEL_REASONS, cancelReasonText, nameOf, rideStatus, type CancelReason } from '@/trips/texts';
import { bookedAfter, canCancel, isTimeToRun } from '@/trips/view';

/** D13a–d One trip: seats per section, facts, cancelling (Figma 72:2856–72:3135). Running it is on the next screen. */
export default function TripScreen() {
  const { m } = useI18n();
  const { id } = useLocalSearchParams<{ id: string }>();
  const dev = useDevParams();
  const query = useRide(id);
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  if (query.data) return <Trip key={`${id}${dev.link ?? ''}`} ride={query.data} stale={query.isError} refreshControl={<RefreshControl {...pull} />} />;
  const missing = query.error instanceof ApiError && query.error.problem.status === 404;
  return (
    <StepScreen title={m.trips.trip}>
      {missing ? (
        <EmptyState icon="calendar" title={m.trips.notFound} body={m.trips.notFoundBody} />
      ) : query.isError ? (
        <LoadFailed title={m.trips.loadFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Trip({ ride, stale, refreshControl }: {
  ride: DriverRide;
  stale: boolean;
  refreshControl: React.ComponentProps<typeof StepScreen>['refreshControl'];
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const { canPublish } = useSession();
  const { published } = useLocalSearchParams<{ published?: 'now' | 'earlier' }>();
  const dev = useDevParams();
  const [cancelling, setCancelling] = useState(dev.open === 'cancel');
  const routes = useRoutes();
  const reverse = reverseOf(routes.data?.find((route) => route.id === ride.route.id), routes.data ?? []);
  const status = rideStatus(ride.status, m);

  return (
    <StepScreen title={m.trips.trip} refreshControl={refreshControl}>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {published && ride.status === 'PUBLISHED' ? (
        <Notice
          tone="success"
          title={published === 'earlier' ? m.trips.earlierTitle : m.trips.publishedTitle}
          body={published === 'earlier' ? m.trips.earlierBody : m.trips.publishedBody}
        />
      ) : null}

      <Card style={styles.card}>
        <View style={styles.spread}>
          <StatusPill tone={status.tone} label={status.label} />
          <StatusPill tone="teal" label={ride.route.code} />
        </View>
        <View>
          <AppText variant="title">{formatTime(ride.departureAt, i18n)}</AppText>
          <AppText variant="caption" color={colors.gray}>
            {formatDate(ride.departureAt, i18n)}
          </AppText>
          <AppText variant="bodyStrong">{nameOf(ride.route, language)}</AppText>
        </View>
        <Divider />
        <View style={styles.spread}>
          <AppText variant="captionStrong" color={colors.gray} style={styles.flex}>
            {interpolate(m.trips.seatsBooked, { booked: ride.seatsBooked, total: ride.seatsTotal })}
          </AppText>
          <DriverSeats booked={ride.seatsBooked} total={ride.seatsTotal} />
        </View>
      </Card>

      {canCancel(ride) || ride.status === 'IN_PROGRESS' ? <OpenRun ride={ride} /> : null}
      <ChatsCard rideId={ride.id} />
      <Condition ride={ride} />

      {ride.cancelReason ? <Notice tone="danger" icon="info" title={m.trips.why} body={cancelReasonText(ride.cancelReason, m)} /> : null}
      {published && canPublish && reverse && ride.status === 'PUBLISHED' ? (
        <Button
          variant="soft"
          label={m.trips.publishBack}
          onPress={() => router.replace({ pathname: '/driving/publish', params: { wayBackOf: ride.id } })}
        />
      ) : null}

      <Stops ride={ride} />

      <Card style={styles.card}>
        <KeyValue label={m.trips.fare} value={formatMoney(ride.farePerSeatFullRoute, language)} />
        <KeyValue label={m.trips.payment} value={ride.paymentMethods.map((p) => (p === 'CASH' ? m.trips.paymentCash : m.trips.paymentGateway)).join(' + ') || m.trips.paymentNone} />
        <KeyValue label={m.trips.vehicle} value={`${ride.vehicle.make} ${ride.vehicle.model}\n${ride.vehicle.plate}`} />
        <KeyValue label={m.trips.joinShort} value={ride.enRouteBookingEnabled ? m.trips.on : m.trips.off} />
        <KeyValue label={m.trips.fromBlock} value={ride.blockPickupEnabled ? m.trips.on : m.trips.off} />
      </Card>

      {ride.scheduleId ? (
        <LinkCard
          icon="repeat"
          title={m.trips.partOfSchedule}
          onPress={() => router.push({ pathname: '/driving/schedule/[id]', params: { id: ride.scheduleId as string } })}
        />
      ) : null}
      <GetHelp ride={ride.id} />
      {canCancel(ride) ? <Button variant="dangerOutline" label={m.trips.cancel} onPress={() => setCancelling(true)} /> : null}
      {cancelling && canCancel(ride) ? <CancelSheet ride={ride} onClose={() => setCancelling(false)} /> : null}
    </StepScreen>
  );
}

/** The way to the riders and to running the trip: the main button once it is time, a plain card before. */
function OpenRun({ ride }: { ride: DriverRide }) {
  const { m } = useI18n();
  const router = useRouter();
  const now = useNow();
  const open = () => router.push({ pathname: '/driving/run/[id]', params: { id: ride.id } });
  if (isTimeToRun(ride, now)) return <Button variant="secondary" icon="route" label={m.run.openTrip} onPress={open} />;
  return <LinkCard icon="people" title={m.run.manifest} onPress={open} />;
}

/** A conditional departure: what it depends on, and until the deadline the choice to run it in any case. */
function Condition({ ride }: { ride: RunRide }) {
  const i18n = useI18n();
  const { m } = i18n;
  const dev = useDevParams();
  const now = useNow();
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // The same key until the server has answered.
  const key = useRef<string | null>(null);

  const operate = async () => {
    if (sending) return;
    setSending(true);
    setError(null);
    key.current ??= Crypto.randomUUID();
    try {
      tripsChanged(await runApi.operateAnyway(ride.id, key.current));
    } catch (e) {
      const unknown = outcomeUnknown(e);
      if (!unknown) key.current = null;
      setError(unknown ? m.trips.cancelUnknown : driverErrorMessage(e, m));
      tripsChanged();
    } finally {
      setSending(false);
    }
  };
  const press = useEffectEvent(operate);
  useEffect(() => {
    if (!__DEV__ || dev.press !== 'operate') return;
    const timer = setTimeout(() => void press(), 500);
    return () => clearTimeout(timer);
  }, [dev.press]);

  const { conditionalDeadlineAt: deadline, minimumPassengers, minimumJourneyRevenue } = ride;
  if (ride.departureCommitment !== 'CONDITIONAL' || !canCancel(ride)) return null;
  if (ride.operateAnyway) return <Notice tone="success" body={m.run.operating} />;
  if (!deadline || Date.parse(deadline) <= now.getTime()) return null;
  const time = formatTime(deadline, i18n);
  const conditions = [
    minimumPassengers ? interpolate(m.run.conditionPassengers, { count: minimumPassengers, time }) : null,
    minimumJourneyRevenue ? interpolate(m.run.conditionRevenue, { amount: formatMoney(minimumJourneyRevenue, i18n.language), time }) : null,
  ];
  return (
    <Card style={styles.card}>
      <Notice tone="warning" title={m.run.condition} body={conditions.filter(Boolean).join(' ')} />
      {error ? (
        <AppText variant="caption" color={colors.danger} accessibilityRole="alert">
          {error}
        </AppText>
      ) : null}
      <Button variant="secondary" label={m.run.operateAnyway} loading={sending} onPress={() => void operate()} />
    </Card>
  );
}

function Stops({ ride }: { ride: DriverRide }) {
  const i18n = useI18n();
  const { m, language, clock } = i18n;
  const last = ride.stops.length - 1;
  return (
    <Card style={styles.card}>
      <Overline>{m.trips.stops}</Overline>
      {ride.stops.map((stop, i) => {
        const booked = bookedAfter(ride, stop.seq);
        const to = ride.stops.find((s) => s.placeId === booked?.to);
        const detail =
          i === last
            ? m.trips.arrival
            : !stop.pickup && !stop.dropoff
              ? m.trips.notServed
              : booked && booked.seats > 0 && to
                ? interpolate(m.trips.bookedTo, { count: booked.seats, stop: nameOf(to, language) })
                : null;
        return (
          <View key={stop.seq} style={styles.stop} accessible>
            <AppText variant="captionStrong" color={colors.gray} style={clock === 'ethiopian' ? styles.stopTimeWide : styles.stopTime}>
              {formatTime(i === last ? stop.plannedArrivalAt : stop.plannedDepartureAt, i18n)}
            </AppText>
            <View style={[styles.dot, i === last && styles.dotEnd]} />
            <View style={styles.flex}>
              <AppText variant="bodyStrong">{nameOf(stop, language)}</AppText>
              {detail ? (
                <AppText variant="caption" color={colors.gray}>
                  {detail}
                </AppText>
              ) : null}
            </View>
          </View>
        );
      })}
    </Card>
  );
}

function CancelSheet({ ride, onClose }: { ride: DriverRide; onClose: () => void }) {
  const { m } = useI18n();
  const dev = useDevParams();
  const [reason, setReason] = useState<CancelReason | null>(dev.open === 'cancel' ? 'VEHICLE_PROBLEM' : null);
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // The same key until the server has answered; another reason is another request.
  const intent = useRef<{ reason: string; key: string } | null>(null);

  const confirm = async () => {
    if (!reason || sending) return;
    setSending(true);
    setError(null);
    if (intent.current?.reason !== reason) intent.current = { reason, key: Crypto.randomUUID() };
    try {
      tripsChanged(await rideApi.cancel(ride.id, reason, intent.current.key));
      onClose();
    } catch (e) {
      const unknown = outcomeUnknown(e);
      if (!unknown) intent.current = null;
      setError(unknown ? m.trips.cancelUnknown : driverErrorMessage(e, m));
      // It may be cancelled, or started, by now: the screen closes this sheet when it is.
      tripsChanged();
      setSending(false);
    }
  };

  return (
    <Sheet
      title={m.trips.cancelTitle}
      onClose={onClose}
      footer={
        <>
          {error ? (
            <AppText variant="caption" color={colors.danger} accessibilityRole="alert" accessibilityLiveRegion="polite">
              {error}
            </AppText>
          ) : null}
          <Button variant="danger" label={m.trips.cancelConfirm} disabled={!reason} loading={sending} onPress={() => void confirm()} />
          <Button variant="soft" label={m.trips.keep} disabled={sending} onPress={onClose} />
        </>
      }>
      {ride.seatsBooked > 0 ? (
        <Notice
          tone="warning"
          icon="alert"
          title={ride.seatsBooked === 1 ? m.trips.cancelBookedOne : interpolate(m.trips.cancelBooked, { count: ride.seatsBooked })}
          body={m.trips.cancelBookedBody}
        />
      ) : null}
      {ride.scheduleId ? (
        <AppText variant="caption" color={colors.gray}>
          {m.trips.cancelScheduleNote}
        </AppText>
      ) : null}
      <AppText variant="captionStrong">{m.trips.cancelWhy}</AppText>
      <View accessibilityRole="radiogroup" style={styles.reasons}>
        {CANCEL_REASONS.map((code) => (
          <OptionRow key={code} title={cancelReasonText(code, m)} selected={reason === code} onPress={() => setReason(code)} />
        ))}
      </View>
    </Sheet>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  spread: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: spacing.md },
  stop: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 36 },
  stopTime: { width: 42 },
  /** "10:45 afternoon" goes on two lines. */
  stopTimeWide: { width: 70 },
  dot: { width: 12, height: 12, borderRadius: 6, borderWidth: 3, borderColor: colors.teal },
  dotEnd: { borderRadius: 2, borderColor: colors.amber, backgroundColor: colors.amber },
  reasons: { gap: spacing.sm },
});
