/**
 * Design tokens from the Figma brand board (Option A: teal + amber, Inter). File JF5ua71Lp0QpCaSaQte2sj.
 * Screens use these tokens only; no raw hex values in components.
 */
import type { TextStyle, ViewStyle } from 'react-native';

export const colors = {
  teal: '#0D7377',
  tealDark: '#085053',
  tealLight: '#C8EBEC',
  tealBg: '#E8F5F5',
  amber: '#F5A623',
  amberDark: '#A86400',
  amberLight: '#FFF1D6',
  dark: '#1A2026',
  gray: '#6B7280',
  line: '#E5E7EB',
  bg: '#F3F4F6',
  white: '#FFFFFF',
  danger: '#C62828',
  dangerLight: '#FDECEC',
  success: '#1E7B4F',
  successLight: '#E3F4EA',
  /** Text on teal surfaces. */
  onTeal: '#FFFFFF',
  onTealMuted: 'rgba(255,255,255,0.78)',
  /** Behind bottom sheets. */
  scrim: 'rgba(26,32,38,0.4)',
  /** Icon tiles and tracks on teal or red surfaces. */
  onTealSoft: 'rgba(255,255,255,0.18)',
  /** Text on amber buttons. */
  onAmber: '#1A2026',
} as const;

/** The phone field's country flag. */
export const ethiopianFlag = { green: '#078930', yellow: '#FCDD09', red: '#DA121A', blue: '#0F47AF' } as const;

export const spacing = { xxs: 2, xs: 4, sm: 8, md: 12, lg: 16, xl: 20, xxl: 24, xxxl: 32 } as const;

export const radius = { sm: 8, md: 12, lg: 16, xl: 24, pill: 999 } as const;

export const fontFamily = {
  /** Latin text (English UI, numbers). */
  latin: 'Inter',
  /** Ethiopic script (Amharic UI). */
  ethiopic: 'NotoSansEthiopic',
} as const;

type TypeStyle = Pick<TextStyle, 'fontSize' | 'lineHeight' | 'fontWeight' | 'letterSpacing'>;

export const typography = {
  display: { fontSize: 28, lineHeight: 34, fontWeight: '700', letterSpacing: -0.3 },
  title: { fontSize: 22, lineHeight: 28, fontWeight: '700', letterSpacing: -0.2 },
  heading: { fontSize: 17, lineHeight: 22, fontWeight: '600' },
  body: { fontSize: 15, lineHeight: 21, fontWeight: '400' },
  bodyStrong: { fontSize: 15, lineHeight: 21, fontWeight: '600' },
  caption: { fontSize: 13, lineHeight: 18, fontWeight: '400' },
  captionStrong: { fontSize: 13, lineHeight: 18, fontWeight: '600' },
  micro: { fontSize: 11, lineHeight: 14, fontWeight: '500' },
} as const satisfies Record<string, TypeStyle>;

export type TypographyVariant = keyof typeof typography;

export const shadow = {
  card: {
    shadowColor: '#1A2026',
    shadowOpacity: 0.08,
    shadowRadius: 12,
    shadowOffset: { width: 0, height: 4 },
    elevation: 3,
  },
  sheet: {
    shadowColor: '#1A2026',
    shadowOpacity: 0.12,
    shadowRadius: 24,
    shadowOffset: { width: 0, height: -6 },
    elevation: 12,
  },
} as const satisfies Record<string, ViewStyle>;

/** Minimum touch target (Android guidance 48 dp). */
export const touchTarget = 48;
