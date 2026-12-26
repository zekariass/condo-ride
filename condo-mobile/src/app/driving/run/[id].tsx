import { useEffect, useEffectEvent, useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';
import { useKeepAwake } from 'expo-keep-awake';
import { useLocalSearchParams } from 'expo-router';

import { ApiError } from '@/api/client';
import type { StoredAction } from '@/running/store';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { AtStop } from '@/components/running/at-stop';
import { Driving, NextStop } from '@/components/running/driving';
import { JoinRequestPanel, useRequests, type Decided } from '@/components/running/join-request';
import { ManifestList } from '@/components/running/manifest';
import { LocationNotice, Problems, SyncNotice, useKeep } from '@/components/running/parts';
import { Summary } from '@/components/running/summary';
import { EmergencyTile, SosBanner } from '@/components/safety/parts';
import { DriverSeats, LoadFailed, Sheet } from '@/components/trips/parts';
import { AppText, Button, EmptyState } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { useRun, useTick } from '@/running/hooks';
import { allowLocation, record, runQueue } from '@/running/runs';
import { riderName } from '@/running/texts';
import { readyFrom, startFrom } from '@/running/timing';
import { missingAt, openPassengers, type RunView } from '@/running/view';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { usePull } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

const DECIDED_MS = 8_000;

/** D04, D05, D05a, D06 and the summary: one screen that follows the trip from the first look at the riders to the end. */
export default function RunScreen() {
  const { m } = useI18n();
  const { id } = useLocalSearchParams<{ id: string }>();
  const dev = useDevParams();
  const { view, actions, completion, query } = useRun(id);
  const pull = usePull(query.refetch);
  if (view?.phase === 'finished' || (!view && completion)) return <Summary view={view} actions={actions} completion={completion} />;
  if (view) return <Run key={`${id}${dev.link ?? ''}`} view={view} actions={actions} refreshControl={<RefreshControl {...pull} />} />;
  const missing = query.error instanceof ApiError && query.error.problem.status === 404;
  return (
    <StepScreen title={m.run.manifest}>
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

/** The phone's screen stays on: position is only shared while the app is open. */
function KeepAwake(): null {
  useKeepAwake();
  return null;
}

interface Action {
  label: string;
  onPress: () => void;
  /** Why it cannot be done yet. */
  not?: string | null;
}

function Run({ view, actions, refreshControl }: {
  view: RunView;
  actions: StoredAction[];
  refreshControl: React.ComponentProps<typeof StepScreen>['refreshControl'];
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const dev = useDevParams();
  const keep = useKeep();
  const now = useTick();
  const { ride, phase, current, next } = view;
  const [showList, setShowList] = useState(dev.open === 'list');
  const [ending, setEnding] = useState(dev.open === 'complete');
  const [decided, setDecided] = useState<Decided | null>(null);
  useEffect(() => {
    if (!decided) return;
    const timer = setTimeout(() => setDecided(null), DECIDED_MS);
    return () => clearTimeout(timer);
  }, [decided]);

  // The request on the screen stays until it is answered or over, even if one with an earlier pickup arrives:
  // it must not change under the driver's finger.
  const requests = useRequests(view, now);
  const [shownId, setShownId] = useState<string | null>(null);
  const request = requests.find((item) => item.bookingId === shownId) ?? requests[0];
  if ((request?.bookingId ?? null) !== shownId) setShownId(request?.bookingId ?? null);

  const running = view.status === 'READY_TO_DEPART' || view.status === 'IN_PROGRESS';
  const stillOn = view.passengers.filter((p) => p.status === 'BOARDED');
  const complete = () =>
    keep(() => {
      setEnding(false);
      runQueue.command(ride.id, 'COMPLETE');
    });

  const main = ((): Action | null => {
    const time = (at: number) => formatTime(new Date(at), i18n);
    if (phase === 'ahead') {
      const from = readyFrom(ride);
      return {
        label: m.run.ready,
        not: now < from ? interpolate(m.run.readyFrom, { time: time(from) }) : null,
        onPress: () =>
          keep(() => {
            runQueue.command(ride.id, 'READY');
            void allowLocation(ride.id);
          }),
      };
    }
    if (phase === 'driving' && next) {
      return {
        label: interpolate(m.run.arrived, { stop: nameOf(next, language) }),
        onPress: () => keep(() => record(ride.id, { type: 'ARRIVED_AT_STOP', stopSeq: next.seq })),
      };
    }
    if (phase !== 'atStop' || !current) return null;
    if (current.seq === view.last.seq) {
      return {
        label: m.run.complete,
        not: openPassengers(view).length > 0 ? m.run.completeOpen : null,
        onPress: () => (stillOn.length > 0 ? setEnding(true) : complete()),
      };
    }
    const starts = view.status === 'READY_TO_DEPART' && current.seq === view.first.seq;
    const from = startFrom(ride);
    return {
      label: m.run.departNow,
      not: missingAt(view, current.seq).length > 0 ? m.run.departOpen : starts && now < from ? interpolate(m.run.departFrom, { time: time(from) }) : null,
      onPress: () =>
        keep(() => (starts ? runQueue.command(ride.id, 'START') : record(ride.id, { type: 'DEPARTED_STOP', stopSeq: current.seq }))),
    };
  })();

  const press = useEffectEvent(() => main && !main.not && main.onPress());
  useEffect(() => {
    if (__DEV__ && dev.press === 'main') press();
  }, [dev.press]);

  // Everybody got off before the last stop, and nobody waits further on.
  const canEndHere = view.status === 'IN_PROGRESS' && phase === 'driving' && view.expected === 0 && openPassengers(view).length === 0;
  const subtitle = interpolate(m.run.subtitle, { code: ride.route.code, time: `${formatTime(ride.departureAt, i18n)} · ${nameOf(ride.route, language)}` });

  const footer = request ? (
    <JoinRequestPanel
      key={request.bookingId}
      view={view}
      request={request}
      more={requests.length - 1}
      now={now}
      onDecided={setDecided}
    />
  ) : main ? (
    <>
      {phase === 'ahead' ? null : (
        <View style={styles.onBoard}>
          <AppText variant="caption" color={colors.gray} style={styles.flex}>
            {interpolate(m.run.onBoard, { count: view.onBoard, total: ride.seatsTotal })}
          </AppText>
          <DriverSeats booked={view.onBoard} total={ride.seatsTotal} />
        </View>
      )}
      {main.not ? (
        <AppText variant="caption" color={colors.amberDark}>
          {main.not}
        </AppText>
      ) : null}
      <Button variant="secondary" icon={phase === 'driving' ? 'tick' : 'route'} label={main.label} disabled={!!main.not} onPress={main.onPress} />
      {canEndHere ? <Button variant="ghost" label={m.run.endHere} onPress={() => setEnding(true)} /> : null}
    </>
  ) : undefined;

  return (
    <StepScreen title={phase === 'ahead' ? m.run.manifest : phase === 'driving' ? m.trips.statusInProgress : m.trips.trip} subtitle={subtitle} footer={footer} refreshControl={refreshControl}>
      {running ? <KeepAwake /> : null}
      <SosBanner rideId={ride.id} />
      <SyncNotice />
      {phase === 'over' ? null : <Problems view={view} actions={actions} />}
      {decided ? <DecidedNotice {...decided} /> : null}
      {phase === 'over' ? <Over view={view} actions={actions} /> : null}
      {phase === 'driving' && next ? view.status === 'READY_TO_DEPART' ? <NextStop view={view} stop={next} now={now} /> : <Driving view={view} stop={next} now={now} /> : null}
      {phase === 'atStop' && current ? <AtStop view={view} stop={current} now={now} /> : null}
      {phase === 'ahead' || (phase === 'driving' && view.status === 'READY_TO_DEPART') ? <ManifestList view={view} /> : null}
      {phase === 'ahead' ? <Notice icon="location" body={m.run.readyNote} /> : null}
      {running ? <LocationNotice rideId={ride.id} /> : null}
      {view.status === 'IN_PROGRESS' || phase === 'atStop' ? <Button variant="ghost" icon="people" label={m.run.manifest} onPress={() => setShowList(true)} /> : null}
      {running ? <EmergencyTile rideId={ride.id} /> : null}

      {showList ? (
        <Sheet title={m.run.manifest} onClose={() => setShowList(false)} footer={<Button variant="soft" label={m.run.back} onPress={() => setShowList(false)} />}>
          <ManifestList view={view} />
        </Sheet>
      ) : null}
      {ending ? (
        <Sheet
          title={stillOn.length > 0 ? m.run.completeTitle : m.run.endHereTitle}
          onClose={() => setEnding(false)}
          footer={
            <>
              <Button variant="secondary" label={m.run.complete} onPress={complete} />
              <Button variant="soft" label={m.run.back} onPress={() => setEnding(false)} />
            </>
          }>
          <AppText variant="body">
            {stillOn.length > 0 ? interpolate(m.run.completeBody, { names: stillOn.map((p) => riderName(p, m)).join(', ') }) : m.run.endHereBody}
          </AppText>
        </Sheet>
      ) : null}
    </StepScreen>
  );
}

function DecidedNotice({ decision, request }: Decided) {
  const { m, language } = useI18n();
  if (decision === 'accepted') {
    return (
      <Notice
        tone="success"
        title={interpolate(m.run.acceptedTitle, { amount: formatMoney(request.payable, language) })}
        body={interpolate(m.run.acceptedBody, { name: riderName(request, m), stop: nameOf(request.pickup, language) })}
      />
    );
  }
  return decision === 'gone' ? <Notice tone="warning" body={m.run.requestGone} /> : null;
}

/** Cancelled, or closed because nobody started it. Actions that were still waiting can never count. */
function Over({ view, actions }: { view: RunView; actions: StoredAction[] }) {
  const { m } = useI18n();
  const keep = useKeep();
  return (
    <>
      <EmptyState icon="calendar" title={m.run.overTitle} body={m.run.overBody} />
      {actions.some((action) => action.state !== 'sent') ? (
        <>
          <Notice tone="warning" body={m.run.overUnsent} />
          <Button variant="soft" label={m.run.overForget} onPress={() => keep(() => runQueue.giveUp(view.ride.id))} />
        </>
      ) : null}
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  onBoard: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
});
