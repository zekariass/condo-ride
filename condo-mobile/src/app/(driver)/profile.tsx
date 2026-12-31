import { AccountActions } from '@/components/account-actions';
import { DocumentsRow, PublishNotice } from '@/components/driver/entry';
import { DriverRewardsRow } from '@/components/rewards/parts';
import { MessageSettingsRow } from '@/components/messages/parts';
import { TrustedContactsRow } from '@/components/safety/parts';
import { HelpRow } from '@/components/support/parts';
import { DisplaySettings } from '@/components/display-settings';
import { LowDataSetting } from '@/components/low-data';
import { Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** Driver profile: documents and vehicle, display settings and role switch. */
export default function DriverProfile() {
  const { m } = useI18n();
  return (
    <Screen title={m.driver.profileTitle}>
      <PublishNotice />
      <DocumentsRow />
      <DriverRewardsRow />
      <TrustedContactsRow />
      <MessageSettingsRow />
      <HelpRow />
      <DisplaySettings />
      <LowDataSetting />
      <AccountActions />
    </Screen>
  );
}
