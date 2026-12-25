/** Shared by the application screens: today's date, staying fresh, and where to go after a step is saved. */
import { useFocusEffect, useRouter } from 'expo-router';
import { useCallback, useEffect, useRef } from 'react';
import { AppState } from 'react-native';

import { useDriverProfile, useOperatorTypes } from '@/api/driver';
import type { DriverProfile, RequiredDocument, VehicleRelation } from '@/api/driver-types';
import { interpolate, useI18n } from '@/i18n/i18n';
import { isoDateInAddis } from '@/lib/format';
import { useSession } from '@/session/session';

import { canEdit, countSteps, firstMissing, routeOf, type Step } from './application';
import { canPublish } from './status';

export function todayInAddis(): string {
  return isoDateInAddis(new Date());
}

/** The driver profile, read again whenever the screen gains focus or the app comes back to the foreground. */
export function useFreshDriverProfile() {
  const query = useDriverProfile();
  const { refetch } = query;
  useFocusEffect(
    useCallback(() => {
      void refetch();
      const subscription = AppState.addEventListener('change', (state) => {
        if (state === 'active') void refetch();
      });
      return () => subscription.remove();
    }, [refetch]),
  );
  useSessionInStep(query.data ?? undefined, query.dataUpdatedAt);
  return query;
}

/** Approval, suspension and expiry change the role and capabilities of the session: read /v1/me when they differ. */
function useSessionInStep(profile: DriverProfile | undefined, readAt: number): void {
  const { canDrive, canPublish: sessionCanPublish, refreshUser } = useSession();
  const checked = useRef(0);
  useEffect(() => {
    if (!profile || checked.current === readAt) return;
    const outOfStep = (profile.status === 'APPROVED' && !canDrive) || canPublish(profile.capabilities) !== sessionCanPublish;
    if (!outOfStep) return;
    // Once per answer, so a server that disagrees with itself does not cause a loop.
    checked.current = readAt;
    void refreshUser();
  }, [profile, readAt, canDrive, sessionCanPublish, refreshUser]);
}

/** What the profile's operator type asks for; undefined until loaded. */
export function useRequiredDocuments(profile: DriverProfile): RequiredDocument[] | undefined {
  return useOperatorTypes().data?.find((type) => type.code === profile.operatorType)?.requiredDocuments;
}

/**
 * Header texts for "Step n of total": the operator choice is the first step and the review the last. `relation` is the
 * one being chosen for a vehicle that is not saved yet.
 */
export function useStepPosition(
  profile: DriverProfile,
  steps: Step[],
  index: number | 'review',
  relation: VehicleRelation | null = null,
): { subtitle?: string; progress?: number } {
  const { m } = useI18n();
  const count = countSteps(steps, useRequiredDocuments(profile), relation);
  if (count === null) return index === 'review' ? {} : { subtitle: interpolate(m.drive.step, { n: index + 2 }) };
  const total = count + 2;
  const n = index === 'review' ? total : index + 2;
  return { subtitle: interpolate(m.drive.stepOf, { n, total }), progress: n / total };
}

/** After a step is saved: the next missing one while applying, otherwise back to the status screen. */
export function useAdvance(): (profile: DriverProfile | null) => void {
  const router = useRouter();
  return useCallback(
    (profile) => {
      if (!profile || !canEdit(profile)) {
        router.dismissTo('/drive');
        return;
      }
      const missing = firstMissing(profile, todayInAddis());
      // The review may already be open underneath when a step was edited from there.
      if (missing) router.replace(routeOf(missing));
      else router.dismissTo('/drive/review');
    },
    [router],
  );
}

