/** Vehicle colours are chosen, not typed, so passengers see them in both languages. */
import { am } from '@/i18n/am';
import { en } from '@/i18n/en';

export type ColourName = keyof typeof en.colours;

export const COLOURS = Object.keys(en.colours) as ColourName[];

export function colourFields(name: ColourName): { colourEn: string; colourAm: string } {
  return { colourEn: en.colours[name], colourAm: am.colours[name] };
}

export function colourNamed(colourEn: string | undefined): ColourName | null {
  return COLOURS.find((name) => name.toLowerCase() === colourEn?.toLowerCase()) ?? null;
}
