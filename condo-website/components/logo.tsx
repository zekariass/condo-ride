/** `on`: what is behind it. On teal the mark stands bare; elsewhere it brings its own teal tile, as in app/icon.svg. */
export function Logo({ on = "white" }: { on?: "teal" | "night" | "white" }) {
  return (
    <span className="flex items-center gap-3">
      <Mark bare={on === "teal"} />
      <span className={`text-lg font-semibold ${on === "white" ? "text-ink" : "text-white"}`}>Condo Ride</span>
    </span>
  );
}

function Mark({ bare }: { bare: boolean }) {
  return (
    <svg viewBox={bare ? "35 35 120 120" : "0 0 190 190"} className="size-9 shrink-0" aria-hidden>
      {bare ? null : <rect width="190" height="190" rx="42.5" className="fill-teal" />}
      <path d="M124.3 61.8C107.6 46.2 83.3 47.3 66.6 60.6C45.6 77.3 45.6 109.4 64.4 127.1C81 143.8 107.6 144.9 124.3 128.3" fill="none" stroke="#fff" strokeWidth="22.6" strokeLinecap="round" />
      <path d="M114.3 90.6L118.7 82.8C119.5 81.3 120.9 80.6 123.2 80.6H134.2C136.5 80.6 138.3 81.7 139.8 83.9L144.2 90.6H146.4C149.4 90.6 150.9 92 150.9 95V100.5C150.9 102.8 149.8 103.9 147.5 103.9H114.3C112.1 103.9 111 102.8 111 100.5V95C111 92.8 112.1 91.3 114.3 90.6ZM119.8 90.6H138.7L135.3 86.1C134.6 85.4 133.5 85 132 85H124.3C123.5 85 122.8 85.8 122 87.2L119.8 90.6Z" className="fill-amber" fillRule="evenodd" />
      <circle cx="119.8" cy="103.9" r="4.4" fill="#fff" />
      <circle cx="142" cy="103.9" r="4.4" fill="#fff" />
    </svg>
  );
}
