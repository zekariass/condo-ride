/**
 * One call for help on this phone (technical design §15.1). It is sent at once, with or without a position, and again every
 * few seconds until it has arrived: sending it twice is the same call. From then on, as long as the app is open and until the
 * person says that they are safe or the safety desk closes it, the phone tells where it is.
 */
import type { PhonePosition, Sos } from '@/api/safety';

const RETRY_MS = 5_000;
const TELL_MS = 10_000;
/** Without a network the phone may wait a minute before it says so. Nobody who needs help should look at a spinner that long. */
const ANSWER_MS = 8_000;
/** How long the call itself waits for a position. */
const QUICK_MS = 1_500;

/** `trying`: it did not get through yet. `refused`: it never will. `sent`: `sos` says how it is doing. */
export type SosPhase = 'none' | 'sending' | 'trying' | 'sent' | 'refused';

export interface SosState {
  rideId: string | null;
  phase: SosPhase;
  sos: Sos | null;
  /** The phone tells where it is; null until that is known. */
  located: boolean | null;
}

export interface SosPorts {
  /** Where the phone is, without asking whether it may know; null when it may not or does not know. */
  locate(): Promise<PhonePosition | null>;
  /** Asks the person if they were not asked before. */
  allowLocation(): Promise<boolean>;
  send(rideId: string, location: PhonePosition | null): Promise<Sos>;
  read(rideId: string): Promise<Sos | null>;
  moved(id: string, position: PhonePosition): Promise<Sos>;
  safe(id: string): Promise<Sos>;
  /** Sending it again cannot help. */
  isFinal(error: unknown): boolean;
}

const NONE: SosState = { rideId: null, phase: 'none', sos: null, located: null };

export const isOpen = (state: SosState) => state.phase === 'sent' && !!state.sos && !state.sos.safeAt;

function within<T>(ms: number, work: Promise<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('no answer in time')), ms);
    work.then(resolve, reject).finally(() => clearTimeout(timer));
  });
}

export class SosKeeper {
  private state = NONE;
  /** Whatever was started before a change of this number no longer counts. */
  private round = 0;
  private timer: ReturnType<typeof setTimeout> | null = null;
  private listeners = new Set<() => void>();

  constructor(private readonly ports: SosPorts) {}

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  now = (): SosState => this.state;

  private show(change: Partial<SosState>): void {
    this.state = { ...this.state, ...change };
    this.listeners.forEach((listener) => listener());
  }

  private startRound(): number {
    if (this.timer) clearTimeout(this.timer);
    this.timer = null;
    return ++this.round;
  }

  private later(ms: number, round: number, work: () => Promise<void>): void {
    this.timer = setTimeout(() => {
      if (this.round === round) void work();
    }, ms);
  }

  call(rideId: string): void {
    const { phase } = this.state;
    if (this.state.rideId === rideId && (phase === 'sending' || phase === 'trying')) return;
    const round = this.startRound();
    this.show({ ...NONE, rideId, phase: 'sending' });
    void this.attempt(rideId, round);
  }

  private async attempt(rideId: string, round: number): Promise<void> {
    const location = await within(QUICK_MS, this.ports.locate()).catch(() => null);
    if (this.round !== round) return;
    try {
      const sos = await within(ANSWER_MS, this.ports.send(rideId, location));
      if (this.round !== round) return;
      this.follow(rideId, sos);
    } catch (error) {
      if (this.round !== round) return;
      if (this.ports.isFinal(error)) return this.show({ phase: 'refused' });
      this.show({ phase: 'trying' });
      this.later(RETRY_MS, round, () => this.attempt(rideId, round));
      return;
    }
    // Only now: the question of the phone must not stand between a person and their call.
    const allowed = await this.ports.allowLocation().catch(() => false);
    if (this.round !== round || !isOpen(this.state)) return;
    if (!allowed) return this.show({ located: false });
    if (this.timer) clearTimeout(this.timer);
    await this.tell(round);
  }

  /** Before it got through. An attempt whose answer was lost may have: whoever looks asks again (`refresh`). */
  stopTrying(): void {
    if (this.state.phase !== 'trying' && this.state.phase !== 'sending') return;
    this.startRound();
    this.show(NONE);
  }

  private follow(rideId: string, sos: Sos): void {
    const round = this.round;
    if (sos.closed) {
      this.startRound();
      return this.show(NONE);
    }
    this.show({ rideId, phase: 'sent', sos });
    if (this.timer) clearTimeout(this.timer);
    if (!sos.safeAt) this.later(TELL_MS, round, () => this.tell(round));
  }

  /** Where the phone is, or if it does not know, only how the call is doing. */
  private async tell(round: number): Promise<void> {
    const { rideId, sos } = this.state;
    if (!rideId || !sos) return;
    const position = await within(ANSWER_MS, this.ports.locate()).catch(() => null);
    if (this.round !== round) return;
    this.show({ located: position !== null });
    try {
      const answer = await within(ANSWER_MS, position ? this.ports.moved(sos.id, position) : this.ports.read(rideId));
      if (this.round !== round) return;
      if (!answer) return this.clear();
      this.follow(rideId, answer);
    } catch {
      if (this.round === round) this.later(TELL_MS, round, () => this.tell(round));
    }
  }

  /** A screen of this ride is looked at: the call may have been made before the app was closed, or be over by now. */
  async refresh(rideId: string): Promise<void> {
    const { phase } = this.state;
    if (phase === 'sending' || phase === 'trying') return;
    const round = this.round;
    const sos = await this.ports.read(rideId).catch(() => undefined);
    if (sos === undefined || this.round !== round) return;
    if (sos) {
      this.startRound();
      this.follow(rideId, sos);
      // Goes on telling at once, not in ten seconds.
      if (isOpen(this.state)) {
        if (this.timer) clearTimeout(this.timer);
        await this.tell(this.round);
      }
    } else if (this.state.rideId === rideId && phase === 'sent') this.clear();
  }

  /** Throws when it did not get through. */
  async safe(): Promise<void> {
    const { rideId, sos } = this.state;
    if (!rideId || !sos) return;
    const answer = await this.ports.safe(sos.id);
    this.startRound();
    this.follow(rideId, answer);
  }

  /** Signed out, or over. */
  clear(): void {
    this.startRound();
    this.show(NONE);
  }
}
