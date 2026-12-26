import { Tabs } from 'expo-router/js-tabs';

import { useNewestMessages } from '@/api/messages';
import { tabScreenOptions } from '@/components/tab-bar';
import { Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { badgeText } from '@/messages/view';
import { colors } from '@/theme/tokens';
import { useFresh } from '@/trips/hooks';

/** Passenger tabs (P03 Home, P13 My Rides, P14 Alerts, P15 Account). */
export default function PassengerTabs() {
  const { m, language } = useI18n();
  const newest = useNewestMessages();
  useFresh(newest.refetch);
  const unread = badgeText(newest.data?.unread ?? 0);
  return (
    <Tabs screenOptions={tabScreenOptions(language)}>
      <Tabs.Screen name="index" options={{ title: m.tabs.home, tabBarIcon: ({ color }) => <Icon name="home" color={color} /> }} />
      <Tabs.Screen name="rides" options={{ title: m.tabs.rides, tabBarIcon: ({ color }) => <Icon name="ticket" color={color} /> }} />
      <Tabs.Screen name="alerts" options={{ title: m.tabs.alerts, tabBarBadge: unread, tabBarBadgeStyle: { backgroundColor: colors.teal, color: colors.onTeal }, tabBarIcon: ({ color }) => <Icon name="bell" color={color} /> }} />
      <Tabs.Screen name="account" options={{ title: m.tabs.account, tabBarIcon: ({ color }) => <Icon name="person" color={color} /> }} />
    </Tabs>
  );
}
