/**
 * Sharing the vehicle's position while a trip runs (technical design §15): only from "ready" until the trip ends, and
 * always said on the screen. It goes on behind other apps and with the screen locked (background.ts). Points wait in
 * memory while there is no network and are sent together; closing the app loses them, which costs a piece of the trail
 * and nothing else.
 */
import type { LocationPoint } from '@/api/run-types';

const MOVING_MS = 15_000;
const STANDING_MS = 30_000;
const MOVED_M = 20;
const MAX_BATCH = 50;
/** Two hours of points; then the oldest go. */
const MAX_WAITING = 480;
const FRESH_MS = 60_000;
const CHECK_MS = 10_000;

/** `denied`: not allowed, or location is switched off on the phone. */
export type Sharing = 'off' | 'starting' | 'sharing' | 'denied';

export interface Fix {
  /** By the phone's clock, or that of the satellites. */
  timestamp?: number;
  coords: { latitude: number; longitude: number; accuracy: number | null; heading: number | null; speed: number | null };
}

export interface LocationPorts {
  now(): number;
  /** Several at once, oldest first, when the phone held them back. Null when it is not allowed. */
  watch(onFixes: (fixes: Fix[]) => void): Promise<{ remove(): void } | null>;
  /** One position now; null when the phone finds none. */
  locate(): Promise<Fix | null>;
  send(rideId: string, points: LocationPoint[]): Promise<'sent' | 'refused' | 'later'>;
  /** The server knows that the ride is running: nothing about it is still waiting in the queue. */
  mayRunOnServer(rideId: string): boolean;
}

const round = (value: number, digits: number) => Number(value.toFixed(digits));

function pointOf({ coords }: Fix, now: number): LocationPoint {
  // iOS writes −1 for "unknown".
  const known = (value: number | null) => value !== null && value >= 0;
  return {
    lat: round(coords.latitude, 6),
    lng: round(coords.longitude, 6),
    recordedAt: new Date(now).toISOString(),
    ...(known(coords.heading) ? { headingDeg: Math.round(coords.heading as number) % 360 } : {}),
    ...(known(coords.speed) ? { speedMps: round(coords.speed as number, 1) } : {}),
    ...(known(coords.accuracy) ? { accuracyM: Math.round(coords.accuracy as number) } : {}),
  };
}

export function metresBetween(a: { lat: number; lng: number }, b: { lat: number; lng: number }): number {
  const rad = Math.PI / 180;
  const x = (b.lng - a.lng) * rad * Math.cos(((a.lat + b.lat) / 2) * rad);
  const y = (b.lat - a.lat) * rad;
  return Math.hypot(x, y) * 6_371_000;
}

/** Every 15 s while moving, every 30 s while standing. */
export function worthKeeping(last: LocationPoint | undefined, next: LocationPoint): boolean {
  if (!last) return true;
  const passed = Date.parse(next.recordedAt) - Date.parse(last.recordedAt);
  return passed >= STANDING_MS || (passed >= MOVING_MS && metresBetween(last, next) >= MOVED_M);
}

export class LocationSharer {
  private rideId: string | null = null;
  private state: Sharing = 'off';
  private watching: { remove(): void } | null = null;
  private waiting: LocationPoint[] = [];
  private lastKept: LocationPoint | undefined;
  private lastFix: LocationPoint | undefined;
  private sending = false;
  private timer: ReturnType<typeof setInterval> | null = null;
  private round = 0;
  private listeners = new Set<() => void>();

  constructor(private readonly ports: LocationPorts) {}

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  sharing = (): Sharing => this.state;

  private show(state: Sharing): void {
    if (this.state === state) return;
    this.state = state;
    this.listeners.forEach((listener) => listener());
  }

  /** The trip to share for, or null to stop. Repeating it only tries again when it was not allowed before. */
  async share(rideId: string | null): Promise<void> {
    if (rideId === this.rideId && (this.state === 'sharing' || this.state === 'starting' || !rideId)) return;
    this.stop();
    if (!rideId) return;
    this.rideId = rideId;
    const round = this.round;
    this.show('starting');
    const watching = await this.ports.watch((fixes) => this.take(fixes, round)).catch(() => null);
    // Stopped, or another trip, while the phone was asked.
    if (this.round !== round) {
      watching?.remove();
      return;
    }
    this.watching = watching;
    this.show(watching ? 'sharing' : 'denied');
    if (watching) this.timer = setInterval(() => void this.check(round), CHECK_MS);
  }

  stop(): void {
    this.round++;
    if (this.timer) clearInterval(this.timer);
    this.timer = null;
    this.watching?.remove();
    this.watching = null;
    this.rideId = null;
    this.waiting = [];
    this.lastKept = undefined;
    this.lastFix = undefined;
    this.show('off');
  }

  /** For an action recorded now: where the vehicle was within the last minute. */
  recent(): { lat: number; lng: number } | undefined {
    const fix = this.lastFix;
    if (!fix || this.ports.now() - Date.parse(fix.recordedAt) > FRESH_MS) return undefined;
    return { lat: fix.lat, lng: fix.lng };
  }

  private take(fixes: Fix[], round: number): void {
    if (this.round !== round) return;
    const now = this.ports.now();
    const newest = fixes.at(-1)?.timestamp ?? 0;
    let kept = false;
    for (const fix of fixes) {
      // The newest is from now. Only how much older the others are is taken from the phone, whose clock may be wrong.
      const point = pointOf(fix, now - Math.max(0, newest - (fix.timestamp ?? newest)));
      this.lastFix = point;
      if (!worthKeeping(this.lastKept, point)) continue;
      this.lastKept = point;
      this.waiting = [...this.waiting, point].slice(-MAX_WAITING);
      kept = true;
    }
    if (kept) void this.flush();
  }

  /**
   * A phone that does not move may report nothing at all. The server would then take the position for stale and refuse
   * riders who want to join, so a standing vehicle asks for itself. Also sends again what did not get through.
   */
  private async check(round: number): Promise<void> {
    const due = !this.lastKept || this.ports.now() - Date.parse(this.lastKept.recordedAt) >= STANDING_MS;
    if (due) {
      const fix = await this.ports.locate().catch(() => null);
      if (fix) this.take([fix], round);
    }
    if (this.round === round) void this.flush();
  }

  async flush(): Promise<void> {
    const { rideId, round } = this;
    if (this.sending || !rideId || !this.ports.mayRunOnServer(rideId)) return;
    this.sending = true;
    try {
      while (this.round === round && this.waiting.length > 0) {
        const batch = this.waiting.slice(0, MAX_BATCH);
        const result = await this.ports.send(rideId, batch);
        if (this.round !== round || result === 'later') return;
        const gone = new Set(batch);
        this.waiting = this.waiting.filter((point) => !gone.has(point));
      }
    } finally {
      this.sending = false;
    }
  }
}
