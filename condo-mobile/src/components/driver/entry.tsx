/** Ways into the driver application from the passenger account and the driver tabs. */
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import { useDriverProfile } from '@/api/driver';
import { AppText, Button, Card, Icon, ListRow } from '@/components/ui';
import { publishBlock, statusView, type StatusView } from '@/driver/status';
import { publishBlockText } from '@/driver/texts';
import { todayInAddis, useFreshDriverProfile } from '@/driver/use-application';
import { useI18n } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { useSession } from '@/session/session';
import { colors, radius, spacing } from '@/theme/tokens';

import { Notice } from './parts';

function cardText(view: StatusView | null, m: Messages): string {
  switch (view) {
    case null:
      return m.drive.cardSubtitle;
    case 'applying':
      return m.drive.cardContinue;
    case 'inReview':
      return m.drive.statusReview;
    case 'changesRequested':
      return m.drive.statusChanges;
    case 'approved':
      return m.drive.statusApproved;
    case 'approvedBlocked':
      return m.drive.statusBlocked;
    case 'suspended':
    case 'suspendedExpired':
      return m.drive.statusPaused;
    case 'rejected':
      return m.drive.statusRejected;
    case 'deactivated':
      return m.drive.statusClosed;
  }
}

/** "Drive with Condo Ride" on P15 Account (Figma 21:285). */
export function DriveCard() {
  const { m } = useI18n();
  const router = useRouter();
  const { data } = useFreshDriverProfile();
  const subtitle = cardText(data ? statusView(data) : null, m);
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${m.drive.applyTitle}. ${subtitle}`}
      onPress={() => router.push('/drive')}
      style={({ pressed }) => [styles.card, pressed && styles.pressed]}>
      <View style={styles.icon}>
        <Icon name="car" color={colors.white} />
      </View>
      <View style={styles.flex}>
        <AppText variant="bodyStrong">{m.drive.applyTitle}</AppText>
        <AppText variant="caption" color={colors.amberDark}>
          {subtitle}
        </AppText>
      </View>
      <Icon name="chevronRight" size={16} color={colors.amberDark} />
    </Pressable>
  );
}

/** Row on the driver's own profile tab. */
export function DocumentsRow() {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <Card style={styles.row}>
      <ListRow icon="file" label={m.drive.documentsRow} onPress={() => router.push('/drive')} />
    </Card>
  );
}

/** On the driver tabs: that publishing is not possible now, and why. Nothing when the driver can publish. */
export function PublishNotice() {
  const { m, language } = useI18n();
  const router = useRouter();
  const { canPublish } = useSession();
  const { data } = useDriverProfile();
  if (canPublish) return null;
  const block = data ? publishBlock(data, todayInAddis()) : null;
  return (
    <View style={styles.notice}>
      <Notice
        tone="warning"
        icon="alert"
        title={m.drive.cannotPublishTitle}
        body={publishBlockText(block ?? { reason: 'unknown' }, m, language)}
      />
      <Button variant="soft" label={m.drive.seeWhatIsNeeded} onPress={() => router.push('/drive')} />
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.md,
    padding: spacing.lg,
    borderRadius: radius.lg,
    backgroundColor: colors.amberLight,
  },
  pressed: { opacity: 0.85 },
  icon: { width: 40, height: 40, borderRadius: radius.md, backgroundColor: colors.amber, alignItems: 'center', justifyContent: 'center' },
  row: { padding: 0, overflow: 'hidden' },
  notice: { gap: spacing.sm },
});
