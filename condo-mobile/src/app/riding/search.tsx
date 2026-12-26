import { useState } from 'react';
import { Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { useUserId } from '@/api/bookings';
import type { WindowSemantics } from '@/api/booking-types';
import { DateSheet } from '@/components/driver/date-sheet';
import { StepScreen } from '@/components/driver/step-screen';
import { SeatsLine, StopMark } from '@/components/riding/parts';
import { PlacePicker } from '@/components/riding/place-picker';
import { Divider, RoundButton, TimeStepper } from '@/components/trips/parts';
import { TimeSheet } from '@/components/trips/time-sheet';
import { AppText, Card, Chip } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { addDays, stepTime, timeInAddis } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';
import { fromParam, toParam } from '@/riding/params';
import { MAX_DAYS_AHEAD, MAX_SEATS, problemOf, withRecent, type PlaceRef, type RideSearch } from '@/riding/search';
import { rideSearchStore } from '@/storage/ride-search';
import { colors, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useNow } from '@/trips/hooks';
import { fullDay, nameOf, timeText } from '@/trips/texts';

type Open = 'from' | 'to' | 'date' | 'time';
const STEP = 15;
const MORNING = '07:00';

/** P04 Where from, where to, when and for how many (Figma 16:2, 77:98). `search` fills it in. */
export default function Search() {
  const { search } = useLocalSearchParams<{ search?: string }>();
  const dev = useDevParams();
  return <SearchForm key={`${search ?? ''}${dev.link ?? ''}`} initial={search} />;
}

function SearchForm({ initial }: { initial?: string }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const userId = useUserId();
  const dev = useDevParams();
  const { q } = useLocalSearchParams<{ q?: string }>();
  const [search, setSearch] = useState(() => fromParam(initial, new Date()));
  const [open, setOpen] = useState<Open | null>((dev.open as Open | undefined) ?? null);
  const [recents] = useState(() => (userId ? rideSearchStore.recents(userId) : []));

  const change = (patch: Partial<RideSearch>) => {
    setSearch((current) => ({ ...current, ...patch }));
    setOpen(null);
  };
  // Another day or time starts from one day again, whatever an earlier search was widened to.
  const changeWhen = (patch: Partial<RideSearch>) => change({ days: 1, until: undefined, ...patch });

  const today = isoDateInAddis(now);
  const tomorrow = addDays(today, 1);
  const problem = problemOf(search, now);
  const semantics: { value: WindowSemantics | null; label: string }[] = [
    { value: null, label: m.riding.anyTime },
    { value: 'LEAVE_AFTER', label: m.riding.leaveAfter },
    { value: 'AROUND', label: m.riding.around },
    { value: 'ARRIVE_BY', label: m.riding.arriveBy },
  ];
  const defaultTime = search.date === today ? stepTime(timeInAddis(now), 30, 1) : MORNING;

  const places = new Map<string, PlaceRef>();
  for (const trip of recents) for (const place of [trip.from, trip.to]) places.set(place.id, place);

  const submit = () => {
    if (problem || !search.from || !search.to) return;
    if (userId) rideSearchStore.setRecents(userId, withRecent(recents, search.from, search.to));
    router.push({ pathname: '/riding/results', params: { search: toParam(search) } });
  };

  const field = (which: 'from' | 'to', label: string, empty: string) => {
    const place = search[which];
    return (
      <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityValue={{ text: place ? nameOf(place, language) : empty }} onPress={() => setOpen(which)} style={styles.place}>
        <StopMark end={which === 'to'} />
        <View style={styles.flex}>
          <AppText variant="caption" color={colors.gray}>
            {label}
          </AppText>
          <AppText variant="bodyStrong" color={place ? colors.dark : colors.gray}>
            {place ? nameOf(place, language) : empty}
          </AppText>
        </View>
      </Pressable>
    );
  };

  return (
    <StepScreen title={m.riding.searchTitle} action={{ label: m.riding.search, onPress: submit, disabled: problem !== null }}>
      <Card style={styles.places}>
        <View style={styles.flex}>
          {field('from', m.riding.getOn, m.riding.chooseFrom)}
          <Divider />
          {field('to', m.riding.getOff, m.riding.chooseTo)}
        </View>
        <RoundButton icon="swap" label={m.riding.swap} disabled={!search.from && !search.to} onPress={() => change({ from: search.to, to: search.from })} />
      </Card>
      {problem === 'same' ? (
        <AppText variant="caption" color={colors.danger} accessibilityLiveRegion="polite">
          {m.riding.samePlace}
        </AppText>
      ) : null}

      <View style={styles.group}>
        <AppText variant="heading">{m.riding.when}</AppText>
        <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.bleed} contentContainerStyle={styles.chips} accessibilityRole="radiogroup">
          <Chip label={m.trips.today} selected={search.date === today} onPress={() => changeWhen({ date: today })} />
          <Chip label={m.trips.tomorrow} selected={search.date === tomorrow} onPress={() => changeWhen({ date: tomorrow })} />
          <Chip label={search.date > tomorrow ? fullDay(search.date, i18n) : m.riding.anotherDay} selected={search.date > tomorrow} onPress={() => setOpen('date')} />
        </ScrollView>
        <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.bleed} contentContainerStyle={styles.chips} accessibilityRole="radiogroup">
          {semantics.map(({ value, label }) => (
            <Chip
              key={label}
              label={label}
              selected={value === null ? search.time === null : search.time !== null && search.semantics === value}
              onPress={() => changeWhen(value === null ? { time: null } : { semantics: value, time: search.time ?? defaultTime })}
            />
          ))}
        </ScrollView>
        {search.time ? (
          <Card style={styles.time}>
            <TimeStepper
              label={m.riding.time}
              value={timeText(search.time, i18n)}
              onEarlier={() => changeWhen({ time: stepTime(search.time ?? defaultTime, STEP, -1) })}
              onLater={() => changeWhen({ time: stepTime(search.time ?? defaultTime, STEP, 1) })}
              onOpen={() => setOpen('time')}
            />
            <AppText variant="caption" color={problem === 'past' ? colors.danger : colors.gray} align="center" accessibilityLiveRegion="polite">
              {problem === 'past' ? m.trips.timePassed : m.trips.addisTime}
            </AppText>
          </Card>
        ) : null}
      </View>

      <Card style={styles.seats}>
        <View style={styles.flex}>
          <AppText variant="bodyStrong">{m.riding.seats}</AppText>
          <AppText variant="caption" color={colors.gray}>
            {m.riding.seatsHelp}
          </AppText>
        </View>
        <RoundButton icon="minus" label={m.trips.fewer} disabled={search.seats <= 1} onPress={() => change({ seats: search.seats - 1 })} />
        <SeatsLine seats={search.seats} />
        <RoundButton icon="plus" label={m.trips.moreSeats} disabled={search.seats >= MAX_SEATS} onPress={() => change({ seats: search.seats + 1 })} />
      </Card>

      {open === 'from' || open === 'to' ? (
        <PlacePicker
          title={open === 'from' ? m.riding.chooseFrom : m.riding.chooseTo}
          suggestions={[...places.values()]}
          initialText={__DEV__ ? q : undefined}
          onSelect={({ id, nameEn, nameAm }) => change({ [open]: { id, nameEn, nameAm } })}
          onClose={() => setOpen(null)}
        />
      ) : null}
      {open === 'date' ? (
        <DateSheet title={m.riding.when} value={search.date} min={today} max={addDays(today, MAX_DAYS_AHEAD)} onSelect={(date) => changeWhen({ date })} onClose={() => setOpen(null)} />
      ) : null}
      {open === 'time' ? <TimeSheet title={m.riding.time} value={search.time ?? defaultTime} onSelect={(time) => changeWhen({ time })} onClose={() => setOpen(null)} /> : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  places: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingVertical: spacing.sm },
  place: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget + spacing.md },
  group: { gap: spacing.md },
  bleed: { marginHorizontal: -spacing.xl, flexGrow: 0 },
  chips: { gap: spacing.sm, paddingHorizontal: spacing.xl },
  time: { gap: spacing.sm, padding: spacing.md },
  seats: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
});
