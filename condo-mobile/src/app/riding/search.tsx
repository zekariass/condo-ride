import { useRef, useState, type ComponentRef } from 'react';
import { Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { useUserId } from '@/api/bookings';
import type { WindowSemantics } from '@/api/booking-types';
import { useRoutes } from '@/api/rides';
import { DateSheet } from '@/components/driver/date-sheet';
import { StepScreen } from '@/components/driver/step-screen';
import { SeatsLine, StopMark } from '@/components/riding/parts';
import { PlacePicker } from '@/components/riding/place-picker';
import { Divider, RoundButton, Toggle } from '@/components/trips/parts';
import { TimeSheet } from '@/components/trips/time-sheet';
import { AppText, Button, Card, Chip, Icon, Segments } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { addDays, stepTime, timeInAddis } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';
import { useMyPlace } from '@/map/my-place';
import { halfHours, matching, nearestStop, running } from '@/riding/matching';
import { fromParam, toParam } from '@/riding/params';
import { MAX_DAYS_AHEAD, MAX_SEATS, problemOf, withRecent, type PlaceRef, type RideSearch } from '@/riding/search';
import { rideSearchStore } from '@/storage/ride-search';
import { colors, radius, shadow, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useNow } from '@/trips/hooks';
import { fullDay, nameOf, timeText } from '@/trips/texts';

type Open = 'from' | 'to' | 'date' | 'time';
const MOST_ROUTES = 4;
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
  // Until they choose one, the pickup is where they are.
  const routes = running(useRoutes().data);
  const near = nearestStop(routes, useMyPlace().me);
  const guessed = !search.from && near !== null && near.id !== search.to?.id;
  const shown: RideSearch = guessed ? { ...search, from: near } : search;
  const matches = shown.from || shown.to ? matching(routes, shown.from, shown.to).slice(0, MOST_ROUTES) : [];

  const problem = problemOf(shown, now);
  const semantics: { value: WindowSemantics; label: string }[] = [
    { value: 'LEAVE_AFTER', label: m.riding.leaveAfter },
    { value: 'AROUND', label: m.riding.around },
    { value: 'ARRIVE_BY', label: m.riding.arriveBy },
  ];
  const defaultTime = search.date === today ? stepTime(timeInAddis(now), 30, 1) : MORNING;
  const times = halfHours(search.date === today ? timeInAddis(now) : null);
  const otherTime = search.time !== null && !times.includes(search.time);

  const places = new Map<string, PlaceRef>();
  for (const trip of recents) for (const place of [trip.from, trip.to]) places.set(place.id, place);

  const submit = (from = shown.from, to = shown.to) => {
    const wanted = { ...shown, from, to };
    if (!from || !to || problemOf(wanted, now)) return;
    if (userId) rideSearchStore.setRecents(userId, withRecent(recents, from, to));
    router.push({ pathname: '/riding/results', params: { search: toParam(wanted) } });
  };

  // The chosen time is in sight, wherever it is in the row.
  const row = useRef<ComponentRef<typeof ScrollView>>(null);
  const seen = useRef<string | null>(null);
  const show = (time: string, x: number) => {
    if (seen.current === time) return;
    seen.current = time;
    row.current?.scrollTo({ x: Math.max(0, x - 120), animated: false });
  };

  const field = (which: 'from' | 'to', label: string, empty: string) => {
    const place = shown[which];
    return (
      <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityValue={{ text: place ? nameOf(place, language) : empty }} onPress={() => setOpen(which)} style={({ pressed }) => [styles.place, pressed && styles.pressed]}>
        <AppText variant="small" color={place ? colors.gray : colors.teal}>
          {label}
        </AppText>
        <AppText variant="name" color={place ? colors.dark : colors.gray} numberOfLines={1}>
          {place ? nameOf(place, language) : empty}
        </AppText>
      </Pressable>
    );
  };

  return (
    <StepScreen white title={m.riding.searchTitle} footer={<Button variant="secondary" icon="search" label={m.riding.search} disabled={problem !== null} onPress={() => submit()} />}>
      <Card outlined style={styles.places}>
        <View style={styles.rail}>
          <StopMark />
          <View style={styles.dots}>
            {[0, 1, 2, 3, 4, 5].map((dot) => (
              <View key={dot} style={styles.dot} />
            ))}
          </View>
          <StopMark end />
        </View>
        <View style={styles.flex}>
          {field('from', guessed ? m.riding.nearYou : m.riding.pickup, m.riding.chooseFrom)}
          <Divider />
          {field('to', m.riding.dropoff, m.riding.chooseTo)}
        </View>
        <RoundButton gray icon="swap" label={m.riding.swap} disabled={!shown.from && !shown.to} onPress={() => change({ from: shown.to, to: shown.from })} />
      </Card>
      {problem === 'same' ? (
        <AppText variant="caption" color={colors.danger} accessibilityLiveRegion="polite">
          {m.riding.samePlace}
        </AppText>
      ) : null}

      <View style={styles.group}>
        <AppText variant="subhead" accessibilityRole="header">
          {m.riding.when}
        </AppText>
        <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.bleed} contentContainerStyle={styles.chips} accessibilityRole="radiogroup">
          <Chip icon="calendar" label={m.trips.today} selected={search.date === today} onPress={() => changeWhen({ date: today })} />
          <Chip label={m.trips.tomorrow} selected={search.date === tomorrow} onPress={() => changeWhen({ date: tomorrow })} />
          <Chip label={search.date > tomorrow ? fullDay(search.date, i18n) : m.riding.anotherDay} selected={search.date > tomorrow} onPress={() => setOpen('date')} />
        </ScrollView>
        <ScrollView ref={row} horizontal showsHorizontalScrollIndicator={false} style={styles.bleed} contentContainerStyle={styles.chips} accessibilityRole="radiogroup">
          <Chip label={m.riding.anyTime} selected={search.time === null} onPress={() => changeWhen({ time: null })} />
          {times.map((time) => (
            <View key={time} onLayout={time === search.time ? ({ nativeEvent }) => show(time, nativeEvent.layout.x) : undefined}>
              <Chip label={timeText(time, i18n)} selected={search.time === time} onPress={() => changeWhen({ time })} />
            </View>
          ))}
          <View key="other" onLayout={otherTime ? ({ nativeEvent }) => show('other', nativeEvent.layout.x) : undefined}>
            <Chip icon="clock" label={otherTime && search.time ? timeText(search.time, i18n) : m.riding.otherTime} selected={otherTime} onPress={() => setOpen('time')} />
          </View>
        </ScrollView>
        {search.time ? <Segments value={search.semantics} options={semantics} onChange={(value) => changeWhen({ semantics: value })} /> : null}
        <AppText variant="small" color={problem === 'past' ? colors.danger : colors.gray} accessibilityLiveRegion="polite">
          {problem === 'past' ? m.trips.timePassed : interpolate(m.riding.ahead, { days: MAX_DAYS_AHEAD })}
        </AppText>
      </View>

      <Card outlined style={styles.options}>
        <View style={styles.option}>
          <View style={styles.flex}>
            <AppText variant="bodyStrong">{m.riding.seats}</AppText>
            <AppText variant="small" color={colors.gray}>
              {m.riding.seatsHelp}
            </AppText>
          </View>
          <RoundButton gray={search.seats <= 1} icon="minus" label={m.trips.fewer} disabled={search.seats <= 1} onPress={() => change({ seats: search.seats - 1 })} />
          <SeatsLine seats={search.seats} />
          <RoundButton icon="plus" label={m.trips.moreSeats} disabled={search.seats >= MAX_SEATS} onPress={() => change({ seats: search.seats + 1 })} />
        </View>
        <Divider />
        <View style={styles.option}>
          <View style={styles.repeat}>
            <Icon name="repeat" size={16} color={colors.amberDark} />
          </View>
          <View style={styles.flex}>
            <AppText variant="bodyStrong">{m.riding.weekdays}</AppText>
            <AppText variant="small" color={colors.gray}>
              {m.riding.weekdaysHelp}
            </AppText>
          </View>
          <Toggle label={m.riding.weekdays} hint={m.riding.weekdaysHelp} value={!!search.weekdays} onChange={(weekdays) => change({ weekdays })} />
        </View>
      </Card>

      {matches.length > 0 ? (
        <View>
          <AppText variant="subhead" accessibilityRole="header">
            {m.riding.routesMatch}
          </AppText>
          {matches.map(({ route, from, to, minutes, stops }) => (
            <Pressable
              key={route.id}
              accessibilityRole="button"
              onPress={() => (shown.from && shown.to ? submit(from, to) : change({ from, to }))}
              style={({ pressed }) => [styles.route, pressed && styles.pressed]}>
              <View style={styles.tile}>
                <Icon name="route" size={20} color={colors.teal} />
              </View>
              <View style={styles.flex}>
                <AppText variant="bodyStrong" numberOfLines={1}>
                  {nameOf(route, language)}
                </AppText>
                <AppText variant="small" color={colors.gray} numberOfLines={1}>
                  {interpolate(m.riding.routeLine, { code: route.code, minutes: interpolate(m.trips.minutes, { count: minutes }), stops: interpolate(m.trips.stopCount, { count: stops }) })}
                </AppText>
              </View>
              <Icon name="chevronRight" size={16} color={colors.gray} />
            </Pressable>
          ))}
        </View>
      ) : null}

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
  pressed: { opacity: 0.6 },
  places: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingVertical: spacing.sm, ...shadow.card },
  place: { minHeight: touchTarget + spacing.sm, justifyContent: 'center' },
  rail: { alignItems: 'center', gap: 5 },
  dots: { height: 26, justifyContent: 'space-between' },
  dot: { width: 2, height: 2, borderRadius: 1, backgroundColor: colors.dots },
  group: { gap: spacing.md, marginTop: spacing.md },
  bleed: { marginHorizontal: -spacing.xl, flexGrow: 0 },
  chips: { gap: spacing.sm, paddingHorizontal: spacing.xl },
  options: { paddingVertical: 14, gap: 14, marginVertical: spacing.sm },
  option: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  repeat: { width: 34, height: 34, borderRadius: 17, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.amberLight },
  route: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 64 },
  tile: { width: 40, height: 40, borderRadius: radius.md, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.tealBg },
});
