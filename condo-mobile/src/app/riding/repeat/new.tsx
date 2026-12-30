import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useLocalSearchParams, useRouter } from 'expo-router';

import type { NewRepeatPreview, RepeatPreview } from '@/api/repeat-types';
import { repeatApi, repeatChanged, useRepeatPreview } from '@/api/repeats';
import { seatsChanged, useUserId } from '@/api/bookings';
import { ApiError } from '@/api/client';
import { daysOf, maskOf } from '@/alerts/days';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { DayRow, todayInAddis, UntilChoice, Way } from '@/components/repeats/parts';
import { Divider, LoadFailed, Overline, Sheet } from '@/components/trips/parts';
import { DayChips } from '@/components/trips/publish-cards';
import { AppText, Button, Card } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { bodyOf, chosenDays, comingDays, toBook, type Chosen } from '@/repeats/days';
import { startRepeat, type RepeatAttempt } from '@/repeats/submit';
import { bookLabel, offeredDay, startProblem, untilText } from '@/repeats/texts';
import { MAX_SEATS } from '@/riding/search';
import { seatsText } from '@/riding/texts';
import { rideSearchStore } from '@/storage/ride-search';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useSettled } from '@/trips/hooks';
import { daysText, timeText } from '@/trips/texts';

const FIRST_DAYS = 3;
const FRIDAY = 5;

type Params = { rideId?: string; pickup?: string; dropoff?: string; seats?: string; weekdays?: string };
type From = Required<Omit<NewRepeatPreview, 'daysOfWeek'>>;

/** P16a A seat on every ride of a driver's repeating trip (Figma 89:2). */
export default function NewRepeatScreen() {
  const { m } = useI18n();
  const { rideId, pickup, dropoff, seats, weekdays } = useLocalSearchParams<Params>();
  const dev = useDevParams();
  const userId = useUserId();
  if (!rideId || !pickup || !dropoff || !userId) {
    return (
      <StepScreen title={m.repeat.title}>
        <Notice tone="warning" title={m.riding.unavailableTitle} body={m.riding.unavailableBody} />
      </StepScreen>
    );
  }
  const from = { rideId, pickupPlaceId: pickup, dropoffPlaceId: dropoff, seats: Math.min(MAX_SEATS, Math.max(1, Number(seats) || 1)) };
  return <Form key={`${rideId}${dev.link ?? ''}`} from={from} weekdays={!!weekdays} userId={userId} />;
}

