/** Minutes to walk to the stop that can be chosen for the leave reminder. */
const CHOICES = [5, 10, 15, 20, 30];

/** What the server takes for a first booking. */
export const DEFAULT_WALK = 10;

/** With the one that is set, also when it was set elsewhere to something between. */
export function walkChoices(minutes: number): number[] {
  return CHOICES.includes(minutes) ? CHOICES : [...CHOICES, minutes].sort((a, b) => a - b);
}
