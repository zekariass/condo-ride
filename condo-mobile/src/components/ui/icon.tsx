import { SymbolView, type SymbolViewProps } from 'expo-symbols';
import symbols from 'expo-symbols/androidWeights/regular';
import { type ColorValue, Platform, Text } from 'react-native';

import { colors, fontFamily } from '@/theme/tokens';

import { ICON_CODES } from './icon-codes';

/** The app's icon set: SF Symbols on iOS, Material Symbols on Android and web. */
const ICONS = {
  back: { ios: 'arrow.left', android: 'arrow_back', web: 'arrow_back' },
  home: { ios: 'house', android: 'home', web: 'home' },
  ticket: { ios: 'ticket', android: 'confirmation_number', web: 'confirmation_number' },
  menu: { ios: 'line.3.horizontal', android: 'menu', web: 'menu' },
  locate: { ios: 'scope', android: 'my_location', web: 'my_location' },
  sliders: { ios: 'slider.horizontal.3', android: 'tune', web: 'tune' },
  chevronDown: { ios: 'chevron.down', android: 'keyboard_arrow_down', web: 'keyboard_arrow_down' },
  bell: { ios: 'bell', android: 'notifications', web: 'notifications' },
  person: { ios: 'person', android: 'person', web: 'person' },
  calendar: { ios: 'calendar', android: 'calendar_today', web: 'calendar_today' },
  car: { ios: 'car', android: 'directions_car', web: 'directions_car' },
  wallet: { ios: 'creditcard', android: 'account_balance_wallet', web: 'account_balance_wallet' },
  search: { ios: 'magnifyingglass', android: 'search', web: 'search' },
  globe: { ios: 'globe', android: 'language', web: 'language' },
  clock: { ios: 'clock', android: 'schedule', web: 'schedule' },
  bolt: { ios: 'bolt.fill', android: 'bolt', web: 'bolt' },
  briefcase: { ios: 'briefcase', android: 'work', web: 'work' },
  chevronRight: { ios: 'chevron.right', android: 'chevron_right', web: 'chevron_right' },
  wifiOff: { ios: 'wifi.slash', android: 'wifi_off', web: 'wifi_off' },
  check: { ios: 'checkmark.circle.fill', android: 'check_circle', web: 'check_circle' },
  location: { ios: 'location', android: 'my_location', web: 'my_location' },
  alert: { ios: 'exclamationmark.triangle', android: 'warning', web: 'warning' },
  info: { ios: 'info.circle', android: 'info', web: 'info' },
  camera: { ios: 'camera', android: 'photo_camera', web: 'photo_camera' },
  image: { ios: 'photo', android: 'image', web: 'image' },
  file: { ios: 'doc.text', android: 'description', web: 'description' },
  retry: { ios: 'arrow.clockwise', android: 'refresh', web: 'refresh' },
  shield: { ios: 'checkmark.shield', android: 'verified_user', web: 'verified_user' },
  bus: { ios: 'bus', android: 'directions_bus', web: 'directions_bus' },
  tick: { ios: 'checkmark', android: 'check', web: 'check' },
  chevronLeft: { ios: 'chevron.left', android: 'chevron_left', web: 'chevron_left' },
  plus: { ios: 'plus', android: 'add', web: 'add' },
  minus: { ios: 'minus', android: 'remove', web: 'remove' },
  repeat: { ios: 'repeat', android: 'repeat', web: 'repeat' },
  route: { ios: 'point.topleft.down.to.point.bottomright.curvepath', android: 'route', web: 'route' },
  gift: { ios: 'gift', android: 'redeem', web: 'redeem' },
  cash: { ios: 'banknote', android: 'payments', web: 'payments' },
  swap: { ios: 'arrow.up.arrow.down', android: 'swap_vert', web: 'swap_vert' },
  walk: { ios: 'figure.walk', android: 'directions_walk', web: 'directions_walk' },
  close: { ios: 'xmark', android: 'close', web: 'close' },
  qr: { ios: 'qrcode.viewfinder', android: 'qr_code_scanner', web: 'qr_code_scanner' },
  people: { ios: 'person.2', android: 'group', web: 'group' },
  directions: { ios: 'arrow.triangle.turn.up.right.diamond', android: 'directions', web: 'directions' },
  star: { ios: 'star', android: 'star', web: 'star' },
  starFull: { ios: 'star.fill', android: 'star', web: 'star' },
  phone: { ios: 'phone', android: 'call', web: 'call' },
  share: { ios: 'square.and.arrow.up', android: 'share', web: 'share' },
  live: { ios: 'dot.radiowaves.left.and.right', android: 'sensors', web: 'sensors' },
  bag: { ios: 'bag', android: 'shopping_bag', web: 'shopping_bag' },
  more: { ios: 'ellipsis', android: 'more_horiz', web: 'more_horiz' },
  help: { ios: 'questionmark.circle', android: 'help', web: 'help' },
  chat: { ios: 'bubble.left', android: 'chat_bubble', web: 'chat_bubble' },
  send: { ios: 'paperplane', android: 'send', web: 'send' },
  hourglass: { ios: 'hourglass', android: 'hourglass_top', web: 'hourglass_top' },
  receipt: { ios: 'doc.plaintext', android: 'receipt_long', web: 'receipt_long' },
  list: { ios: 'list.bullet', android: 'format_list_bulleted', web: 'format_list_bulleted' },
  qrSmall: { ios: 'qrcode', android: 'qr_code', web: 'qr_code' },
  sun: { ios: 'sun.max', android: 'light_mode', web: 'light_mode' },
  chart: { ios: 'chart.bar', android: 'bar_chart', web: 'bar_chart' },
  mobile: { ios: 'iphone', android: 'smartphone', web: 'smartphone' },
  undo: { ios: 'arrow.uturn.backward', android: 'undo', web: 'undo' },
  logout: { ios: 'rectangle.portrait.and.arrow.right', android: 'logout', web: 'logout' },
} as const satisfies Record<string, SymbolViewProps['name']>;

export type IconName = keyof typeof ICONS;

export function Icon({ name, size = 22, color = colors.dark }: { name: IconName; size?: number; color?: ColorValue }) {
  if (Platform.OS !== 'android') return <SymbolView name={ICONS[name]} size={size} tintColor={color} />;
  // The symbol font has outlines only; Inter brings a full star.
  const full = name === 'starFull';
  // Not SymbolView: there the icon grows with the phone's letter size, its box does not, and half of it is cut off.
  return (
    <Text
      allowFontScaling={false}
      aria-hidden
      importantForAccessibility="no"
      style={{ width: size, height: size, fontFamily: full ? fontFamily.latin : symbols.name, fontSize: size, lineHeight: size, color }}>
      {full ? '★' : String.fromCodePoint(ICON_CODES[ICONS[name].android])}
    </Text>
  );
}
