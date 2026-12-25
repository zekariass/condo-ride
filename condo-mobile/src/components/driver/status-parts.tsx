/** The pieces of D01: the status card, the approved vehicle and the list of steps. */
import { Pressable, StyleSheet, View } from 'react-native';

import type { DriverProfile, Vehicle } from '@/api/driver-types';
import { AppText, Card, Icon, StatusPill, type IconName } from '@/components/ui';
import { isOpen, needsAction, type Step } from '@/driver/application';
import type { StatusView } from '@/driver/status';
import { documentDetail, plateText, stepTitle } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';

function heroTexts(view: StatusView, m: Messages, readyToSubmit: boolean): { icon: IconName; title: string; body: string; danger?: boolean } {
  switch (view) {
    case 'applying':
      return { icon: 'file', title: m.drive.statusApplying, body: m.drive.statusApplyingBody };
    case 'inReview':
      return { icon: 'shield', title: m.drive.statusReview, body: m.drive.statusReviewBody };
    case 'changesRequested':
      return { icon: 'alert', title: readyToSubmit ? m.drive.statusChangesDone : m.drive.statusChanges, body: m.drive.statusChangesBody };
    case 'approved':
      return { icon: 'shield', title: m.drive.statusApproved, body: m.drive.statusApprovedBody };
    case 'approvedBlocked':
      return { icon: 'alert', title: m.drive.statusBlocked, body: m.drive.statusPausedBody, danger: true };
    case 'suspendedExpired':
    case 'suspended':
      return { icon: 'alert', title: m.drive.statusPaused, body: m.drive.statusPausedBody, danger: true };
    case 'rejected':
      return { icon: 'alert', title: m.drive.statusRejected, body: m.drive.statusRejectedBody, danger: true };
    case 'deactivated':
      return { icon: 'alert', title: m.drive.statusClosed, body: m.drive.statusRejectedBody, danger: true };
  }
}

export function StatusHero({ view, steps, coming, readyToSubmit }: {
  view: StatusView;
  steps: Step[];
  /** Steps still to be listed once there is a vehicle; null while unknown. */
  coming: number | null;
  readyToSubmit: boolean;
}) {
  const { m } = useI18n();
  const t = heroTexts(view, m, readyToSubmit);
  const counted = steps.filter((step) => step.kind !== 'document' || step.required);
  const applying = view === 'applying';
  const done = counted.filter((step) => (applying ? !needsAction(step) : step.state === 'approved' || step.state === 'expiring')).length;
  const total = counted.length + (coming ?? 0);
  return (
    <View style={[styles.hero, t.danger && styles.heroDanger]}>
      <View style={styles.row}>
        <View style={styles.heroIcon}>
          <Icon name={t.icon} size={26} color={colors.onTeal} />
        </View>
        <View style={styles.flex}>
          <AppText variant="heading" color={colors.onTeal}>
            {t.title}
          </AppText>
          <AppText variant="caption" color={colors.onTeal}>
            {t.body}
          </AppText>
        </View>
      </View>
      {t.danger || coming === null ? null : (
        <>
          <View style={styles.track} accessibilityElementsHidden importantForAccessibility="no-hide-descendants">
            <View style={[styles.fill, { width: `${Math.round((done / total) * 100)}%` }]} />
          </View>
          <AppText variant="captionStrong" color={colors.onTeal}>
            {interpolate(applying ? m.drive.doneCount : m.drive.approvedCount, { done, total })}
          </AppText>
        </>
      )}
    </View>
  );
}

export function VehicleCard({ vehicle }: { vehicle: Vehicle }) {
  const { m, language } = useI18n();
  const colour = language === 'am' ? (vehicle.colourAm ?? vehicle.colourEn) : vehicle.colourEn;
  return (
    <Card>
      <View style={styles.row}>
        <View style={[styles.rowIcon, { backgroundColor: colors.tealBg }]}>
          <Icon name="car" size={20} color={colors.teal} />
        </View>
        <View style={styles.flex}>
          <AppText variant="bodyStrong">{`${vehicle.make} ${vehicle.model} ${vehicle.modelYear} · ${colour}`}</AppText>
          <AppText variant="caption" color={colors.gray}>
            {plateText(vehicle)}
          </AppText>
        </View>
        {vehicle.approvedPassengerSeats ? (
          <StatusPill tone="success" label={interpolate(m.drive.seats, { count: vehicle.approvedPassengerSeats })} />
        ) : null}
      </View>
    </Card>
  );
}

type Tone = 'gray' | 'teal' | 'amber' | 'success' | 'danger';

const TONES: Record<Tone, { bg: string; fg: string; icon: IconName }> = {
  gray: { bg: colors.bg, fg: colors.gray, icon: 'file' },
  teal: { bg: colors.tealBg, fg: colors.tealDark, icon: 'tick' },
  amber: { bg: colors.amberLight, fg: colors.amberDark, icon: 'clock' },
  success: { bg: colors.successLight, fg: colors.success, icon: 'tick' },
  danger: { bg: colors.dangerLight, fg: colors.danger, icon: 'alert' },
};

