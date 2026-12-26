import { AccountActions } from '@/components/account-actions';
import { DriveCard } from '@/components/driver/entry';
import { MessageSettingsRow } from '@/components/messages/parts';
import { DisplaySettings } from '@/components/display-settings';
import { Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** P15 Account. Profile, saved places, wallet and trusted contacts arrive in later milestones. */
export default function Account() {
  const { m } = useI18n();
  return (
    <Screen title={m.account.title}>
      <DriveCard />
      <MessageSettingsRow />
      <DisplaySettings />
      <AccountActions />
    </Screen>
  );
}
