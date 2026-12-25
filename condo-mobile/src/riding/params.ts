/** Searches travel between screens as one link parameter, so a link or a restored screen has all of it. */
import { newSearch, type RideSearch } from './search';

export function toParam(search: RideSearch): string {
  return JSON.stringify(search);
}

/** Missing or broken parts fall back to a new search. */
export function fromParam(param: string | undefined, now: Date): RideSearch {
  const fresh = newSearch(now);
  if (!param) return fresh;
  try {
    const search = { ...fresh, ...(JSON.parse(param) as Partial<RideSearch>) };
    // A day that has passed since the search was made.
    return search.date < fresh.date ? { ...search, date: fresh.date } : search;
  } catch {
    return fresh;
  }
}
