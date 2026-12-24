import { AccountActions } from '@/components/account-actions';
import { DisplaySettings } from '@/components/display-settings';
import { Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** Driver profile: documents and vehicle (M2), display settings and role switch. */
export default function DriverProfile() {
  const { m } = useI18n();
  return (
    <Screen title={m.driver.profileTitle}>
      <DisplaySettings />
      <AccountActions />
    </Screen>
  );
}
