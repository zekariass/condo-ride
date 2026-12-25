import { useEffect, useRef, useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';
import { useNavigation, useRouter } from 'expo-router';

import type { DriverProfile } from '@/api/driver-types';
import { Loading, Notice } from '@/components/driver/parts';
import { OperatorChoice } from '@/components/driver/operator-choice';
import { StatusHero, StepList, VehicleCard } from '@/components/driver/status-parts';
import { StepScreen } from '@/components/driver/step-screen';
import { Button, EmptyState } from '@/components/ui';
import { applicationSteps, byUrgency, canEdit, countSteps, firstMissing, isOpen, needsAction, routeOf } from '@/driver/application';
import { expiredDocuments, publishBlock, statusView } from '@/driver/status';
import { documentName, listOf, publishBlockText, stepTitle } from '@/driver/texts';
import { todayInAddis, useFreshDriverProfile, useRequiredDocuments } from '@/driver/use-application';
import { interpolate, useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { spacing } from '@/theme/tokens';

/**
 * D01 Driver application (Figma 23:5, 54:785, 54:880, 54:966). Without an application it asks how the person drives
 * (D08); while applying it goes straight to the first missing step and stays underneath as the overview.
 */
export default function DriveHome() {
  const { m } = useI18n();
  const query = useFreshDriverProfile();
  const [pulling, setPulling] = useState(false);
  const pull = async () => {
    setPulling(true);
    await query.refetch();
    setPulling(false);
  };
  const refreshControl = <RefreshControl refreshing={pulling} onRefresh={() => void pull()} />;

  if (query.data) return <Status profile={query.data} stale={query.isError} refreshControl={refreshControl} />;
  if (query.data === null) return <OperatorChoice />;
  return (
    <StepScreen title={m.drive.title} refreshControl={refreshControl}>
      {query.isError ? (
        <>
          <EmptyState icon="wifiOff" title={m.drive.loadFailed} body={m.drive.loadFailedBody} />
          <Button variant="secondary" label={m.common.retry} loading={query.isFetching} onPress={() => void query.refetch()} />
        </>
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Status({ profile, stale, refreshControl }: {
  profile: DriverProfile;
  stale: boolean;
  refreshControl: React.ComponentProps<typeof StepScreen>['refreshControl'];
}) {
  const { m, language } = useI18n();
  const router = useRouter();
  const navigation = useNavigation();
  const { session, canDrive, switchMode } = useSession();
  const today = todayInAddis();
  const steps = applicationSteps(profile, today);
  const view = statusView(profile);
  const count = countSteps(steps, useRequiredDocuments(profile));
  const next = firstMissing(profile, today);

  // Coming back to an unfinished application resumes at the first missing step, once per visit.
  const resumed = useRef(false);
  useEffect(() => {
    if (resumed.current || profile.status !== 'APPLICANT') return;
    resumed.current = true;
    // A step opened by a link is already on top.
    if (navigation.isFocused()) router.push(routeOf(next));
  }, [profile.status, next, navigation, router]);

  const driving = session.status === 'signedIn' && session.mode === 'driver';
  const action = (() => {
    if (next) {
      const label =
        view === 'applying'
          ? m.drive.continue
          : `${next.state === 'todo' ? m.drive.upload : next.kind === 'document' ? m.drive.uploadAgain : m.drive.fix}: ${stepTitle(next, m)}`;
      return { label, onPress: () => router.push(routeOf(next)) };
    }
    if (canEdit(profile)) return { label: m.drive.reviewTitle, onPress: () => router.push('/drive/review') };
    if (view === 'approved' && canDrive && !driving) {
      return {
        label: m.drive.startDriving,
        onPress: () => {
          // Leave these screens first: switching replaces the tabs underneath.
          router.dismissTo('/');
          switchMode('driver');
        },
      };
    }
    return undefined;
  })();

  const expired = expiredDocuments(profile.suspensionReason);
  const block = view === 'approvedBlocked' ? publishBlock(profile, today) : null;
  const vehicle = profile.vehicles.find((v) => v.status === 'APPROVED');
  const urgent = view === 'applying' ? steps : byUrgency(steps);

  return (
    <StepScreen title={m.drive.title} action={action} refreshControl={refreshControl}>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      <StatusHero view={view} steps={steps} coming={count === null ? null : count - steps.length} readyToSubmit={canEdit(profile) && profile.canSubmit} />

      {profile.reviewNote && (view === 'changesRequested' || view === 'rejected') ? (
        <Notice tone="warning" title={m.drive.noteTitle} body={profile.reviewNote} />
      ) : null}
      {expired ? (
        <Notice
          tone="warning"
          title={m.drive.whyTitle}
          body={
            steps.some((step) => step.kind === 'document' && needsAction(step))
              ? interpolate(m.drive.expiredWhy, { items: listOf(expired.map((type) => documentName(type, m)), language) })
              : m.drive.blockInReview
          }
        />
      ) : profile.suspensionReason && (view === 'suspended' || view === 'deactivated') ? (
        <Notice tone="warning" title={m.drive.whyTitle} body={profile.suspensionReason} />
      ) : null}
      {block ? <Notice tone="warning" title={m.drive.whyTitle} body={publishBlockText(block, m, language)} /> : null}

      {vehicle ? <VehicleCard vehicle={vehicle} /> : null}
      <View style={styles.list}>
        <StepList steps={urgent} profile={profile} onOpen={(step) => (isOpen(step, profile) ? router.push(routeOf(step)) : undefined)} />
      </View>
      {view === 'inReview' ? <Notice tone="warning" body={m.drive.publishNote} /> : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({ list: { gap: spacing.md } });
