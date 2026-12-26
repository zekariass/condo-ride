/** The numbers of the emergency services. They have to be there without a network, so the usual ones are in the app. */
import type { AppConfig } from '@/api/queries';
import type { Messages } from '@/i18n/en';

type Numbers = AppConfig['emergencyNumbers'];

export const EMERGENCY: Numbers = [
  { key: 'police', number: '991' },
  { key: 'ambulance', number: '907' },
  { key: 'fire', number: '939' },
];

/** The server's come first: they can change without a new app. Only those that the app has a name for. */
export function emergencyNumbers(fromServer: Numbers | undefined): Numbers {
  return EMERGENCY.map((usual) => fromServer?.find((one) => one.key === usual.key) ?? usual);
}

export function serviceName(key: string, m: Messages): string {
  return key === 'police' ? m.safety.police : key === 'ambulance' ? m.safety.ambulance : m.safety.fire;
}

/** `+251911234421` → `0911 •• 44 21`: enough to know whose it is, not enough for somebody looking over the shoulder. */
export function maskedPhone(e164: string): string {
  const national = `0${e164.replace(/^\+251/, '')}`;
  return `${national.slice(0, 4)} •• ${national.slice(-4, -2)} ${national.slice(-2)}`;
}
