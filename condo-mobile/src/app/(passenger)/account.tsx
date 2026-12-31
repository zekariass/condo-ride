import { AccountActions } from '@/components/account-actions';
import { DriveCard } from '@/components/driver/entry';
import { RideCreditRow } from '@/components/rewards/parts';
import { MessageSettingsRow } from '@/components/messages/parts';
import { TrustedContactsRow } from '@/components/safety/parts';
import { HelpRow } from '@/components/support/parts';
import { DisplaySettings } from '@/components/display-settings';
import { LowDataSetting } from '@/components/low-data';
import { Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** P15 Account. Profile and saved places arrive in later milestones. */
export default function Account() {
  const { m } = useI18n();
  return (
    <Screen title={m.account.title}>
      <DriveCard />
      <RideCreditRow />
      <TrustedContactsRow />
      <MessageSettingsRow />
      <HelpRow />
      <DisplaySettings />
      <LowDataSetting />
      <AccountActions />
    </Screen>
  );
}
