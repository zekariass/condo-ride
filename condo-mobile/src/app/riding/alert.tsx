import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import type { SavedRoute } from '@/api/alert-types';
import { alertApi, createAlert, removeAlert, updateAlert, useAlert } from '@/api/alerts';
import { useUserId } from '@/api/bookings';
import { ApiError } from '@/api/client';
import { alertProblem, bodyOf, draftFromAlert, draftFromSearch, newDraft, withStart, type AlertDraft } from '@/alerts/draft';
import { AlertGone } from '@/components/alerts/gone';
import { Loading } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { SeatsLine, StopMark } from '@/components/riding/parts';
import { PlacePicker } from '@/components/riding/place-picker';
import { LoadFailed, Overline, RoundButton, Sheet } from '@/components/trips/parts';
import { DayChips } from '@/components/trips/publish-cards';
import { TimeSheet } from '@/components/trips/time-sheet';
import { AppText, Button, Card } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { useI18n } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { push } from '@/push/push';
import { fromParam } from '@/riding/params';
import { MAX_SEATS, type PlaceRef } from '@/riding/search';
import { rideSearchStore } from '@/storage/ride-search';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { outcomeUnknown } from '@/trips/submit';
import { nameOf, timeText } from '@/trips/texts';

type Open = 'from' | 'to' | 'start' | 'end' | 'delete';

/** P14b New alert, filled in from `search` when there is one, or the alert `id` to change (Figma 87:165). */
export default function AlertScreen() {
  const { id, search } = useLocalSearchParams<{ id?: string; search?: string }>();
  const { m } = useI18n();
  const dev = useDevParams();
  const query = useAlert(id);
  const key = `${id ?? ''}${search ?? ''}${dev.link ?? ''}`;
  if (!id) return <AlertForm key={key} initial={() => (search ? draftFromSearch(fromParam(search, new Date())) : newDraft())} />;
  if (query.data) return <AlertForm key={key} alert={query.data} initial={() => draftFromAlert(query.data)} />;
  if (query.error instanceof ApiError && query.error.code === 'NOT_FOUND') return <AlertGone />;
  return (
    <StepScreen title={m.alerts.edit}>
      {query.isError ? <LoadFailed title={m.alerts.loadFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} /> : <Loading />}
    </StepScreen>
  );
}

function refusalText(error: unknown, m: Messages): string {
  if (outcomeUnknown(error)) return m.alerts.unknown;
  if (!(error instanceof ApiError)) return driverErrorMessage(error, m);
  if (error.code === 'PRECONDITION_FAILED') return m.alerts.changedElsewhere;
  // Such as one of these already, or too many of them: the server says which.
  const fields = (error.problem.errors ?? []).map(({ message }) => message).join(' ');
  return fields || error.problem.detail || driverErrorMessage(error, m);
}

