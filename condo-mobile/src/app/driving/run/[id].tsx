import { useEffect, useEffectEvent, useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';
import { useKeepAwake } from 'expo-keep-awake';
import { useLocalSearchParams } from 'expo-router';

import { ApiError } from '@/api/client';
import type { StoredAction } from '@/running/store';
import { ChatsButton, ChatsCard } from '@/components/contact/parts';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen, useLeave } from '@/components/driver/step-screen';
import { MapScreen } from '@/components/map/map-screen';
import { MapButton } from '@/components/riding/home-parts';
import { AtStop } from '@/components/running/at-stop';
import { Accepted, AllStops, NextStop, Waiting, WayThere } from '@/components/running/driving';
import { JoinRequestPanel, useRequests, type Decided } from '@/components/running/join-request';
import { useKeep } from '@/components/running/keep';
import { ManifestList } from '@/components/running/manifest';
import { LocationNotice, Problems, SyncNotice } from '@/components/running/parts';
import { useRunMap } from '@/components/running/run-map';
import { Summary } from '@/components/running/summary';
import { EmergencyButton, EmergencyTile, SosBanner } from '@/components/safety/parts';
import { DriverSeats, LoadFailed, Sheet } from '@/components/trips/parts';
import { AppText, Button, EmptyState, Icon } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime, isoDateInAddis } from '@/lib/format';
import { useRun, useTick } from '@/running/hooks';
import { allowLocation, record, runQueue } from '@/running/runs';
import { riderName } from '@/running/texts';
import { readyFrom, startFrom } from '@/running/timing';
import { missingAt, openPassengers, type RunView } from '@/running/view';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { usePull } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

const DECIDED_MS = 8_000;
/** Where the sheet begins, as a part of the screen (Figma D05 555, D06 362 of 844). */
const DRIVING_TOP = 0.62;
const STOP_TOP = 0.43;
const REQUEST_TOP = 0.2;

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
  const leave = useLeave();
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
        label: m.run.startTrip,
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
  const subtitle = interpolate(m.run.subtitle, { code: ride.route.code, time: `${dayText(isoDateInAddis(ride.departureAt), new Date(now), m, i18n)} ${formatTime(ride.departureAt, i18n)} · ${nameOf(ride.route, language)}` });

  const stop = phase === 'driving' ? next : phase === 'atStop' ? current : undefined;
  const { picture, metres } = useRunMap(view, stop);
  const seats = (
    <View style={styles.onBoard}>
      <Icon name="people" size={16} color={colors.gray} />
      <AppText variant="caption" color={colors.gray} style={styles.flex}>
        {interpolate(m.run.onBoard, { count: view.onBoard, total: ride.seatsTotal })}
      </AppText>
      <DriverSeats booked={view.onBoard} total={ride.seatsTotal} />
    </View>
  );
  const footer = main ? (
    <>
      {phase === 'driving' ? seats : null}
      {main.not ? (
        <AppText variant="caption" color={colors.amberDark}>
          {main.not}
        </AppText>
      ) : null}
      <Button variant="secondary" icon={phase === 'driving' ? 'tick' : 'route'} label={main.label} disabled={!!main.not} onPress={main.onPress} />
      {canEndHere ? <Button variant="ghost" label={m.run.endHere} onPress={() => setEnding(true)} /> : null}
    </>
  ) : undefined;

  const sheets = (
    <>
      {showList ? (
        <Sheet gray title={m.run.manifest} onClose={() => setShowList(false)} footer={<Button variant="soft" label={m.run.back} onPress={() => setShowList(false)} />}>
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
    </>
  );

  if (!stop) {
    return (
      <StepScreen title={m.run.manifest} subtitle={subtitle} aside={<ChatsButton rideId={ride.id} />} footer={footer} refreshControl={refreshControl}>
        <SosBanner rideId={ride.id} />
        <SyncNotice />
        {phase === 'over' ? <Over view={view} actions={actions} /> : <Problems view={view} actions={actions} />}
        {phase === 'ahead' ? (
          <>
            <ManifestList view={view} />
            <Notice icon="location" body={m.run.readyNote} />
          </>
        ) : null}
        {sheets}
      </StepScreen>
    );
  }

  const accepted = decided?.decision === 'accepted' ? <Accepted request={decided.request} /> : null;
  return (
    <>
      <KeepAwake />
      <MapScreen
        picture={picture}
        // A request is seen whole at once: its sheet is as high as it needs to be.
        sheetTop={request ? REQUEST_TOP : phase === 'driving' ? DRIVING_TOP : STOP_TOP}
        typed={phase === 'atStop'}
        banner={
          <View style={styles.over} pointerEvents="box-none">
            {phase === 'driving' ? <WayThere stop={stop} metres={metres} /> : null}
            {accepted}
            <View style={styles.back} pointerEvents="box-none">
              <MapButton icon="back" label={m.drive.back} onPress={leave} />
            </View>
          </View>
        }
        buttons={<EmergencyButton rideId={ride.id} />}
        footer={request ? undefined : footer}>
        <SosBanner rideId={ride.id} />
        {request ? (
          <JoinRequestPanel key={request.bookingId} view={view} request={request} more={requests.length - 1} now={now} onDecided={setDecided} />
        ) : (
          <>
            <SyncNotice />
            <Problems view={view} actions={actions} />
            {decided?.decision === 'gone' ? <Notice tone="warning" body={m.run.requestGone} /> : null}
            <LocationNotice rideId={ride.id} trouble />
            {phase === 'driving' ? (
              <>
                <NextStop view={view} stop={stop} metres={metres} now={now} />
                <Waiting view={view} stop={stop} now={now} />
                <AllStops view={view} />
              </>
            ) : (
              <AtStop view={view} stop={stop} now={now} />
            )}
            <Button variant="soft" icon="list" label={m.run.manifest} onPress={() => setShowList(true)} />
            <ChatsCard rideId={ride.id} />
            <LocationNotice rideId={ride.id} />
            <EmergencyTile rideId={ride.id} />
          </>
        )}
      </MapScreen>
      {sheets}
    </>
  );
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
  over: { gap: 10 },
  back: { flexDirection: 'row' },
  onBoard: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
});
