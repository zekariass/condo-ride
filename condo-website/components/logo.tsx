export function Logo({ tone = "light" }: { tone?: "light" | "dark" }) {
  return (
    <span className="flex items-center gap-3">
      <span className="flex size-9 items-center justify-center rounded-lg bg-amber text-lg font-bold text-ink" aria-hidden>
        C
      </span>
      <span className={`text-lg font-semibold ${tone === "light" ? "text-white" : "text-ink"}`}>Condo Ride</span>
    </span>
  );
}