function stateOf(step: Step, profile: DriverProfile, m: Messages): { tone: Tone; label: string } {
  switch (step.state) {
    case 'todo':
      return { tone: 'gray', label: m.drive.stateTodo };
    case 'submitted':
      // Before the application is sent nobody is looking at it yet.
      if (profile.status === 'APPLICANT' || profile.status === 'CHANGES_REQUESTED') {
        return { tone: 'teal', label: step.kind === 'document' ? m.drive.stateSubmitted : m.drive.stateSaved };
      }
      return { tone: 'amber', label: m.drive.stateInReview };
    case 'approved':
    case 'expiring':
      return { tone: 'success', label: m.drive.stateApproved };
    case 'rejected':
      return { tone: 'danger', label: m.drive.stateRejected };
    case 'expired':
      return { tone: 'danger', label: m.drive.stateExpired };
    case 'blocked':
      return { tone: 'danger', label: m.drive.stateBlocked };
  }
}

export function StepList({ steps, profile, onOpen }: { steps: Step[]; profile: DriverProfile; onOpen?: (step: Step) => void }) {
  const i18n = useI18n();
  const { m } = i18n;

  const detail = (step: Step): string => {
    if (step.kind === 'details') {
      const text = [[profile.firstName, profile.lastName].filter(Boolean).join(' '), profile.licenceGrade].filter(Boolean).join(' · ');
      return text || m.drive.notFilled;
    }
    if (step.kind === 'vehicle') {
      const { vehicle } = step;
      if (!vehicle) return m.drive.notFilled;
      if ((step.state === 'rejected' || step.state === 'blocked') && vehicle.reviewNote) return vehicle.reviewNote;
      const text = `${vehicle.make} ${vehicle.model} ${vehicle.modelYear} · ${plateText(vehicle)}`;
      return step.shared ? `${text}\n${m.drive.sharedVehicle}` : text;
    }
    return documentDetail(step, m, i18n);
  };

  return (
    <Card style={styles.list}>
      {steps.map((step, index) => {
        const { tone, label } = stateOf(step, profile, m);
        const open = isOpen(step, profile) && !!onOpen;
        const urgent = open && (step.state === 'rejected' || step.state === 'expired');
        const actionLabel = urgent
          ? step.kind === 'document'
            ? m.drive.uploadAgain
            : m.drive.fix
          : open && step.state === 'expiring'
            ? m.drive.renew
            : null;
        const title = stepTitle(step, m);
        const text = detail(step);
        const colour = TONES[tone];
        return (
          <Pressable
            key={step.kind === 'document' ? `${step.type}-${step.vehicleId ?? ''}` : `${step.kind}-${index}`}
            accessibilityRole={open ? 'button' : undefined}
            accessibilityLabel={`${title}. ${label}. ${text}`}
            accessibilityHint={open ? (actionLabel ?? undefined) : undefined}
            disabled={!open}
            onPress={() => onOpen?.(step)}
            style={[styles.stepRow, index > 0 && styles.divider]}>
            <View style={[styles.rowIcon, { backgroundColor: colour.bg }]}>
              <Icon name={colour.icon} size={18} color={colour.fg} />
            </View>
            <View style={styles.flex}>
              <AppText variant="bodyStrong">{title}</AppText>
              <AppText variant="caption" color={tone === 'danger' ? colors.danger : colors.gray}>
                {text}
              </AppText>
            </View>
            {actionLabel ? (
              <View style={[styles.action, urgent ? styles.actionUrgent : styles.actionSoft]}>
                <AppText variant="captionStrong" color={urgent ? colors.onTeal : colors.teal}>
                  {actionLabel}
                </AppText>
              </View>
            ) : (
              <StatusPill tone={tone} label={label} />
            )}
          </Pressable>
        );
      })}
    </Card>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  hero: { backgroundColor: colors.teal, borderRadius: radius.xl, padding: spacing.lg + spacing.xxs, gap: spacing.md },
  heroDanger: { backgroundColor: colors.danger },
  heroIcon: {
    width: 48,
    height: 48,
    borderRadius: radius.md,
    backgroundColor: colors.onTealSoft,
    alignItems: 'center',
    justifyContent: 'center',
  },
  track: { height: 8, borderRadius: 4, backgroundColor: colors.onTealSoft, overflow: 'hidden' },
  fill: { height: 8, borderRadius: 4, backgroundColor: colors.amber },
  list: { paddingVertical: 0, paddingHorizontal: spacing.md },
  stepRow: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget, paddingVertical: spacing.md },
  divider: { borderTopWidth: StyleSheet.hairlineWidth, borderColor: colors.line },
  rowIcon: { width: 36, height: 36, borderRadius: 18, alignItems: 'center', justifyContent: 'center' },
  action: { borderRadius: radius.sm, paddingHorizontal: spacing.md, paddingVertical: spacing.sm, maxWidth: 130 },
  actionUrgent: { backgroundColor: colors.danger },
  actionSoft: { backgroundColor: colors.tealBg },
});
