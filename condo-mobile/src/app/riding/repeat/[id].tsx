import { useEffect, useEffectEvent, useState } from 'react';
import { Pressable, RefreshControl, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import type { Repeat, RepeatDay, RepeatPatch } from '@/api/repeat-types';
import { changeRepeat, repeatApi, useRepeat } from '@/api/repeats';
import { useUserId } from '@/api/bookings';
import { ApiError } from '@/api/client';
import { daysOf, maskOf } from '@/alerts/days';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { DayRow, ReleaseNotes, todayInAddis, UntilChoice, Way } from '@/components/repeats/parts';
import { sameTrip } from '@/components/riding/booking-parts';
import { Divider, LoadFailed, Overline, Sheet } from '@/components/trips/parts';
import { DayChips } from '@/components/trips/publish-cards';
import { AppText, Button, Card, EmptyState, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { nextBooked, released } from '@/repeats/days';
import { changeProblem, goOnLabel, lastDayOf, repeatedDay, repeatStatus, stoppedText, untilText, whenText } from '@/repeats/texts';
import { toParam } from '@/riding/params';
import { seatsText } from '@/riding/texts';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, usePull } from '@/trips/hooks';
import { fullDay, timeText } from '@/trips/texts';

type RefreshProp = React.ComponentProps<typeof StepScreen>['refreshControl'];
type Asking = 'pause' | 'stop' | 'edit';

/** P16b–d A repeating booking: its coming days, or why it stopped (Figma 89:112, 89:216, 89:290). */
export default function RepeatScreen() {
  const { m } = useI18n();
  const router = useRouter();
  const { id } = useLocalSearchParams<{ id: string }>();
  const dev = useDevParams();
  const userId = useUserId();
  const { query, repeat } = useRepeat(id);
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const missing = query.error instanceof ApiError && query.error.problem.status === 404;
  if (repeat && userId && !missing) return <Details key={`${id}${dev.link ?? ''}`} repeat={repeat} userId={userId} stale={query.isError} refreshControl={<RefreshControl {...pull} />} />;
  return (
    <StepScreen title={m.repeat.running}>
      {missing ? (
        <>
          <EmptyState icon="repeat" title={m.repeat.gone} body={m.repeat.goneBody} />
          <Button variant="secondary" label={m.riding.seeBookings} onPress={() => router.dismissTo('/rides')} />
        </>
      ) : query.isError ? (
        <LoadFailed title={m.repeat.loadFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Details({ repeat, userId, stale, refreshControl }: { repeat: Repeat; userId: string; stale: boolean; refreshControl: RefreshProp }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const { started } = useLocalSearchParams<{ started?: 'now' | 'earlier' }>();
  const dev = useDevParams();
  const [asking, setAsking] = useState<Asking | null>(dev.open === 'pause' || dev.open === 'stop' ? dev.open : dev.open === 'edit' || dev.open === 'date' ? 'edit' : null);
  /** What is on its way: a day, or a change of the whole. */
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const send = async (what: string, request: () => Promise<Repeat>, done: (now: Repeat) => boolean) => {
    if (busy) return;
    setBusy(what);
    setError(null);
    try {
      await changeRepeat(userId, repeat.id, request, done);
      setAsking(null);
    } catch (e) {
      setError(changeProblem(e, what === 'change' ? 'change' : 'skip', m));
    } finally {
      setBusy(null);
    }
  };
  const patch = (body: RepeatPatch, done: (now: Repeat) => boolean) => send('change', () => repeatApi.update(repeat, body), done);
  const setStatus = (status: Repeat['status']) => patch({ status }, (now) => now.status === status);
  const goOn = () => {
    const { proposal } = repeat;
    // The button says what is new, so pressing it agrees to it.
    const agreed = proposal ? { agreedDepartureTime: proposal.departureTime, agreedPayable: proposal.payablePerDay } : {};
    void patch({ status: 'ACTIVE', ...agreed }, (now) => now.status === 'ACTIVE');
  };
  const stateOf = (now: Repeat, date: string) => now.days.find((day) => day.date === date)?.state;
  const skip = ({ date }: RepeatDay) => void send(date, () => repeatApi.skip(repeat.id, date), (now) => stateOf(now, date) === 'SKIPPED');
  const undo = ({ date }: RepeatDay) => void send(date, () => repeatApi.unskip(repeat.id, date), (now) => stateOf(now, date) !== 'SKIPPED');

  const { proposal } = repeat;
  const active = repeat.status === 'ACTIVE';
  // A day that cannot be cancelled for free any more is cancelled in its booking, with what that means.
  const skippable = (day: RepeatDay) => active && ((day.state === 'BOOKED' && !!day.freeToCancel && !day.byHand) || day.state === 'OPEN');

  // Development links: `press=skip|undo` for the first such day, `press=go` for the main button, also of the sheet that is open.
  const press = useEffectEvent(() => {
    const day = repeat.days.find((one) => (dev.press === 'skip' ? skippable(one) : one.state === 'SKIPPED'));
    if (dev.press === 'skip' && day) skip(day);
    else if (dev.press === 'undo' && day) undo(day);
    else if (dev.press === 'go' && asking === 'edit') void patch({ daysOfWeek: 1 }, (now) => now.daysOfWeek === 1);
    else if (dev.press === 'go' && asking) void setStatus(asking === 'stop' ? 'ENDED' : 'PAUSED');
    else if (dev.press === 'go') goOn();
  });
  useEffect(() => {
    if (!dev.press) return;
    const timer = setTimeout(press, 2000);
    return () => clearTimeout(timer);
  }, [dev.press]);

  const status = repeatStatus(repeat.status, m);
  const why = stoppedText(repeat, m);
  const driver = `${repeat.driver.firstName}, ${repeat.vehicle.make} ${repeat.vehicle.model}`;
  const amount = formatMoney(repeat.agreedPayable, language);
  const findOther = <Button variant="soft" label={m.riding.otherRides} onPress={() => router.push({ pathname: '/riding/results', params: { search: toParam(sameTrip(repeat, new Date(), 7)) } })} />;
  // Without a proposal there is nothing to agree to.
  const changed = repeat.pauseReason === 'TIME_CHANGED' || repeat.pauseReason === 'FARE_CHANGED';
  const errorText = error ? (
    <AppText variant="caption" color={colors.danger} accessibilityRole="alert" accessibilityLiveRegion="polite">
      {error}
    </AppText>
  ) : null;

  return (
    <StepScreen title={m.repeat.running} refreshControl={refreshControl}>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {started && active ? (
        <Notice
          tone="success"
          title={started === 'earlier' ? m.repeat.earlier : m.repeat.started}
          body={started === 'earlier' ? m.repeat.earlierBody : nextBooked(repeat) ? m.repeat.startedBody : m.repeat.startedNone}
        />
      ) : null}
      {why ? <Notice tone={why.tone} title={why.title} body={why.body} /> : null}

      {proposal ? (
        <Card style={styles.card}>
          <Terms label={m.repeat.before} time={repeat.pickup.time} amount={amount} />
          <Divider />
          <Terms label={m.repeat.now} time={proposal.pickupTime} amount={formatMoney(proposal.payablePerDay, language)} strong />
        </Card>
      ) : null}

      <Card style={styles.card}>
        <View style={styles.head}>
          <View style={styles.headText}>
            <AppText variant="heading">{whenText(repeat, m, i18n)}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {untilText(lastDayOf(repeat), m, i18n)}
            </AppText>
          </View>
          <StatusPill tone={status.tone} label={status.label} />
        </View>
        <Divider />
        <Way pickup={repeat.pickup} dropoff={repeat.dropoff} />
        <AppText variant="caption" color={colors.gray}>
          {interpolate(proposal ? m.repeat.summaryPaused : m.repeat.summary, { seats: seatsText(repeat.seats, m), amount, driver })}
        </AppText>
      </Card>

      {asking ? null : errorText}
      {active || repeat.days.length > 0 ? (
        <Card style={styles.list}>
          <Overline>{active ? m.repeat.coming : m.repeat.bookedDays}</Overline>
          {repeat.days.map((day, i) => {
            const { bookingId } = day;
            const booked = day.state === 'BOOKED';
            const date = fullDay(day.date, i18n);
            return (
              <View key={day.date}>
                {i > 0 ? <Divider /> : null}
                <DayRow day={day} {...repeatedDay(day, m)} onOpen={booked && bookingId ? () => router.push({ pathname: '/riding/booking/[id]', params: { id: bookingId } }) : undefined}>
                  {skippable(day) ? (
                    <DayAction label={m.repeat.skip} name={interpolate(m.repeat.skipLabel, { day: date })} busy={busy === day.date} disabled={busy !== null} onPress={() => skip(day)} />
                  ) : active && day.state === 'SKIPPED' ? (
                    <DayAction label={m.repeat.undo} name={interpolate(m.repeat.undoLabel, { day: date })} busy={busy === day.date} disabled={busy !== null} onPress={() => undo(day)} />
                  ) : null}
                </DayRow>
              </View>
            );
          })}
          {repeat.days.length === 0 ? <AppText variant="caption">{m.repeat.comingNone}</AppText> : null}
        </Card>
      ) : null}

      {active ? (
        <>
          <Button variant="soft" label={m.repeat.changeDays} disabled={busy !== null} onPress={() => setAsking('edit')} />
          <Button variant="soft" label={m.repeat.pause} disabled={busy !== null} onPress={() => setAsking('pause')} />
        </>
      ) : null}
      {repeat.status === 'PAUSED' && (proposal || !changed) ? <Button variant="secondary" label={goOnLabel(repeat, m, i18n)} loading={busy === 'change' && !asking} disabled={busy !== null} onPress={goOn} /> : null}
      {repeat.status === 'ENDED' || changed ? findOther : null}
      {repeat.status !== 'ENDED' ? <Button variant="dangerOutline" label={m.repeat.stop} disabled={busy !== null} onPress={() => setAsking('stop')} /> : null}

      {(asking === 'pause' && active) || (asking === 'stop' && repeat.status !== 'ENDED') ? (
        <Sheet
          title={asking === 'stop' ? m.repeat.stopTitle : m.repeat.pauseTitle}
          onClose={() => setAsking(null)}
          footer={
            <>
              {errorText}
              <Button
                variant={asking === 'stop' ? 'danger' : 'secondary'}
                label={asking === 'stop' ? m.repeat.stop : m.repeat.pause}
                loading={busy !== null}
                onPress={() => void setStatus(asking === 'stop' ? 'ENDED' : 'PAUSED')}
              />
              <Button variant="soft" label={active ? m.repeat.keep : m.alerts.keep} disabled={busy !== null} onPress={() => setAsking(null)} />
            </>
          }>
          <AppText variant="body">{asking === 'stop' ? m.repeat.stopBody : m.repeat.pauseBody}</AppText>
          <ReleaseNotes released={released(repeat.days)} />
        </Sheet>
      ) : null}
      {asking === 'edit' && active ? (
        <EditSheet repeat={repeat} busy={busy !== null} error={errorText} onClose={() => setAsking(null)} onSave={(body) => void patch(body, (now) => (body.daysOfWeek ?? now.daysOfWeek) === now.daysOfWeek && (body.validUntil === undefined || (now.validUntil ?? null) === body.validUntil))} />
      ) : null}
    </StepScreen>
  );
}

/** One line of the comparison: when and for how much. */
function Terms({ label, time, amount, strong }: { label: string; time: string | null | undefined; amount: string; strong?: boolean }) {
  const i18n = useI18n();
  const value = time ? `${timeText(time, i18n)} · ${amount}` : amount;
  return (
    <View style={styles.terms} accessible accessibilityLabel={`${label}: ${value}`}>
      <AppText variant="body" color={strong ? colors.dark : colors.gray}>
        {label}
      </AppText>
      <AppText variant={strong ? 'heading' : 'bodyStrong'} color={strong ? colors.teal : colors.gray} align="right" style={styles.flex}>
        {value}
      </AppText>
    </View>
  );
}

function DayAction({ label, name, busy, disabled, onPress }: { label: string; name: string; busy: boolean; disabled: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={name} accessibilityState={{ disabled, busy }} disabled={disabled} hitSlop={spacing.md} onPress={onPress} style={[styles.action, disabled && styles.faded]}>
      <AppText variant="captionStrong" color={colors.teal}>
        {busy ? '…' : label}
      </AppText>
    </Pressable>
  );
}

function EditSheet({ repeat, busy, error, onSave, onClose }: { repeat: Repeat; busy: boolean; error: React.ReactNode; onSave: (body: RepeatPatch) => void; onClose: () => void }) {
  const { m } = useI18n();
  const [days, setDays] = useState(() => daysOf(repeat.daysOfWeek));
  const [until, setUntil] = useState(repeat.validUntil ?? null);
  const daysOfWeek = maskOf(days);
  const body: RepeatPatch = {
    ...(daysOfWeek !== repeat.daysOfWeek ? { daysOfWeek } : {}),
    ...(until !== (repeat.validUntil ?? null) ? { validUntil: until } : {}),
  };
  const unchanged = Object.keys(body).length === 0;
  return (
    <Sheet
      title={m.repeat.changeDays}
      onClose={onClose}
      footer={
        <>
          {error}
          <Button variant="secondary" label={m.repeat.save} loading={busy} disabled={days.length === 0 || unchanged} onPress={() => onSave(body)} />
          <Button variant="soft" label={m.repeat.keep} disabled={busy} onPress={onClose} />
        </>
      }>
      <Overline>{m.alerts.days}</Overline>
      <DayChips days={days} available={daysOf(repeat.scheduleDays | repeat.daysOfWeek)} onChange={setDays} />
      {days.length === 0 ? (
        <AppText variant="caption" color={colors.danger} accessibilityLiveRegion="polite">
          {m.alerts.daysMissing}
        </AppText>
      ) : null}
      <Overline>{m.repeat.until}</Overline>
      <UntilChoice until={until} min={todayInAddis()} max={repeat.scheduleValidUntil} onChange={setUntil} />
      {days.length > 0 && !unchanged ? <ReleaseNotes released={released(repeat.days, { daysOfWeek, validUntil: until })} /> : null}
    </Sheet>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  list: { gap: spacing.xs },
  head: { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: spacing.sm },
  headText: { flexGrow: 1, flexShrink: 1, flexBasis: 160 },
  terms: { flexDirection: 'row', alignItems: 'baseline', gap: spacing.md },
  action: { minWidth: 44, alignItems: 'flex-end', paddingVertical: spacing.sm },
  faded: { opacity: 0.5 },
});
