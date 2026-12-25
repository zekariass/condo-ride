import { useState } from 'react';
import { StyleSheet } from 'react-native';

import { driverApi, keepDriverProfile } from '@/api/driver';
import type { DriverProfile } from '@/api/driver-types';
import { Notice, TextField } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { WithProfile } from '@/components/driver/with-profile';
import { AppText, Card } from '@/components/ui';
import { applicationSteps } from '@/driver/application';
import { driverErrorMessage, fieldErrors } from '@/driver/texts';
import { useStepPosition, todayInAddis, useAdvance } from '@/driver/use-application';
import { useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { colors, spacing } from '@/theme/tokens';

/** D09 Your details (Figma 54:73). */
export default function DetailsScreen() {
  const { m } = useI18n();
  return <WithProfile title={m.drive.detailsTitle}>{(profile) => <Details profile={profile} />}</WithProfile>;
}

function Details({ profile }: { profile: DriverProfile }) {
  const { m } = useI18n();
  const { session } = useSession();
  const user = session.status === 'signedIn' ? session.user : null;
  const advance = useAdvance();
  const [firstName, setFirstName] = useState(profile.firstName ?? user?.firstName ?? '');
  const [lastName, setLastName] = useState(profile.lastName ?? user?.lastName ?? '');
  const [licenceGrade, setLicenceGrade] = useState(profile.licenceGrade ?? '');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const save = async () => {
    const body = { firstName: firstName.trim(), lastName: lastName.trim(), licenceGrade: licenceGrade.trim() };
    const empty = Object.fromEntries(Object.entries(body).flatMap(([key, value]) => (value ? [] : [[key, m.drive.required]])));
    setErrors(empty);
    setError(null);
    if (Object.keys(empty).length > 0) return;
    setBusy(true);
    try {
      advance(keepDriverProfile(await driverApi.updateProfile(body)));
    } catch (e) {
      setErrors(fieldErrors(e));
      setError(driverErrorMessage(e, m));
      setBusy(false);
    }
  };

  const position = useStepPosition(profile, applicationSteps(profile, todayInAddis()), 0);
  return (
    <StepScreen
      title={m.drive.detailsTitle}
      {...position}
      error={error}
      action={{ label: m.drive.save, onPress: () => void save(), loading: busy }}>
      <AppText variant="body" color={colors.gray}>
        {m.drive.detailsIntro}
      </AppText>
      <Card style={styles.card}>
        <TextField
          label={m.drive.firstName}
          value={firstName}
          onChangeText={setFirstName}
          error={errors.firstName}
          autoCapitalize="words"
          autoComplete="given-name"
          textContentType="givenName"
          maxLength={80}
        />
        <TextField
          label={m.drive.lastName}
          value={lastName}
          onChangeText={setLastName}
          error={errors.lastName}
          autoCapitalize="words"
          autoComplete="family-name"
          textContentType="familyName"
          maxLength={80}
        />
        <TextField
          label={m.drive.licenceGrade}
          value={licenceGrade}
          onChangeText={setLicenceGrade}
          error={errors.licenceGrade}
          help={m.drive.licenceGradeHelp}
          placeholder={m.drive.licenceGradeExample}
          maxLength={20}
        />
      </Card>
      <Notice icon="shield" body={m.drive.privacyNote} />
    </StepScreen>
  );
}

const styles = StyleSheet.create({ card: { gap: spacing.lg } });
