import type { ComponentProps } from 'react';
import type { Tabs } from 'expo-router/js-tabs';

import { colors, fontFamily } from '@/theme/tokens';
import type { Language } from '@/lib/format';

type ScreenOptions = NonNullable<ComponentProps<typeof Tabs>['screenOptions']>;

/** Bottom tab bar as designed in P03/D02: white bar, teal active, gray inactive. */
export function tabScreenOptions(language: Language): ScreenOptions {
  return {
    headerShown: false,
    tabBarActiveTintColor: colors.teal,
    tabBarInactiveTintColor: colors.gray,
    tabBarStyle: { backgroundColor: colors.white, borderTopColor: colors.line },
    tabBarLabelStyle: {
      fontFamily: language === 'am' ? fontFamily.ethiopic : fontFamily.latin,
      fontSize: 11,
      fontWeight: '600',
    },
  };
}
