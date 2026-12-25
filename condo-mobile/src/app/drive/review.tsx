import { useState } from 'react';
import { useRouter } from 'expo-router';

import { driverApi, keepDriverProfile, reloadDriverProfile } from '@/api/driver';
import type { DriverProfile } from '@/api/driver-types';
import { Notice } from '@/components/driver/parts';
import { StepList } from '@/components/driver/status-parts';
import { StepScreen } from '@/components/driver/step-screen';
import { WithProfile } from '@/components/driver/with-profile';
import { AppText } from '@/components/ui';
import { applicationSteps, canEdit, routeOf } from '@/driver/application';
import { driverErrorMessage, listOf, missingName } from '@/driver/texts';
import { todayInAddis, useStepPosition } from '@/driver/use-application';
import { interpolate, useI18n } from '@/i18n/i18n';
import { colors } from '@/theme/tokens';

/** D12 Review and submit (Figma 54:672). */
export default function ReviewScreen() {
  const { m } = useI18n();
  return <WithProfile title={m.drive.reviewTitle}>{(profile) => <Review profile={profile} />}</WithProfile>;
}

function Review({ profile }: { profile: DriverProfile }) {
  const { m, language } = useI18n();
  const router = useRouter();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      keepDriverProfile(await driverApi.submitApplication());
      router.dismissTo('/drive');
    } catch (e) {
      setError(driverErrorMessage(e, m));
      setBusy(false);
      // The server may see something missing that this phone did not.
      reloadDriverProfile().catch(() => {});
    }
  };

  const steps = applicationSteps(profile, todayInAddis());
  const position = useStepPosition(profile, steps, 'review');
  return (
    <StepScreen
      title={m.drive.reviewTitle}
      subtitle={position.subtitle}
      progress={1}
      error={error}
      action={canEdit(profile) ? { label: m.drive.submit, onPress: () => void submit(), loading: busy, disabled: !profile.canSubmit } : undefined}>
      <AppText variant="body" color={colors.gray}>
        {m.drive.reviewIntro}
      </AppText>
      {profile.missing.length > 0 ? (
        <Notice
          tone="warning"
          body={interpolate(m.drive.stillMissing, { items: listOf(profile.missing.map((code) => missingName(code, m)), language) })}
        />
      ) : null}
      <StepList steps={steps} profile={profile} onOpen={(step) => router.push(routeOf(step))} />
    </StepScreen>
  );
}
