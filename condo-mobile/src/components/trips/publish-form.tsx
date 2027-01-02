/** D03 Publish a trip (Figma 23:338, 72:1876–72:2640). Everything entered is on the phone at once. */
import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useRouter } from 'expo-router';

import { ApiError } from '@/api/client';
import type { Vehicle } from '@/api/driver-types';
import { useWallet } from '@/api/earnings';
import { queryClient } from '@/api/queries';
import { rideApi, rideKeys, tripsChanged, useBlockPickup, useEstimate, usePaymentWays, useUpcomingRides } from '@/api/rides';
import type { PaymentWays, Route, RouteLocation } from '@/api/ride-types';
import { DateSheet } from '@/components/driver/date-sheet';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { AppText, Button, Card, Icon } from '@/components/ui';
import { listOf, plateText } from '@/driver/texts';
import { standingOf } from '@/earnings/standing';
import { interpolate, useI18n } from '@/i18n/i18n';
import { addDays, stepTime } from '@/lib/addis-time';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { tripDraftStore } from '@/storage/trip-draft';
import { colors, spacing, touchTarget } from '@/theme/tokens';
import {
  canBePaid,
  DEFAULT_RETURN_TIME,
  estimateRequest,
  MAX_DAYS_AHEAD,
  outsideHours,
  payQuestion,
  publishRequest,
  readDraft,
  returnEstimateRequest,
  stopsWork,
  usableRoutes,
  approvedVehicles,
  type TripDraft,
  type TripRequest,
} from '@/trips/draft';
import { useDevParams } from '@/trips/dev-params';
import { useNow, useSettled } from '@/trips/hooks';
import { findRide, findSchedule, sameRequest, submitTrip, type Attempt, type Published } from '@/trips/submit';
import { dayText, daysText, fullDay, nameOf, refusalOf, timeText, tripLine } from '@/trips/texts';
import { conflictingRide } from '@/trips/view';

import { DriverSeats, Divider, OptionRow, Overline, RoundButton, Sheet, SwitchRow, TimeStepper } from './parts';
import { DayChips, EstimateCard, RouteCard } from './publish-cards';
import { TimeSheet } from './time-sheet';

const STEP_MINUTES = 15;
const SETTLE_MS = 400;

type Open = 'route' | 'stops' | 'date' | 'time' | 'returnTime' | 'vehicle';

async function send({ request, key }: Attempt): Promise<Published> {
  if (request.kind === 'ride') {
    const ride = await rideApi.publish(request.body, key);
    tripsChanged(ride);
    return { kind: 'ride', id: ride.id };
  }
  const { schedule } = await rideApi.createSchedule(request.body, key);
  tripsChanged();
  return { kind: 'schedule', id: schedule.id };
}

async function find(request: TripRequest): Promise<Published | null> {
  if (request.kind === 'ride') {
    const ride = findRide(await rideApi.upcoming(), request.body);
    return ride ? { kind: 'ride', id: ride.id } : null;
  }
  const schedule = findSchedule(await rideApi.schedules(), request.body);
  return schedule ? { kind: 'schedule', id: schedule.id } : null;
}

