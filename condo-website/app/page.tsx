/** W01 hero (Figma node 29:3). Stats, routes, driver and safety sections arrive with the full landing page (M7). */
export default function Home() {
  return (
    <section className="flex-1 bg-teal">
      <div className="mx-auto flex max-w-6xl flex-col gap-8 px-6 pt-16 pb-24">
        <h1 className="max-w-2xl text-4xl leading-tight font-bold tracking-tight text-white sm:text-6xl">
          Shared rides from your condo — on schedule.
        </h1>
        <p className="max-w-xl text-lg text-white/80">
          Book a seat on a fixed route at a set time. Get picked up at a nearby stop or your block, and ride with
          approved, verified drivers at a platform-set fare.
        </p>
        <div id="get-the-app" className="flex flex-col gap-2">
          <p className="text-base font-semibold text-white">The Condo Ride app is coming soon.</p>
          <p className="text-sm text-white/70">Booking happens in the app for Android and iPhone.</p>
        </div>
      </div>
    </section>
  );
}
