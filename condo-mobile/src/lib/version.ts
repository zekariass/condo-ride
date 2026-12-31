const parts = (version: string) => version.split('.').map((part) => parseInt(part, 10) || 0);

/** "0.9.2" is older than "0.10.0". */
export function isOlder(version: string, than: string): boolean {
  const [a, b] = [parts(version), parts(than)];
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    const difference = (a[i] ?? 0) - (b[i] ?? 0);
    if (difference !== 0) return difference < 0;
  }
  return false;
}
