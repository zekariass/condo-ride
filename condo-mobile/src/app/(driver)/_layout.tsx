import { Tabs } from 'expo-router/js-tabs';

import { tabScreenOptions } from '@/components/tab-bar';
import { Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** Driver tabs (D02 Today, trips, D07 Earnings, profile). Shown only to approved drivers in driving mode. */
export default function DriverTabs() {
  const { m, language } = useI18n();
  return (
    <Tabs screenOptions={tabScreenOptions(language)}>
      <Tabs.Screen name="today" options={{ title: m.tabs.today, tabBarIcon: ({ color }) => <Icon name="car" color={color} /> }} />
      <Tabs.Screen name="trips" options={{ title: m.tabs.trips, tabBarIcon: ({ color }) => <Icon name="calendar" color={color} /> }} />
      <Tabs.Screen name="earnings" options={{ title: m.tabs.earnings, tabBarIcon: ({ color }) => <Icon name="wallet" color={color} /> }} />
      <Tabs.Screen name="profile" options={{ title: m.tabs.profile, tabBarIcon: ({ color }) => <Icon name="person" color={color} /> }} />
    </Tabs>
  );
}
