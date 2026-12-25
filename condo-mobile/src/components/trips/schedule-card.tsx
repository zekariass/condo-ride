import type { ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';

import type { Schedule } from '@/api/ride-types';
import { Notice } from '@/components/driver/parts';
import { AppText, Card, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { isoDateInAddis } from '@/lib/format';
import { colors, spacing } from '@/theme/tokens';
import { daysText, fullDay, nameOf, scheduleStatus, skipReasonText, timeText } from '@/trips/texts';

/** One repeating trip (Figma 72:3187): when, where, whether it is running, and why a day was left out. */
export function ScheduleCard({ schedule, children }: { schedule: Schedule; children?: ReactNode }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const status = scheduleStatus(schedule.status, m);
  const next = schedule.nextRides[0];
  const facts = [
    schedule.route.code,
    interpolate(m.trips.seatCount, { count: schedule.seatsOffered }),
    next && schedule.status === 'ACTIVE' ? interpolate(m.trips.next, { day: fullDay(isoDateInAddis(next.departureAt), i18n) }) : null,
    schedule.validUntil ? interpolate(m.trips.until, { day: fullDay(schedule.validUntil, i18n) }) : null,
  ];
  return (
    <Card style={styles.card}>
      <View style={styles.row}>
        <View style={styles.flex}>
          <AppText variant="heading">{`${timeText(schedule.departureTime, i18n)} · ${daysText(schedule.daysOfWeek, m, language)}`}</AppText>
          <AppText variant="body">{nameOf(schedule.route, language)}</AppText>
          <AppText variant="caption" color={colors.gray}>
            {facts.filter(Boolean).join(' · ')}
          </AppText>
        </View>
        <StatusPill tone={status.tone} label={status.label} />
      </View>
      {schedule.lastSkipReason && schedule.status === 'ACTIVE' ? (
        <Notice tone="warning" icon="alert" title={m.trips.skippedTitle} body={skipReasonText(schedule.lastSkipReason, m)} />
      ) : null}
      {children}
    </Card>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
});