export function PublishForm({ userId, routes, vehicles, initial, pending }: {
  userId: string;
  routes: Route[];
  vehicles: Vehicle[];
  initial: TripDraft;
  /** Sent earlier without an answer. */
  pending: Attempt | null;
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const dev = useDevParams();
  const [draft, setDraft] = useState(initial);
  const [attempt, setAttempt] = useState(pending);
  const [failure, setFailure] = useState<{ error: unknown; sent: boolean } | null>(null);
  const [sending, setSending] = useState(false);
  const [open, setOpen] = useState<Open | null>((dev.open as Open | undefined) ?? null);
  const busy = useRef(false);
  const upcoming = useUpcomingRides();
  const wallet = useWallet();
  const blocks = useBlockPickup().data;
  const pay = usePaymentWays();
  const cashPaused = wallet.data ? standingOf(wallet.data.cashEligibility) === 'paused' : false;

  const change = (patch: Partial<TripDraft>) => {
    if (busy.current) return;
    const next = { ...draft, ...patch };
    setDraft(next);
    setFailure(null);
    tripDraftStore.save(userId, { draft: next, attempt });
  };
  const pick = (patch: Partial<TripDraft>) => {
    change(patch);
    setOpen(null);
  };

  const trip = readDraft(draft, routes, vehicles, now);
  const request = publishRequest(draft, trip);
  const outBody = estimateRequest(draft, trip);
  const backBody = returnEstimateRequest(draft, trip);
  const settled = useSettled(JSON.stringify([outBody, backBody]), SETTLE_MS);
  const isSettled = settled === JSON.stringify([outBody, backBody]);
  const out = useEstimate(isSettled ? outBody : null);
  const back = useEstimate(isSettled ? backBody : null);

  const finish = (published: Published, how: 'now' | 'earlier') => {
    if (how === 'earlier') tripsChanged();
    const params = { id: published.id, published: how };
    if (published.kind === 'ride') router.replace({ pathname: '/driving/trip/[id]', params });
    else router.replace({ pathname: '/driving/schedule/[id]', params });
  };

  const estimated = isSettled && !!out.data && (!backBody || !!back.data);
  // A retry needs no new estimate: it repeats the request that was already agreed to.
  const isRetry = !!attempt && !!request && sameRequest(attempt.request, request);
  const payable = !pay.data || canBePaid(draft, pay.data);
  const canPublish = !!request && ((estimated && payable) || isRetry);

  const submit = async () => {
    if (!request || busy.current) return;
    busy.current = true;
    setSending(true);
    setFailure(null);
    const remember = (next: Attempt | null) => {
      setAttempt(next);
      tripDraftStore.save(userId, { draft, attempt: next });
    };
    const outcome = await submitTrip(request, attempt, { newKey: () => Crypto.randomUUID(), remember, send, find });
    // After a success the form stays busy until the trip's screen has replaced it.
    if (outcome.result === 'failed') {
      busy.current = false;
      setSending(false);
      remember(outcome.attempt);
      setFailure({ error: outcome.error, sent: outcome.attempt !== null });
      const code = outcome.error instanceof ApiError ? outcome.error.code : null;
      if (code === 'ROUTE_INCOMPATIBLE') void queryClient.invalidateQueries({ queryKey: rideKeys.routes });
      if (code === 'JOURNEY_CONFLICT') void upcoming.refetch();
      // The ways to pay may have changed since they were read.
      if (code === 'VALIDATION_FAILED') void pay.refetch();
      if (code === 'DRIVER_NOT_ELIGIBLE') void queryClient.invalidateQueries({ queryKey: ['driver', 'profile'] });
      return;
    }
    if (outcome.result === 'earlier') {
      // Only the first try is settled; what was edited since is kept for the next visit.
      tripDraftStore.save(userId, { draft, attempt: null });
    } else {
      tripDraftStore.clear();
      if (draft.routeId) tripDraftStore.setLast(userId, { routeId: draft.routeId, time: draft.time });
    }
    finish(outcome.trip, outcome.result === 'earlier' ? 'earlier' : 'now');
  };

  // Coming back after a lost answer: the server may already have the trip.
  const lookUp = useEffectEvent(async (unanswered: Attempt) => {
    const published = await find(unanswered.request).catch(() => null);
    if (!published || busy.current) return;
    tripDraftStore.clear();
    finish(published, 'earlier');
  });
  useEffect(() => {
    if (pending) void lookUp(pending);
  }, [pending]);

  // `twice` also repeats a request that got no answer.
  const press = useEffectEvent(() => void submit());
  const pressNow = __DEV__ && !!dev.press && canPublish && !sending && (!failure || (dev.press === 'twice' && failure.sent));
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  // Shown for what was sent, or for an estimate the server refuses for the same reasons as publishing.
  const estimateError = isSettled ? (out.error ?? (backBody ? back.error : null)) : null;
  const refusedEstimate = estimateError instanceof ApiError && estimateError.problem.status >= 400 && estimateError.problem.status < 500 ? estimateError : null;
  const shown = sending ? null : (failure ?? (isRetry ? { error: null, sent: true } : refusedEstimate ? { error: refusedEstimate, sent: false } : null));
  const conflict = (() => {
    const code = shown?.error instanceof ApiError ? shown.error.code : null;
    if (code !== 'JOURNEY_CONFLICT' || !outBody || !trip.route) return undefined;
    const departure = Date.parse(outBody.departureAt);
    const arrival = new Date(departure + (trip.route.currentVersion?.typicalDurationS ?? 0) * 1000).toISOString();
    return conflictingRide(upcoming.data ?? [], outBody.departureAt, arrival);
  })();
  const refusal = shown ? refusalOf(shown.error, shown.sent, conflict ? tripLine(conflict, i18n) : null, m) : null;

  const today = isoDateInAddis(now);
  const windows = trip.problem === 'past' ? null : outsideHours(trip.route, trip.firstDate, draft.time);
  const timeProblem =
    trip.problem === 'past'
      ? m.trips.timePassed
      : windows
        ? windows.length > 0
          ? interpolate(m.trips.outsideHours, { hours: listOf(windows.map((w) => `${timeText(w.start, i18n)}–${timeText(w.end.replace(/^24/, '00'), i18n)}`), language) })
          : m.trips.noServiceDay
        : null;
  const arrival = out.data?.arrivalAt;
  const vehicleText = (vehicle: Vehicle) => `${vehicle.make} ${vehicle.model} · ${plateText(vehicle)}`;
  const options = approvedVehicles(vehicles);
  const title = trip.repeats ? interpolate(m.trips.publishDays, { days: daysText(draft.days, m, language) }) : m.trips.publishOne;

  return (
    <StepScreen
      title={m.trips.publish}
      subtitle={m.trips.publishSubtitle}
      topOn={failure}
      action={{
        label: refusal?.tone === 'warning' ? m.common.retry : title,
        onPress: () => void submit(),
        disabled: !canPublish,
        loading: sending,
      }}>
      {refusal ? (
        <View style={styles.refusal}>
          <Notice tone={refusal.tone} icon={refusal.icon} title={refusal.title} body={refusal.body} />
          {refusal.help === 'conflict' && conflict ? (
            <Button variant="soft" label={m.trips.seeThatTrip} onPress={() => router.push({ pathname: '/driving/trip/[id]', params: { id: conflict.id } })} />
          ) : null}
          {refusal.help === 'documents' ? <Button variant="soft" label={m.drive.seeWhatIsNeeded} onPress={() => router.push('/drive')} /> : null}
        </View>
      ) : null}

      <RouteCard
        route={trip.route}
        skipped={draft.skipped}
        stopsError={trip.problem === 'stops'}
        onRoute={() => setOpen('route')}
        onStops={() => setOpen('stops')}
      />

      <Card style={styles.card}>
        <View style={styles.row}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={m.trips.departureDay}
            accessibilityValue={{ text: fullDay(trip.firstDate, i18n) }}
            hitSlop={8}
            onPress={() => setOpen('date')}
            style={({ pressed }) => [styles.day, pressed && styles.pressed]}>
            <Overline>{trip.repeats ? m.trips.firstDay : m.trips.departure}</Overline>
            <AppText variant="labelStrong" color={colors.teal}>
              {dayText(trip.firstDate, now, m, i18n)}
            </AppText>
          </Pressable>
          <View style={styles.time}>
            <TimeStepper
              label={m.trips.departureTime}
              value={timeText(draft.time, i18n)}
              onEarlier={() => change({ time: stepTime(draft.time, STEP_MINUTES, -1) })}
              onLater={() => change({ time: stepTime(draft.time, STEP_MINUTES, 1) })}
              onOpen={() => setOpen('time')}
            />
          </View>
        </View>
        {timeProblem ? (
          <AppText variant="small" color={trip.problem === 'past' ? colors.danger : colors.amberDark} accessibilityLiveRegion="polite">
            {timeProblem}
          </AppText>
        ) : null}
        <AppText variant="small" color={colors.gray}>
          {arrival ? interpolate(m.trips.arrives, { time: formatTime(arrival, i18n) }) : m.trips.addisTime}
        </AppText>
        <Divider />
        <View style={styles.repeat}>
          <AppText variant="labelStrong">{m.trips.repeat}</AppText>
          <DayChips days={draft.days} onChange={(days) => change({ days })} />
          {trip.repeats ? null : (
            <AppText variant="caption" color={colors.gray}>
              {m.trips.repeatHelp}
            </AppText>
          )}
        </View>
      </Card>

      {trip.repeats && trip.reverse ? (
        <Card style={styles.card}>
          <SwitchRow
            title={m.trips.returnTitle}
            detail={nameOf(trip.reverse, language)}
            value={!!draft.returnTime}
            onChange={(on) => change({ returnTime: on ? DEFAULT_RETURN_TIME : null })}
          />
          {draft.returnTime ? (
            <>
              <Divider />
              <Overline>{m.trips.returnLeaves}</Overline>
              <TimeStepper
                label={m.trips.returnTime}
                value={timeText(draft.returnTime, i18n)}
                onEarlier={() => change({ returnTime: stepTime(draft.returnTime ?? DEFAULT_RETURN_TIME, STEP_MINUTES, -1) })}
                onLater={() => change({ returnTime: stepTime(draft.returnTime ?? DEFAULT_RETURN_TIME, STEP_MINUTES, 1) })}
                onOpen={() => setOpen('returnTime')}
              />
              {trip.problem === 'returnOverlap' ? (
                <AppText variant="caption" color={colors.danger} align="center" accessibilityLiveRegion="polite">
                  {m.trips.returnOverlap}
                </AppText>
              ) : null}
            </>
          ) : null}
        </Card>
      ) : null}

      <Card style={styles.card}>
        <View style={styles.row}>
          <View style={styles.seats}>
            <AppText variant="bodyStrong">{m.trips.seats}</AppText>
            <View style={styles.start}>
              <DriverSeats booked={trip.seats} total={trip.maxSeats} />
            </View>
          </View>
          <RoundButton icon="minus" label={m.trips.fewer} disabled={trip.seats <= 1} onPress={() => change({ seats: trip.seats - 1 })} />
          <AppText variant="title" align="center" style={styles.count} accessibilityLabel={interpolate(m.trips.seatsOf, { count: trip.seats, total: trip.maxSeats })}>
            {trip.seats}
          </AppText>
          <RoundButton icon="plus" label={m.trips.moreSeats} disabled={trip.seats >= trip.maxSeats} onPress={() => change({ seats: trip.seats + 1 })} />
        </View>
        <Divider />
        <Pressable
          accessibilityRole={options.length > 1 ? 'button' : undefined}
          disabled={options.length < 2}
          onPress={() => setOpen('vehicle')}
          style={styles.vehicle}>
          <Icon name="car" size={18} color={colors.teal} />
          <AppText variant="caption" style={styles.flex}>
            {trip.vehicle ? vehicleText(trip.vehicle) : m.drive.blockVehicle}
          </AppText>
          {options.length > 1 ? (
            <AppText variant="captionStrong" color={colors.teal}>
              {m.trips.change}
            </AppText>
          ) : null}
        </Pressable>
      </Card>

      <Card style={styles.card}>
        <SwitchRow title={m.trips.join} detail={m.trips.joinHelp} value={draft.joinOnTheWay} onChange={(joinOnTheWay) => change({ joinOnTheWay })} />
        {blocks?.allowed || draft.fromBlock ? (
          <>
            <Divider />
            <SwitchRow
              title={m.trips.fromBlock}
              detail={blocks ? interpolate(m.trips.fromBlockHelp, { metres: blocks.maxDistanceMetres, amount: formatMoney(blocks.surcharge, language).replace(' ', '\u00a0') }) : m.trips.fromBlockShort}
              value={!!draft.fromBlock}
              onChange={(fromBlock) => change({ fromBlock })}
            />
            {draft.fromBlock && blocks ? (
              <AppText variant="small" color={colors.gray}>
                {interpolate(m.trips.fromBlockMore, { count: blocks.maxPerRide, minutes: blocks.minutesBefore })}
              </AppText>
            ) : null}
          </>
        ) : null}
        {pay.data ? (
          <>
            <Divider />
            <HowRidersPay ways={pay.data} cash={!!draft.cash} onCash={(cash) => change({ cash })} />
          </>
        ) : null}
        {pay.data?.cash && draft.cash && cashPaused ? (
          <>
            <Notice tone="warning" body={m.money.publishPaused} />
            <Button variant="soft" label={m.money.toPay} onPress={() => router.push('/driving/commission')} />
          </>
        ) : null}
      </Card>

      {outBody ? (
        <EstimateCard
          title={backBody ? m.trips.estimateOut : m.trips.estimate}
          seats={trip.seats}
          estimate={isSettled ? out.data : undefined}
          failed={isSettled && out.isError}
          perTrip={trip.repeats}
          onRetry={() => void out.refetch()}
        />
      ) : null}
      {backBody ? (
        <EstimateCard
          title={m.trips.estimateBack}
          seats={trip.seats}
          estimate={isSettled ? back.data : undefined}
          failed={isSettled && back.isError}
          perTrip
          onRetry={() => void back.refetch()}
        />
      ) : null}

      {open === 'route' ? (
        <Sheet title={m.trips.chooseRoute} onClose={() => setOpen(null)}>
          {usableRoutes(routes).map((route) => (
            <OptionRow
              key={route.id}
              title={nameOf(route, language)}
              detail={`${route.code} · ${interpolate(m.trips.stopCount, { count: route.locations.length })} · ${interpolate(m.trips.minutes, { count: Math.round((route.currentVersion?.typicalDurationS ?? 0) / 60) })}`}
              selected={route.id === draft.routeId}
              onPress={() => pick(route.id === draft.routeId ? {} : { routeId: route.id, skipped: [] })}
            />
          ))}
        </Sheet>
      ) : null}
      {open === 'stops' && trip.route ? (
        <StopsSheet locations={trip.route.locations} skipped={draft.skipped} onChange={(skipped) => change({ skipped })} onClose={() => setOpen(null)} />
      ) : null}
      {open === 'date' ? (
        <DateSheet
          title={m.trips.departureDay}
          value={trip.firstDate < today ? undefined : trip.firstDate}
          min={today}
          max={addDays(today, MAX_DAYS_AHEAD)}
          onSelect={(date) => pick({ date })}
          onClose={() => setOpen(null)}
        />
      ) : null}
      {open === 'time' ? <TimeSheet title={m.trips.departureTime} value={draft.time} onSelect={(time) => pick({ time })} onClose={() => setOpen(null)} /> : null}
      {open === 'returnTime' && draft.returnTime ? (
        <TimeSheet title={m.trips.returnTime} value={draft.returnTime} onSelect={(returnTime) => pick({ returnTime })} onClose={() => setOpen(null)} />
      ) : null}
      {open === 'vehicle' ? (
        <Sheet title={m.trips.chooseVehicle} onClose={() => setOpen(null)}>
          {options.map((vehicle) => (
            <OptionRow
              key={vehicle.id}
              title={vehicleText(vehicle)}
              detail={interpolate(m.trips.seatCount, { count: vehicle.approvedPassengerSeats ?? 0 })}
              selected={vehicle.id === trip.vehicle?.id}
              onPress={() => pick({ vehicleId: vehicle.id, seats: null })}
            />
          ))}
        </Sheet>
      ) : null}
    </StepScreen>
  );
}

/** D03i, D03j: paying online is always there; cash only when Condo Ride allows it and the driver switches it on. */
function HowRidersPay({ ways, cash, onCash }: { ways: PaymentWays; cash: boolean; onCash: (cash: boolean) => void }) {
  const { m } = useI18n();
  const question = payQuestion(ways);
  if (question === 'alsoCash') return <SwitchRow title={m.trips.alsoCash} detail={m.trips.alsoCashHelp} value={cash} onChange={onCash} />;
  if (question === 'cashOnly') {
    return (
      <>
        <SwitchRow title={m.trips.takeCash} detail={m.trips.takeCashHelp} value={cash} onChange={onCash} />
        {cash ? null : <Notice tone="warning" title={m.trips.cashNeeded} body={m.trips.cashNeededHelp} />}
      </>
    );
  }
  if (question === 'noWay') return <Notice tone="warning" title={m.trips.noWayToPay} body={m.trips.noWayToPayHelp} />;
  return (
    <View style={styles.row} accessible>
      <View style={styles.flex}>
        <AppText variant="bodyStrong">{m.trips.payOnline}</AppText>
        <AppText variant="caption" color={colors.gray}>
          {m.trips.payOnlineHelp}
        </AppText>
      </View>
      <Icon name="mobile" size={20} color={colors.teal} />
    </View>
  );
}

function StopsSheet({ locations, skipped, onChange, onClose }: {
  locations: RouteLocation[];
  skipped: string[];
  onChange: (skipped: string[]) => void;
  onClose: () => void;
}) {
  const { m, language } = useI18n();
  const works = stopsWork(locations, skipped);
  return (
    <Sheet title={m.trips.stopsTitle} onClose={onClose} footer={<Button variant="secondary" label={m.trips.done} disabled={!works} onPress={onClose} />}>
      <AppText variant="caption" color={works ? colors.gray : colors.danger} accessibilityLiveRegion="polite">
        {works ? m.trips.stopsHelp : m.trips.stopsInvalid}
      </AppText>
      {locations.map(({ placeId, place, pickupAllowed, dropoffAllowed }) => (
        <SwitchRow
          key={placeId}
          title={nameOf(place, language)}
          detail={pickupAllowed && dropoffAllowed ? m.trips.getOnOff : pickupAllowed ? m.trips.getOn : dropoffAllowed ? m.trips.getOff : m.trips.notServed}
          value={!skipped.includes(placeId)}
          onChange={(on) => onChange(on ? skipped.filter((id) => id !== placeId) : [...skipped, placeId])}
        />
      ))}
    </Sheet>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  refusal: { gap: spacing.sm },
  card: { padding: spacing.md + spacing.xxs, gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget },
  day: { flex: 1, gap: spacing.xxs },
  time: { flex: 2 },
  pressed: { opacity: 0.6 },
  repeat: { gap: 10 },
  seats: { flex: 1, gap: spacing.xs + spacing.xxs },
  start: { alignSelf: 'flex-start' },
  count: { minWidth: 24 },
  vehicle: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm, minHeight: 28 },
});