function Form({ from, weekdays, userId }: { from: From; weekdays: boolean; userId: string }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const dev = useDevParams();
  const [chosen, setChosen] = useState<Chosen>({ days: null, until: null });
  const [attempt, setAttempt] = useState<RepeatAttempt | null>(() => rideSearchStore.repeat(userId));
  const [choosingUntil, setChoosingUntil] = useState(dev.open === 'until' || dev.open === 'date');
  const [all, setAll] = useState(dev.open === 'all');
  const [sending, setSending] = useState(false);
  const [failure, setFailure] = useState<{ error: unknown; sent: boolean } | null>(null);
  /** What was agreed to when the server said that it has changed. */
  const [refused, setRefused] = useState<RepeatPreview | null>(null);
  const [repeated, setRepeated] = useState<{ id: string | null } | null>(null);
  const busy = useRef(false);

  const wanted = useSettled(chosen.days && maskOf(chosen.days), 300);
  const query = useRepeatPreview(wanted === 0 ? null : { ...from, ...(wanted === null ? {} : { daysOfWeek: wanted }) });
  const preview = query.data;
  // Asked for with the search; the driver may not drive on all of them, or on others too.
  if (weekdays && preview && chosen.days === null) {
    const driven = daysOf(preview.scheduleDays);
    const asked = driven.filter((day) => day <= FRIDAY);
    setChosen({ ...chosen, days: asked.length > 0 ? asked : driven });
  }
  const none = chosen.days?.length === 0;
  // The price shown is still that of the days chosen before.
  const reading = query.isFetching || (chosen.days && maskOf(chosen.days)) !== wanted;

  const change = (next: Partial<Chosen>) => {
    setChosen((current) => ({ ...current, ...next }));
    setFailure(null);
  };
  const open = (id: string, started: 'now' | 'earlier') => {
    // My rides is what lies under it: going back never leads to this form again.
    router.dismissTo('/rides');
    router.push({ pathname: '/riding/repeat/[id]', params: { id, started } });
  };

  const submit = async () => {
    if (!preview || none || reading || busy.current) return;
    busy.current = true;
    setSending(true);
    setFailure(null);
    setRefused(null);
    const remember = (next: RepeatAttempt | null) => {
      rideSearchStore.setRepeat(userId, next);
      setAttempt(next);
    };
    try {
      const outcome = await startRepeat(bodyOf(preview, chosen), attempt, {
        newKey: () => Crypto.randomUUID(),
        remember,
        send: ({ body, key }) => repeatApi.create(body, key),
        list: repeatApi.list,
      });
      if (outcome.result === 'started' || outcome.result === 'earlier') {
        // The form stays busy until the other screen has replaced it.
        remember(null);
        if (outcome.result === 'started') repeatChanged(userId, outcome.repeat);
        else seatsChanged();
        open(outcome.result === 'started' ? outcome.repeat.id : outcome.id, outcome.result === 'started' ? 'now' : 'earlier');
        return;
      }
      if (outcome.result === 'already') setRepeated({ id: outcome.id });
      else if (outcome.result === 'changed') {
        const again = await query.refetch();
        if (again.isError) setFailure({ error: again.error, sent: false });
        else setRefused(preview);
      } else setFailure({ error: outcome.error, sent: outcome.attempt !== null });
    } catch (error) {
      // The key could not be written to the phone: nothing was sent.
      setFailure({ error, sent: false });
    }
    busy.current = false;
    setSending(false);
  };

  // Development links: `press=repeat` starts it, `press=twice` also tries again after a lost answer or agrees to new terms.
  const press = useEffectEvent(() => void submit());
  const stopped = !!failure || !!refused || !!repeated;
  const pressNow = __DEV__ && !!preview && !reading && !sending && !repeated && (dev.press === 'twice' || (dev.press === 'repeat' && !stopped));
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  const code = query.error instanceof ApiError ? query.error : null;
  const already = repeated ?? (code?.code === 'ALREADY_REPEATED' ? { id: code.problem.recurringBookingId ?? null } : null);
  if (already) {
    const { id } = already;
    return (
      <StepScreen title={m.repeat.title}>
        <Notice title={m.repeat.already} body={m.repeat.alreadyBody} />
        <Button variant="secondary" label={id ? m.repeat.seeIt : m.riding.seeBookings} onPress={() => (id ? router.replace({ pathname: '/riding/repeat/[id]', params: { id } }) : router.dismissTo('/rides'))} />
      </StepScreen>
    );
  }
  if (!preview) {
    const problem = query.isError ? startProblem(query.error, false, m) : null;
    return (
      <StepScreen title={m.repeat.title}>
        {problem?.help === 'rides' ? (
          <>
            <Notice tone={problem.tone} title={problem.title} body={problem.body} />
            <Button variant="secondary" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
          </>
        ) : problem ? (
          <LoadFailed title={m.repeat.loadPreview} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
        ) : (
          <Loading />
        )}
      </StepScreen>
    );
  }

  const days = comingDays(preview, chosen);
  const shown = all || days.length <= FIRST_DAYS + 1 ? days : days.slice(0, FIRST_DAYS);
  const hidden = days.length - shown.length;
  const boardsAt = (of: RepeatPreview) => timeText(of.pickup.time ?? of.departureTime, i18n);
  const time = boardsAt(preview);
  const amount = formatMoney(preview.payablePerDay, language);
  const varies = days.some(({ payable }) => payable && payable.amountMinor !== preview.payablePerDay.amountMinor);
  // Without an answer the first try may have worked: a preview that could not be read says nothing about that.
  const problem = failure ? startProblem(failure.error, failure.sent, m) : null;
  const terms = (of: RepeatPreview) => `${boardsAt(of)} · ${formatMoney(of.payablePerDay, language)}`;
  const same = refused !== null && terms(refused) === terms(preview);

  return (
    <StepScreen
      title={m.repeat.title}
      topOn={failure ?? refused}
      footer={
        problem?.help === 'rides' ? (
          <Button variant="secondary" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
        ) : (
          <>
            <Button variant="secondary" label={problem ? m.common.retry : bookLabel(toBook(days), m)} loading={sending || (reading && !none)} disabled={none} onPress={() => void submit()} />
            {same ? <Button variant="soft" label={m.riding.otherRides} disabled={sending} onPress={() => router.dismissTo('/')} /> : null}
          </>
        )
      }>
      {problem ? <Notice tone={problem.tone} title={problem.title} body={problem.body} /> : null}
      {refused && !problem ? (
        <Notice tone="warning" title={m.repeat.changedTitle} body={same ? m.repeat.changedSame : interpolate(m.repeat.changedBefore, { before: terms(refused), now: terms(preview) })} />
      ) : null}
      {query.isError && !problem ? <Notice tone="warning" icon="wifiOff" body={m.repeat.loadPreview} /> : null}

      <Card style={styles.card}>
        <Overline>{m.repeat.way}</Overline>
        <Way pickup={preview.pickup} dropoff={preview.dropoff} />
        <AppText variant="caption" color={colors.gray}>
          {[interpolate(m.repeat.withDriver, { time, name: preview.driver.firstName }), `${preview.vehicle.make} ${preview.vehicle.model}`, preview.seats > 1 ? seatsText(preview.seats, m) : null].filter(Boolean).join(' · ')}
        </AppText>
      </Card>

      <Card style={styles.card}>
        <Overline>{m.alerts.days}</Overline>
        <DayChips days={chosenDays(preview, chosen)} available={daysOf(preview.scheduleDays)} onChange={(next) => change({ days: next })} />
        <AppText variant="caption" color={none ? colors.danger : colors.gray} accessibilityLiveRegion="polite">
          {none ? m.alerts.daysMissing : interpolate(m.repeat.drives, { days: daysText(daysOf(preview.scheduleDays), m, language) })}
        </AppText>
      </Card>

      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`${m.repeat.until}: ${untilText(chosen.until ?? preview.validUntil, m, i18n)}. ${m.trips.change}`}
        onPress={() => setChoosingUntil(true)}>
        <Card style={styles.row}>
          <View style={styles.flex}>
            <AppText variant="bodyStrong">{m.repeat.until}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {untilText(chosen.until ?? preview.validUntil, m, i18n)}
            </AppText>
          </View>
          <AppText variant="captionStrong" color={colors.teal}>
            {m.trips.change}
          </AppText>
        </Card>
      </Pressable>

      <Card style={styles.row}>
        <View style={styles.flex}>
          <AppText variant="bodyStrong">{varies ? m.repeat.eachDayMost : m.repeat.eachDay}</AppText>
          <AppText variant="caption" color={colors.gray}>
            {m.repeat.eachDayHelp}
          </AppText>
        </View>
        <AppText variant="heading" color={colors.teal}>
          {reading ? '…' : amount}
        </AppText>
      </Card>

      {none ? null : (
        <Card style={styles.list}>
          <Overline>{m.repeat.nextDays}</Overline>
          {days.length === 0 ? <AppText variant="caption">{m.repeat.noDays}</AppText> : null}
          {shown.map((day, i) => (
            <View key={day.date}>
              {i > 0 ? <Divider /> : null}
              <DayRow day={day} {...offeredDay(day, time, m)} />
            </View>
          ))}
          {hidden > 0 ? (
            <Pressable accessibilityRole="button" hitSlop={8} onPress={() => setAll(true)} style={styles.more}>
              <AppText variant="captionStrong" color={colors.teal}>
                {interpolate(m.repeat.showMore, { count: hidden })}
              </AppText>
            </Pressable>
          ) : null}
        </Card>
      )}

      <AppText variant="caption" color={colors.gray}>
        {m.repeat.note}
      </AppText>

      {choosingUntil ? (
        <Sheet title={m.repeat.untilTitle} onClose={() => setChoosingUntil(false)} footer={<Button variant="secondary" label={m.trips.done} onPress={() => setChoosingUntil(false)} />}>
          <UntilChoice until={chosen.until} min={todayInAddis()} max={preview.validUntil} onChange={(until) => change({ until })} />
        </Sheet>
      ) : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  list: { gap: spacing.xs },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  more: { paddingVertical: spacing.sm },
});
