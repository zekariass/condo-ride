import {
  Inter_400Regular,
  Inter_500Medium,
  Inter_600SemiBold,
  Inter_700Bold,
} from '@expo-google-fonts/inter';
import {
  NotoSansEthiopic_400Regular,
  NotoSansEthiopic_500Medium,
  NotoSansEthiopic_600SemiBold,
  NotoSansEthiopic_700Bold,
} from '@expo-google-fonts/noto-sans-ethiopic';
import type { FontFamilyDefinition } from 'expo-font';
import symbols from 'expo-symbols/androidWeights/regular';
import { Platform } from 'react-native';

import { fontFamily } from './tokens';

/** Inter and Noto Sans Ethiopic, each as one family with four weights (select with fontWeight). */
export const APP_FONTS: FontFamilyDefinition[] = [
  {
    fontFamily: fontFamily.latin,
    fontDefinitions: [
      { path: Inter_400Regular, weight: 400, style: 'normal' },
      { path: Inter_500Medium, weight: 500, style: 'normal' },
      { path: Inter_600SemiBold, weight: 600, style: 'normal' },
      { path: Inter_700Bold, weight: 700, style: 'normal' },
    ],
  },
  {
    fontFamily: fontFamily.ethiopic,
    fontDefinitions: [
      { path: NotoSansEthiopic_400Regular, weight: 400, style: 'normal' },
      { path: NotoSansEthiopic_500Medium, weight: 500, style: 'normal' },
      { path: NotoSansEthiopic_600SemiBold, weight: 600, style: 'normal' },
      { path: NotoSansEthiopic_700Bold, weight: 700, style: 'normal' },
    ],
  },
  // The icons of Android (components/ui/icon.tsx); iOS has its own.
  ...(Platform.OS === 'android' ? [{ fontFamily: symbols.name, fontDefinitions: [{ path: symbols.font, weight: 400, style: 'normal' } as const] }] : []),
];
