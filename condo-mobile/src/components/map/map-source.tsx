import type { RefObject } from 'react';
import { Pressable, type StyleProp, type TextStyle, type ViewStyle } from 'react-native';

import { AppText } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { useLowData } from '@/storage/low-data';
import { colors } from '@/theme/tokens';

import type { CityMapRef } from './city-map';

/** Where the map comes from; without streets (low data) it says that instead. */
export function MapSource({ map, streets, style, textStyle }: { map: RefObject<CityMapRef | null>; streets?: boolean; style?: StyleProp<ViewStyle>; textStyle?: StyleProp<TextStyle> }) {
  const { m } = useI18n();
  const low = useLowData() && !streets;
  return (
    <Pressable accessibilityRole={low ? 'text' : 'button'} accessibilityLabel={low ? m.lowData.onMap : m.home.mapSource} accessibilityHint={low ? undefined : m.home.mapSourceHint} disabled={low} hitSlop={12} onPress={() => map.current?.about()} style={style}>
      <AppText variant="micro" color={colors.gray} style={textStyle}>
        {low ? m.lowData.onMap : m.home.mapSource}
      </AppText>
    </Pressable>
  );
}
