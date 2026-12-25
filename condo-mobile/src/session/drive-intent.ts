/** "I want to drive" on the welcome screen, remembered through sign-in (in memory: it only matters right now). */
let wanted = false;

export const driveIntent = {
  set(value: boolean): void {
    wanted = value;
  },
  /** True once after sign-in, then forgotten. */
  take(): boolean {
    const value = wanted;
    wanted = false;
    return value;
  },
};