function AlertForm({ alert, initial }: { alert?: SavedRoute; initial: () => AlertDraft }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const userId = useUserId();
  const dev = useDevParams();
  const [draft, setDraft] = useState(initial);
  // As it was opened: a change made elsewhere meanwhile is noticed when this one is saved.
  const [base, setBase] = useState(alert);
  const [open, setOpen] = useState<Open | null>((dev.open as Open | undefined) ?? null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [unsure, setUnsure] = useState(false);
  const [recents] = useState(() => (userId ? rideSearchStore.recents(userId) : []));

  const change = (patch: Partial<AlertDraft>) => {
    setDraft((current) => ({ ...current, ...patch }));
    setOpen(null);
    setError(null);
  };
  const problem = alertProblem(draft);
  const leave = () => router.dismissTo('/alerts');

  const save = async () => {
    const body = bodyOf(draft);
    if (!body || busy) return;
    setBusy(true);
    setError(null);
    try {
      if (base) await updateAlert(base, body);
      else await createAlert(body, unsure);
      leave();
      // They have just asked to be told: the moment to let the phone ask whether we may.
      if (!base) void push.offer();
    } catch (refused) {
      setBusy(false);
      setError(refused);
      setUnsure(outcomeUnknown(refused));
      if (base && refused instanceof ApiError && refused.code === 'PRECONDITION_FAILED') {
        setBase(await alertApi.one(base.id).catch(() => base));
      }
    }
  };

  if (error instanceof ApiError && error.code === 'NOT_FOUND') return <AlertGone />;

  const places = new Map<string, PlaceRef>();
  for (const trip of recents) for (const place of [trip.from, trip.to]) places.set(place.id, place);

  const place = (which: 'from' | 'to', label: string, empty: string) => {
    const chosen = draft[which];
    return (
      <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityValue={{ text: chosen ? nameOf(chosen, language) : empty }} onPress={() => setOpen(which)} style={styles.place}>
        <StopMark end={which === 'to'} />
        <AppText variant="bodyStrong" color={chosen ? colors.dark : colors.gray} style={styles.flex}>
          {chosen ? nameOf(chosen, language) : empty}
        </AppText>
        <AppText variant="captionStrong" color={colors.teal}>
          {chosen ? m.trips.change : m.trips.choose}
        </AppText>
      </Pressable>
    );
  };
  const time = (which: 'start' | 'end', label: string) => (
    <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityValue={{ text: timeText(draft[which], i18n) }} onPress={() => setOpen(which)} style={styles.time}>
      <AppText variant="caption" color={colors.gray}>
        {label}
      </AppText>
      <AppText variant="heading" numberOfLines={1} adjustsFontSizeToFit>
        {timeText(draft[which], i18n)}
      </AppText>
    </Pressable>
  );
  const wrong = (text: string) => (
    <AppText variant="caption" color={colors.danger} accessibilityLiveRegion="polite">
      {text}
    </AppText>
  );

  return (
    <StepScreen
      title={alert ? m.alerts.edit : m.alerts.create}
      error={error ? refusalText(error, m) : null}
      action={{ label: m.alerts.save, onPress: () => void save(), disabled: problem !== null, loading: busy }}>
      <Card style={styles.card}>
        <Overline>{m.alerts.way}</Overline>
        <View>
          {place('from', m.riding.getOn, m.riding.chooseFrom)}
          {place('to', m.riding.getOff, m.riding.chooseTo)}
        </View>
        {problem === 'same' ? wrong(m.riding.samePlace) : null}
      </Card>
      <Card style={styles.card}>
        <Overline>{m.alerts.days}</Overline>
        <DayChips days={draft.days} onChange={(days) => change({ days })} />
        {problem === 'days' ? wrong(m.alerts.daysMissing) : null}
      </Card>
      <Card style={styles.card}>
        <Overline>{m.alerts.window}</Overline>
        <View style={styles.times}>
          {time('start', m.alerts.from)}
          {time('end', m.alerts.to)}
        </View>
        {problem === 'window' ? wrong(m.alerts.windowInvalid) : null}
      </Card>
      <Card style={styles.seats}>
        <AppText variant="bodyStrong" style={styles.flex}>
          {m.riding.seats}
        </AppText>
        <RoundButton icon="minus" label={m.trips.fewer} disabled={draft.seats <= 1} onPress={() => change({ seats: draft.seats - 1 })} />
        <SeatsLine seats={draft.seats} />
        <RoundButton icon="plus" label={m.trips.moreSeats} disabled={draft.seats >= MAX_SEATS} onPress={() => change({ seats: draft.seats + 1 })} />
      </Card>
      <AppText variant="caption" color={colors.gray}>
        {m.alerts.note}
      </AppText>
      {alert ? <Button variant="dangerOutline" label={m.alerts.remove} disabled={busy} onPress={() => setOpen('delete')} /> : null}

      {open === 'from' || open === 'to' ? (
        <PlacePicker
          title={open === 'from' ? m.riding.chooseFrom : m.riding.chooseTo}
          suggestions={[...places.values()]}
          onSelect={({ id, nameEn, nameAm }) => change({ [open]: { id, nameEn, nameAm } })}
          onClose={() => setOpen(null)}
        />
      ) : null}
      {open === 'start' ? <TimeSheet title={`${m.alerts.window} · ${m.alerts.from}`} value={draft.start} onSelect={(start) => change(withStart(draft, start))} onClose={() => setOpen(null)} /> : null}
      {open === 'end' ? <TimeSheet title={`${m.alerts.window} · ${m.alerts.to}`} value={draft.end} onSelect={(end) => change({ end })} onClose={() => setOpen(null)} /> : null}
      {open === 'delete' && alert ? <DeleteSheet id={alert.id} onDeleted={leave} onClose={() => setOpen(null)} /> : null}
    </StepScreen>
  );
}

function DeleteSheet({ id, onDeleted, onClose }: { id: string; onDeleted: () => void; onClose: () => void }) {
  const { m } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const remove = async () => {
    setBusy(true);
    setFailed(false);
    try {
      await removeAlert(id);
      onDeleted();
    } catch {
      setFailed(true);
      setBusy(false);
    }
  };
  return (
    <Sheet
      title={m.alerts.removeTitle}
      onClose={onClose}
      footer={
        <>
          <Button variant="danger" label={m.alerts.remove} loading={busy} onPress={() => void remove()} />
          <Button variant="soft" label={m.alerts.keep} disabled={busy} onPress={onClose} />
        </>
      }>
      <AppText variant="body">{m.alerts.removeBody}</AppText>
      {failed ? (
        <AppText variant="caption" color={colors.danger} accessibilityRole="alert">
          {m.alerts.removeFailed}
        </AppText>
      ) : null}
    </Sheet>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.sm },
  place: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget - 4 },
  times: { flexDirection: 'row', gap: spacing.md },
  time: { flex: 1, gap: spacing.xxs, paddingHorizontal: spacing.md, paddingVertical: spacing.sm, minHeight: touchTarget, borderRadius: radius.md, backgroundColor: colors.bg },
  seats: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
});
