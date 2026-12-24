import { Text, type TextProps, type TextStyle } from 'react-native';

import { useI18n } from '@/i18n/i18n';
import { colors, fontFamily, typography, type TypographyVariant } from '@/theme/tokens';

export interface AppTextProps extends TextProps {
  variant?: TypographyVariant;
  color?: string;
  align?: TextStyle['textAlign'];
}

/**
 * All text goes through this component: it picks Inter for English and Noto Sans Ethiopic for Amharic, so
 * Ethiopic glyphs render consistently on low-end Android devices instead of relying on system fallback fonts.
 */
export function AppText({ variant = 'body', color = colors.dark, align, style, ...rest }: AppTextProps) {
  const { language } = useI18n();
  return (
    <Text
      {...rest}
      style={[
        typography[variant],
        { color, fontFamily: language === 'am' ? fontFamily.ethiopic : fontFamily.latin, textAlign: align },
        style,
      ]}
    />
  );
}
