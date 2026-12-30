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
  /** Sentences on light amber. */
  amberInk: '#7A4A00',
  dark: '#1A2026',
  gray: '#6B7280',
  line: '#E5E7EB',
  bg: '#F3F4F6',
  white: '#FFFFFF',
  danger: '#C62828',
  dangerLight: '#FDECEC',
  success: '#1E7B4F',
  /** The dot of a driver who is ready. */
  online: '#22C55E',
  successLight: '#E3F4EA',
  /** Text on teal surfaces. */
  onTeal: '#FFFFFF',
  onTealMuted: 'rgba(255,255,255,0.78)',
  /** Behind bottom sheets. */
  scrim: 'rgba(26,32,38,0.4)',
  /** Icon tiles and tracks on teal or red surfaces. */
  onTealSoft: 'rgba(255,255,255,0.18)',
  /** Shapes behind the words on teal. */
  onTealFaint: 'rgba(255,255,255,0.07)',
  /** Text on amber buttons. */
  onAmber: '#1A2026',
  /** The grip of a sheet. */
  handle: '#D1D5DB',
  /** Between the two ends of a route. */
  dots: '#C4C9CF',
} as const;

/** The map (Figma P03). */
export const mapColors = {
  land: '#E9ECE5',
  building: '#DDE1D8',
  green: '#CDE6C3',
  water: '#C5DDE8',
  road: '#FFFFFF',
  roadEdge: '#D0D5C9',
  label: '#8A9096',
  glass: '#A9BCC7',
  /** The part of a way that lies behind. */
  behind: '#AEB4BB',
  /** The passenger on the way to a stop. */
  me: '#2563EB',
  /** Around the stop of the passenger, and around the next one of the driver. */
  ownAround: 'rgba(13,115,119,0.2)',
  nextAround: 'rgba(245,166,35,0.25)',
} as const;

/** The code on a licence plate. */
export const plateBlue = '#1D4ED8';

/** Behind initials: one of them for each person, always the same. */
export const avatarColors = ['#7C4A2D', '#0D7377', '#3F5B73', '#8A5A12'] as const;

/** The phone field's country flag. */
export const ethiopianFlag = { green: '#078930', yellow: '#FCDD09', red: '#DA121A', blue: '#0F47AF' } as const;

export const spacing = { xxs: 2, xs: 4, sm: 8, md: 12, lg: 16, xl: 20, xxl: 24, xxxl: 32 } as const;

export const radius = { sm: 8, md: 12, button: 14, lg: 16, ticket: 20, xl: 24, pill: 999 } as const;

export const fontFamily = {
  /** Latin text (English UI, numbers). */
  latin: 'Inter',
  /** Ethiopic script (Amharic UI). */
  ethiopic: 'NotoSansEthiopic',
} as const;

type TypeStyle = Pick<TextStyle, 'fontSize' | 'lineHeight' | 'fontWeight' | 'letterSpacing'>;

export const typography = {
  display: { fontSize: 28, lineHeight: 34, fontWeight: '700', letterSpacing: -0.3 },
  /** The name of a tab. */
  page: { fontSize: 30, lineHeight: 37, fontWeight: '700', letterSpacing: -0.4 },
  /** The time of a driver's trip. */
  clock: { fontSize: 26, lineHeight: 32, fontWeight: '700', letterSpacing: -0.4 },
  /** The time and the price on a ride card. */
  figure: { fontSize: 20, lineHeight: 25, fontWeight: '700', letterSpacing: -0.2 },
  title: { fontSize: 22, lineHeight: 28, fontWeight: '700', letterSpacing: -0.2 },
  /** "Where to?" */
  field: { fontSize: 18, lineHeight: 24, fontWeight: '600' },
  section: { fontSize: 17, lineHeight: 22, fontWeight: '700' },
  heading: { fontSize: 17, lineHeight: 22, fontWeight: '600' },
  /** Above a part of a sheet or card. */
  subhead: { fontSize: 15, lineHeight: 20, fontWeight: '700' },
  name: { fontSize: 16, lineHeight: 21, fontWeight: '600' },
  body: { fontSize: 15, lineHeight: 21, fontWeight: '400' },
  bodyStrong: { fontSize: 15, lineHeight: 21, fontWeight: '600' },
  caption: { fontSize: 13, lineHeight: 18, fontWeight: '400' },
  captionStrong: { fontSize: 13, lineHeight: 18, fontWeight: '600' },
  /** Names of stops and people on a ride card. */
  label: { fontSize: 14, lineHeight: 19, fontWeight: '500' },
  labelStrong: { fontSize: 14, lineHeight: 19, fontWeight: '600' },
  small: { fontSize: 12, lineHeight: 16, fontWeight: '400' },
  smallStrong: { fontSize: 12, lineHeight: 16, fontWeight: '600' },
  microStrong: { fontSize: 11, lineHeight: 14, fontWeight: '600' },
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
  /** Buttons over the map. */
  float: {
    shadowColor: '#1A2026',
    shadowOpacity: 0.14,
    shadowRadius: 10,
    shadowOffset: { width: 0, height: 2 },
    elevation: 4,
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
