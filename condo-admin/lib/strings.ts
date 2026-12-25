/**
 * Every user-facing string of the admin console. English only in M1; keep new copy here so a later
 * translation pass has one file to work from.
 */
import type { DirectionType, PlaceAlias, PlaceStatus, PlaceType, Problem, RouteStatus } from "./api-types";
import type { DocumentStatus, DocumentType, DriverStatus, OperatorType, VehicleStatus } from "./api-types-m2";

export const t = {
  common: {
    retry: "Try again",
    cancel: "Cancel",
    save: "Save",
    saving: "Saving…",
    loading: "Loading…",
    none: "None",
    remove: "Remove",
    moveUp: "Move up",
    moveDown: "Move down",
    addisTime: "Addis Ababa time (EAT, UTC+3)",
  },
  auth: {
    footer: "Staff only · Every sign-in and change is recorded in the audit log",
    brand: "Condo Ride",
    brandSub: "Admin console",
    signIn: {
      title: "Staff sign-in",
      subtitle: "Use your Condo Ride staff email and password. Next, you confirm with your authenticator app.",
      email: "Email",
      emailPlaceholder: "name@condoride.et",
      password: "Password",
      passwordPlaceholder: "Enter your password",
      submit: "Continue",
      submitting: "Checking…",
      help: "Forgot your password? Ask a console administrator to reset it.",
      expired: "Your session ended. Sign in again.",
      mfaExpired: "This sign-in attempt has expired. Sign in again with your email and password.",
      signedOut: "You are signed out.",
      tryAgainIn: (s: string) => `Try again in ${s}`,
      required: "Enter your email and password.",
    },
    enrol: {
      title: "Set up two-step verification",
      subtitle:
        "Staff accounts need an authenticator app, such as Google Authenticator, Microsoft Authenticator or 1Password.",
      step1: "Scan this QR code with the app",
      qrAlt: "QR code for your authenticator app",
      manual: "Can't scan it? Enter this key instead:",
      copy: "Copy",
      copied: "Copied",
      step2: "Enter the 6-digit code the app shows",
      submit: "Confirm and sign in",
      submitting: "Confirming…",
      back: "Back to sign-in",
      loadingSecret: "Preparing your setup key…",
    },
    verify: {
      title: "Two-step verification",
      subtitle: (email: string | null) =>
        email
          ? `Enter the 6-digit code from your authenticator app for ${email}.`
          : "Enter the 6-digit code from your authenticator app.",
      submit: "Verify",
      submitting: "Verifying…",
      help: "Codes change every 30 seconds.",
      otherAccount: "Use a different account",
      back: "Back to sign-in",
    },
    code: {
      label: "6-digit code",
      incomplete: "Enter all 6 digits.",
      enrolMismatch: (left: number | undefined) =>
        `That code didn't match. Check the time on your phone and try the newest code.${left != null ? ` ${left} attempt${left === 1 ? "" : "s"} left.` : ""}`,
      locked: (wait: string) => `Too many incorrect codes. Sign-in is locked for ${wait}. Ask a console administrator if you are locked out.`,
    },
    rateLimited: (wait: string) => `Too many sign-in attempts. Try again in ${wait}.`,
  },
  staff: {
    signOut: "Sign out",
    unavailable: "Staff profile unavailable",
    changePassword: "Change password",
  },
  routes: {
    title: "Routes & stops",
    subtitle: "Directional routes, ordered stops, pickup zones and service hours. Fares are set by the platform.",
    newRoute: "New route",
    listLabel: "Routes",
    filterAll: "All statuses",
    emptyList: "No routes yet. Create the first one.",
    emptyFiltered: "No routes with this status.",
    selectPrompt: "Select a route to edit its stops, map and service hours.",
    stopsKm: (stops: number, km: string | null) => (km ? `${stops} stops · ${km}` : `${stops} stops`),
    notFound: "This route does not exist, or you cannot see it.",
    create: {
      title: "New route",
      subtitle: "A route goes one way. Create the return as its own route, then link the two.",
      code: "Code",
      codeHint: "Capital letters, digits and dashes, 2–20 characters, for example R-12. Use R-12R for its return.",
      codeInvalid: "Use 2–20 capital letters, digits or dashes, starting with a letter or digit.",
      nameEn: "Name (English)",
      nameAm: "Name (Amharic)",
      community: "Origin community",
      direction: "Direction",
      submit: "Create route",
      submitting: "Creating…",
      noCommunities: "No communities exist yet. A community is needed before a route can be created.",
    },
    map: {
      label: "Route map",
      loading: "Loading map…",
      unavailable: "The map could not load. Stops and totals below are still correct.",
      pickupRadius: (m: number) => `Pickup zone ${m} m`,
    },
    stops: {
      title: "Stops",
      empty: "No stops yet. Add the first stop with the search below.",
      add: "Add stop",
      searchPlaceholder: "Search places, for example Megenagna",
      searching: "Searching…",
      noResults: "No places match.",
      alreadyAdded: "Already on this route",
      pickup: "Pickup",
      dropoff: "Drop-off",
      drag: "Drag to reorder",
      save: "Save as new version",
      saving: "Saving version…",
      saved: (v: number) => `Saved as version ${v}.`,
      unsaved: "Unsaved changes",
      reset: "Discard changes",
      minStops: "A route needs at least 2 stops.",
      firstPickup: "The first stop must allow pickup.",
      lastDropoff: "The last stop must allow drop-off.",
      bothOff: "Allow pickup, drop-off or both.",
      version: (v: number, from: string) => `Version ${v} · effective ${from}`,
      noVersion: "No saved version yet",
      previewing: "Updating line…",
      previewFailed: "The line could not be drawn. You can still save.",
      zone: (m: number) => `${m} m zone`,
      offsetCol: "Typical time from the first stop",
    },
    totals: {
      distance: "Distance",
      duration: "Typical duration",
      straightLine: "Straight-line estimate",
      straightLineHelp:
        "The road router was unavailable, so distance and times are straight-line estimates. Save again later to get road distances.",
      osrm: "Road distance (OSRM)",
    },
    settings: {
      title: "Route settings",
      code: "Code",
      nameEn: "Name (English)",
      nameAm: "Name (Amharic)",
      direction: "Direction",
      save: "Save details",
      saved: "Details saved.",
    },
    status: {
      title: "Status",
      activate: "Activate",
      resume: "Resume",
      pause: "Pause",
      retire: "Retire",
      confirmRetire: "Retire this route? Drivers can no longer publish rides on it. This cannot be undone.",
      needsVersion: "Save a stop list before activating.",
    },
    reverse: {
      title: "Return route",
      help: "Link the route that runs the other way, so passengers can book the return.",
      select: "Return route",
      save: "Save link",
      saved: "Return route saved.",
    },
    hours: {
      title: "Service hours",
      help: "When drivers may run this route. Times are Addis Ababa local time.",
      addRange: "Add hours",
      closed: "No service",
      copyWeekdays: "Copy Monday to Tue–Fri",
      save: "Save service hours",
      saved: "Service hours saved.",
      invalidRange: "End must be after start.",
      overlap: "Time ranges overlap.",
      from: "From",
      to: "To",
    },
    versions: {
      title: "Versions",
      empty: "No versions yet. Save the stops to create version 1.",
      version: (n: number) => `Version ${n}`,
      current: "Current",
      scheduled: "Scheduled",
      effective: (when: string) => `From ${when} (Addis Ababa)`,
      stops: (n: number) => `${n} stop${n === 1 ? "" : "s"}`,
    },
    pricing: {
      title: "Pricing",
      body: "Fares (minimum plus distance, or a fixed fare per route) are wired in M3. Drivers never set fares.",
    },
  },
  places: {
    title: "Places",
    subtitle: "Hubs, landmarks, destinations and stops that routes are built from. Pickup needs a compliance check first.",
    newPlace: "New place",
    backToList: "Places",
    search: "Search",
    searchPlaceholder: "Search English, Amharic or Latin spelling",
    filters: {
      type: "Type",
      allTypes: "All types",
      community: "Community",
      allCommunities: "All communities",
      status: "Status",
      allStatuses: "All statuses",
      clear: "Clear filters",
    },
    showing: (n: number, more: boolean) => `Showing ${n}${more ? "+" : ""} place${n === 1 ? "" : "s"}, by English name`,
    loadMore: "Load more",
    loadingMore: "Loading…",
    empty: "No places yet. Add the first hub or landmark.",
    emptyFiltered: "No places match. Try another spelling or clear the filters.",
    notFound: "This place does not exist, or you cannot see it.",
    badges: {
      pickup: "Pickup",
      checkNeeded: "Check needed",
      dropoffOnly: "Drop-off only",
    },
    map: {
      title: (n: number) => `Map · ${n} place${n === 1 ? "" : "s"}`,
      legendPickup: "Pickup allowed",
      legendCheck: "Check needed",
      legendDropoff: "Drop-off only",
      hint: "Click a pin to open the place. The map shows the places loaded in the list.",
      label: "Places map",
    },
    details: {
      title: "Details",
      type: "Type",
      community: "Community",
      cityWide: "City-wide",
      status: "Status",
      nameEn: "Name (English)",
      nameAm: "Name (Amharic)",
      instructionsEn: "Instructions (English)",
      instructionsAm: "Instructions (Amharic)",
      instructionsHint: "Where exactly to wait. Up to 500 characters.",
      optional: "Optional",
      subcity: "Subcity",
      woreda: "Woreda",
      audit: "Riders see the name and instructions in their language. Every change is recorded in the audit log.",
      required: "Required.",
      tooLong: (n: number) => `At most ${n} characters.`,
      noAngle: "Do not use < or >.",
      save: "Save changes",
      create: "Create place",
      creating: "Creating…",
      discard: "Discard",
      saved: "Saved.",
      unsaved: "Unsaved changes",
      createHint: "New places start without pickup. Record the compliance check on the next screen, then allow pickup.",
      dropoff: "Allow drop-off",
    },
    location: {
      title: "Location",
      lat: "Latitude",
      lng: "Longitude",
      hint: "Click the map or drag the pin. Coordinates are WGS 84; Addis Ababa is near 9.0° N, 38.75° E.",
      pickHint: "Click the map to place the pin",
      dragHint: "Drag the pin or click the map",
      moved: "Pin moved · unsaved",
      invalid: "Enter a latitude from -90 to 90 and a longitude from -180 to 180.",
      required: "Set the location on the map.",
    },
    pickup: {
      title: "Pickup",
      allowed: "Pickup allowed",
      checkNeeded: "Check needed",
      off: "Pickup off",
      why: "Pickup stays off until a staff member records a compliance check: the spot must be legal and safe for a car to stop and wait. Drop-off works without it.",
      step1: "Created without pickup",
      step2: "Record the compliance check",
      step2Sub: "An audited statement under your name.",
      step3: "Allow pickup",
      step3Sub: "Then add it as a pickup stop in Routes & stops.",
      record: "Record compliance check…",
      checkedAt: (when: string) => `Compliance check recorded ${when} (Addis Ababa).`,
      allowPickup: "Allow pickup",
      allowDropoff: "Allow drop-off",
      savedNow: "Toggles save straight away. Add the place as a pickup stop in Routes & stops.",
      needsOne: "A place must allow pickup or drop-off.",
    },
    confirm: {
      title: (name: string) => `Record compliance check · ${name}`,
      body: "You are stating that you checked this spot, in person or on current imagery, and that a car can legally and safely stop and wait there. The check is saved with your name and the time, and it cannot be undone.",
      note: "Note (optional)",
      notePlaceholder: "What you checked, when, and anything drivers should know.",
      noteHint: "Up to 500 characters. Goes into the audit log.",
      statement: "I checked this place myself and confirm it is legal and safe for pickups.",
      submit: "Record check",
      submitting: "Recording…",
    },
    aliases: {
      title: "Aliases",
      hint: "Search finds these too",
      alias: "Alias",
      lang: "Language",
      add: "Add alias",
      save: "Save aliases",
      replaceNote: "Saving replaces the whole list.",
      empty: "No aliases. Add local or older names people search for.",
      saved: "Aliases saved.",
      duplicate: "Repeated alias.",
    },
    created: "Place created. Record the compliance check before allowing pickup.",
    noMatchCreate: "Create a new place",
    noMatchHint: "Opens in a new tab, so your unsaved stops stay here. Search again once it is saved.",
  },
  verification: {
    needsRole: (roles: string) => `Needs the ${roles} role`,
    readOnlyBody: (have: string) =>
      `Approving, rejecting and requesting changes need the Verification officer role. You have ${have}, so you can read applications and suspend or reinstate drivers and vehicles.`,
    noAccessTitle: "Driver and vehicle records need another role",
    noAccessBody: "Ask for the Verification officer or Operations manager role. Platform admin manages staff and settings, not drivers.",
    reasonRequired: "Enter a reason.",
    noteRequired: "Enter a note for the driver.",
    reasonLabel: "Reason (required)",
    driverSees: "The driver sees this exact text.",
  },
  drivers: {
    title: "Driver approvals",
    subtitle: "Applications, document checks and approvals. Oldest submitted first.",
    all: "All",
    search: "Search name, phone or plate",
    empty: "No drivers in this list.",
    emptySearch: "No drivers match this search.",
    loadMore: "Load more",
    loadingMore: "Loading…",
    showing: (n: number) => `Showing ${n} driver${n === 1 ? "" : "s"}`,
    col: { driver: "Driver", operator: "Operator type", vehicle: "Vehicle", documents: "Documents", submitted: "Submitted", status: "Status" },
    docsOf: (a: number, b: number) => `${a} of ${b}`,
    noVehicle: "No vehicle yet",
    notSubmitted: "Not submitted",
    back: "Drivers",
    notFound: "This driver doesn't exist, or you don't have access.",
    actions: {
      startReview: "Start review",
      requestChanges: "Request changes",
      approve: "Approve driver",
      reject: "Reject",
      suspend: "Suspend",
      reinstate: "Reinstate driver",
    },
    blockersTitle: "Approve driver is off until these are resolved",
    approvable: "Every check has passed. You can approve this driver.",
    reviewFirst: "Start the review to decide on this application and its documents.",
    suspendedBanner: (when: string | null) => (when ? `Suspended ${when}` : "Suspended"),
    suspendedReason: (reason: string) => `Reason: ${reason}`,
    suspendedNote: "The driver can't publish rides or take bookings while suspended. Reinstating returns the driver to Approved.",
    expiredReason: (types: string) => `A required document expired: ${types}.`,
    rejectedBanner: "This application was rejected. The driver can't apply again with it.",
    changesBanner: "Waiting for the driver to send the changes you asked for.",
    application: "Application",
    field: {
      status: "Status",
      operator: "Operator type",
      licenceGrade: "Licence grade",
      phone: "Phone",
      submitted: "Submitted",
      approved: "Approved",
      documents: "Documents",
    },
    lastNote: "Last note to the driver",
    history: "History",
    noHistory: "No changes yet.",
    byDriver: "By the driver",
    bySystem: "Automatically",
    byStaff: "Staff",
    driverDocs: "Driver documents",
    approvedCount: (a: number, b: number) => `${a} of ${b} approved`,
    vehicleDocs: "Vehicle documents",
    noVehicles: "The driver hasn't added a vehicle yet.",
    dialog: {
      startReview: {
        title: (name: string) => `Start review · ${name}`,
        body: "The application moves to Under review with your name. The driver can't change it while you review.",
        confirm: "Start review",
      },
      requestChanges: {
        title: (name: string) => `Request changes · ${name}`,
        body: "The application goes back to the driver, who fixes what you describe and submits again.",
        label: "Note to the driver (required)",
        hint: "The driver sees this exact text. Up to 1,000 characters.",
        confirm: "Send request",
      },
      approve: {
        title: (name: string) => `Approve driver · ${name}`,
        body: "The driver can publish rides once a vehicle is approved too. This is recorded with your name.",
        confirm: "Approve driver",
      },
      reject: {
        title: (name: string) => `Reject application · ${name}`,
        body: "Rejecting ends this application. Use Request changes if the driver can fix the problem.",
        hint: "The driver sees this reason.",
        confirm: "Reject application",
      },
      suspend: {
        title: (name: string) => `Suspend driver · ${name}`,
        body: "The driver can't publish rides or take new bookings until reinstated.",
        hint: "Recorded with your name. The driver sees this reason.",
        confirm: "Suspend driver",
      },
      reinstate: {
        title: (name: string) => `Reinstate driver · ${name}`,
        body: "The driver returns to Approved and can publish rides again if every document is still valid.",
        confirm: "Reinstate driver",
      },
    },
  },
  documents: {
    col: { document: "Document", number: "Number", expires: "Expires", status: "Status", reviewed: "Reviewed" },
    view: "View",
    review: "Review",
    notUploaded: "Not uploaded",
    optional: "Optional",
    notNeeded: "Not needed",
    renewal: "Renewal: the approved one stays in force until you decide on this one.",
    recheck: "Check again: the vehicle's details changed after this was approved.",
    viewerTitle: (type: string, name: string) => `${type} · ${name}`,
    zoomIn: "Zoom in",
    zoomOut: "Zoom out",
    rotateLeft: "Rotate left",
    rotateRight: "Rotate right",
    fit: "Fit",
    opening: "Opening the document…",
    openFailed: "The document could not be opened.",
    linkExpired: "The link expired. Reopen the document.",
    reopen: "Reopen",
    signedNote: "Opened through a signed link that expires in 5 minutes. Opening a document is recorded.",
    pdfTitle: "PDF document",
    details: { driver: "Driver", number: "Number", uploaded: "Uploaded", file: "File", reviewed: "Reviewed", rejection: "Rejection reason" },
    expiresOn: (required: boolean) => `Expires on${required ? " (required)" : ""}`,
    expiresHint: (entered: string | null) =>
      entered
        ? `The driver entered ${entered}. Check it against the document and correct it if it is wrong.`
        : "Enter the expiry date printed on the document.",
    expiryRequired: "Enter the expiry date from the document.",
    approve: "Approve document",
    rejectLabel: "Reason for rejecting",
    rejectHint: "The driver sees this and uploads a new one.",
    reject: "Reject document",
    cantDecide: "This document can't be decided now.",
    decided: "Saved.",
    close: "Close",
    fileKind: (contentType: string) =>
      contentType === "application/pdf" ? "PDF" : contentType === "image/png" ? "PNG image" : contentType === "image/jpeg" ? "JPEG image" : contentType,
  },
  vehicles: {
    title: "Vehicles",
    subtitle: "Every registered vehicle, its documents and the drivers who may use it.",
    all: "All",
    search: "Search plate, make or model",
    empty: "No vehicles in this list.",
    emptySearch: "No vehicles match this search.",
    showing: (n: number) => `Showing ${n} vehicle${n === 1 ? "" : "s"}`,
    col: { plate: "Plate", vehicle: "Vehicle", category: "Category", seats: "Seats", status: "Status", drivers: "Drivers", added: "Added" },
    details: "Details",
    field: {
      make: "Make",
      model: "Model",
      year: "Model year",
      colour: "Colour",
      category: "Category",
      relation: "Relation",
      plate: "Plate (code · region · number)",
      seats: "Passenger seats",
      status: "Status",
      added: "Added",
      note: "Review note",
      suspensionReason: "Suspension reason",
    },
    drivers: "Drivers",
    noDrivers: "No drivers linked.",
    openDriver: "Open driver",
    notFound: "This vehicle doesn't exist, or you don't have access.",
    back: "Vehicles",
    documentsVia: "Documents are reviewed on the driver's page.",
    help: "Suspending stops every driver from using this vehicle for new rides. Reinstating returns it to Approved. Both need a Verification officer or Operations manager and are recorded with your name.",
    seats: "Passenger seats",
    seatsHint: "Seats you checked on the inspection, not counting the driver.",
    seatsInvalid: "Enter the number of passenger seats (1–60).",
    approve: "Approve vehicle",
    reject: "Reject vehicle",
    suspend: "Suspend vehicle",
    reinstate: "Reinstate vehicle",
    open: "Open vehicle",
    approveFirst: "Approve every required vehicle document first.",
    approvedFor: (n: number) => `Approved for ${n} passenger seat${n === 1 ? "" : "s"}`,
    recheck: "Documents approved before the vehicle's details last changed are back to pending and need checking again.",
    link: "Link a driver",
    linkTitle: "Link a second driver",
    linkBody: "The linked driver may drive this vehicle as an authorised driver once they upload the owner's authorisation and it is approved.",
    driverId: "Driver ID",
    driverIdHint: "Copy it from the driver's page address (/drivers/…).",
    driverIdInvalid: "Enter the driver's ID.",
    linkConfirm: "Link driver",
    revoke: "Unlink",
    revokeTitle: "Unlink driver",
    revokeBody: "The driver can no longer use this vehicle for new rides.",
    revokeConfirm: "Unlink driver",
    relation: { OWNER: "Owner", AUTHORISED_DRIVER: "Authorised driver" },
    driverLink: { ACTIVE: "Active", REVOKED: "Unlinked" },
    dialog: {
      approve: (plate: string) => `Approve vehicle · ${plate}`,
      approveBody: "Passengers can book up to this many seats on rides with this vehicle.",
      reject: (plate: string) => `Reject vehicle · ${plate}`,
      rejectBody: "The driver sees the reason and can edit the vehicle, which sends it back for review.",
      suspend: (plate: string) => `Suspend vehicle · ${plate}`,
      suspendBody: "No driver can use this vehicle for new rides until it is reinstated.",
      reinstate: (plate: string) => `Reinstate vehicle · ${plate}`,
      reinstateBody: "The vehicle returns to Approved.",
    },
  },
  staffAdmin: {
    title: "Staff",
    subtitle: "Staff accounts, roles, sign-in security. Only Platform admins see this page.",
    breadcrumb: "Settings",
    add: "Add staff member",
    search: "Search name or email",
    all: "All",
    active: "Active",
    disabled: "Disabled",
    you: "You",
    empty: "No staff match.",
    col: { name: "Name", email: "Email", roles: "Roles", mfa: "Authenticator", status: "Status", lastSignIn: "Last sign-in" },
    mfaSet: "Set up",
    mfaNotSet: "Not set up",
    never: "Never",
    footer: "Every change is recorded in the audit log.",
    noRole: "No role",
    needsAdmin: "Staff accounts need the Platform admin role",
    needsAdminBody: "Ask a Platform admin to change staff accounts or roles.",
    roles: "Roles",
    rolesHint: "Tick every role this person needs. A community role only covers that community.",
    allCommunities: "All communities",
    saveRoles: "Save roles",
    discard: "Discard",
    savesSignOut: (name: string) => `Saving signs ${name} out of every session.`,
    rolesSaved: "Roles saved. They are signed out everywhere.",
    atLeastOneRole: "Choose at least one role.",
    account: "Account",
    security: "Security",
    field: { email: "Email", status: "Status", mfa: "Authenticator", lastSignIn: "Last sign-in" },
    ownTitle: "This is your account",
    ownBody: "You can't change your own roles or disable yourself, or reset your own password or authenticator here. Ask another Platform admin. To change your password, use Change password.",
    actions: {
      revoke: { title: "Revoke sessions", sub: "Signs them out on every device.", button: "Revoke", done: "Signed out everywhere." },
      resetMfa: { title: "Reset authenticator", sub: "They set up a new authenticator app at the next sign-in.", button: "Reset MFA", done: "Authenticator reset. They set up a new one at the next sign-in." },
      resetPassword: { title: "Reset password", sub: "Makes a new temporary password, shown once.", button: "Reset password" },
      disable: { title: "Disable account", sub: "They can't sign in until enabled again.", button: "Disable", done: "Account disabled." },
      enable: { title: "Enable account", sub: "They can sign in again.", button: "Enable", done: "Account enabled." },
    },
    confirm: {
      revoke: (name: string) => `Revoke every session of ${name}?`,
      resetMfa: (name: string) => `Reset the authenticator of ${name}?`,
      resetPassword: (name: string) => `Reset the password of ${name}?`,
      disable: (name: string) => `Disable ${name}?`,
      enable: (name: string) => `Enable ${name}?`,
      signsOut: "This also signs them out everywhere.",
    },
    create: {
      title: "Add staff member",
      fullName: "Full name",
      email: "Work email",
      roles: "Roles (at least one)",
      hint: "You'll see a temporary password once, on the next screen.",
      submit: "Create and show password",
      submitting: "Creating…",
      required: "Enter a name and a work email.",
    },
    temp: {
      title: (name: string) => `Temporary password · ${name}`,
      shownOnce: "Shown once",
      shownOnceBody: (name: string) =>
        `Copy it now and give it to ${name} in person or by phone. It isn't stored anywhere you can see it again; reset the password to make a new one.`,
      body: (name: string) => `${name} must change it at the next sign-in, after setting up the authenticator app if needed.`,
      resetBody: "Their other sessions were signed out.",
      copy: "Copy",
      copied: "Copied to the clipboard",
      done: "Done, I've copied it",
    },
  },
  password: {
    title: "Choose a new password",
    forcedSubtitle: "You signed in with a temporary password. Choose your own to continue. This signs you out everywhere else.",
    subtitle: "Change the password you sign in with. This signs you out everywhere else.",
    current: "Current password",
    currentTemp: "Temporary password",
    next: "New password",
    nextHint: "At least 12 characters. Don't reuse the temporary one.",
    confirm: "Confirm new password",
    submit: "Save and continue",
    submitting: "Saving…",
    tooShort: "Use at least 12 characters.",
    mismatch: "The two new passwords don't match.",
    same: "Choose a password different from the current one.",
    required: "Enter your current password.",
    signedInAs: (email: string) => `Signed in as ${email}`,
    signOut: "Sign out",
    back: "Back to the console",
    menu: "Change password",
  },
  settings: {
    title: "Settings",
    subtitle: "Staff accounts and your own sign-in.",
    staffCard: "Staff accounts and roles",
    staffSub: "Add staff, change roles, reset passwords and authenticators.",
    passwordCard: "Change your password",
    passwordSub: "Choose a new password for your own account.",
  },
  errors: {
    loadFailed: "This could not be loaded.",
    unexpected: "Something went wrong.",
  },
} as const;

export const DIRECTION_LABEL: Record<DirectionType, string> = {
  OUTBOUND: "Outbound",
  RETURN: "Return",
  OTHER: "Other",
};

export const STATUS_LABEL: Record<RouteStatus, string> = {
  DRAFT: "Draft",
  ACTIVE: "Active",
  PAUSED: "Paused",
  RETIRED: "Retired",
};

export const PLACE_TYPE_LABEL: Record<PlaceType, string> = {
  HUB: "Hub",
  LANDMARK: "Landmark",
  DESTINATION: "Destination",
  STOP: "Stop",
};

export const PLACE_STATUS_LABEL: Record<PlaceStatus, string> = {
  DRAFT: "Draft",
  ACTIVE: "Active",
  SUSPENDED: "Suspended",
  RETIRED: "Retired",
};

export const DRIVER_STATUS_LABEL: Record<DriverStatus, string> = {
  APPLICANT: "Applicant",
  SUBMITTED: "Submitted",
  UNDER_REVIEW: "Under review",
  CHANGES_REQUESTED: "Changes requested",
  APPROVED: "Approved",
  REJECTED: "Rejected",
  SUSPENDED: "Suspended",
  DEACTIVATED: "Deactivated",
};

export const VEHICLE_STATUS_LABEL: Record<VehicleStatus, string> = {
  PENDING: "Pending",
  APPROVED: "Approved",
  REJECTED: "Rejected",
  SUSPENDED: "Suspended",
  RETIRED: "Retired",
};

export const OPERATOR_TYPE_LABEL: Record<OperatorType, string> = {
  LICENSED_RIDE_HAILING_CAR: "Licensed ride-hailing car",
  CONTRACT_MINIBUS: "Contract minibus",
  TAXI: "Taxi",
  PRIVATE_CAR: "Private car",
};

/** operatorType is a plain string in the API schema: unknown codes show as they are. */
export function operatorLabel(code: string): string {
  return OPERATOR_TYPE_LABEL[code as OperatorType] ?? code;
}

export const DOCUMENT_TYPE_LABEL: Record<DocumentType, string> = {
  PHOTO: "Driver photo",
  NATIONAL_ID: "National ID (Fayda)",
  DRIVING_LICENCE: "Driving licence",
  OPERATING_LICENCE: "Operating licence",
  LIBRE: "Libre (ownership)",
  BOLO_INSPECTION: "Bolo inspection",
  THIRD_PARTY_INSURANCE: "Third-party insurance",
  VEHICLE_PHOTO: "Vehicle photo",
  OWNER_AUTHORISATION: "Owner's authorisation",
};

export const DOCUMENT_STATUS_LABEL: Record<DocumentStatus, string> = {
  AWAITING_UPLOAD: "Awaiting upload",
  PENDING: "Pending review",
  APPROVED: "Approved",
  REJECTED: "Rejected",
  EXPIRED: "Expired",
  SUPERSEDED: "Replaced",
};

/** Suspension reasons from the expiry job read `DOCUMENT_EXPIRED: DRIVING_LICENCE, BOLO_INSPECTION`; staff reasons are free text. */
export function describeReason(reason: string): string {
  const m = /^DOCUMENT_EXPIRED:\s*(.*)$/.exec(reason.trim());
  if (!m) return reason;
  const types = m[1]
    .split(",")
    .map((x) => x.trim())
    .filter(Boolean)
    .map((x) => DOCUMENT_TYPE_LABEL[x as DocumentType] ?? x);
  return t.drivers.expiredReason(types.join(", ") || "unknown");
}

export const ALIAS_LANG_LABEL: Record<PlaceAlias["lang"], string> = {
  en: "English",
  am: "Amharic",
  "am-Latn": "Amharic in Latin letters",
};

/** ISO weekday (1 = Monday). */
export const WEEKDAYS: { value: number; short: string; long: string }[] = [
  { value: 1, short: "Mon", long: "Monday" },
  { value: 2, short: "Tue", long: "Tuesday" },
  { value: 3, short: "Wed", long: "Wednesday" },
  { value: 4, short: "Thu", long: "Thursday" },
  { value: 5, short: "Fri", long: "Friday" },
  { value: 6, short: "Sat", long: "Saturday" },
  { value: 7, short: "Sun", long: "Sunday" },
];

export function formatWait(seconds: number): string {
  const s = Math.max(0, Math.ceil(seconds));
  if (s < 60) return `${s} s`;
  const m = Math.floor(s / 60);
  const rest = s % 60;
  return rest ? `${m} min ${rest} s` : `${m} min`;
}

function plural(n: number, word: string) {
  return `${n} ${word}${n === 1 ? "" : "s"}`;
}

/** Friendly English text for a backend problem. Branch on `code`, never on the backend's `detail`. */
export function problemMessage(p: Pick<Problem, "code" | "status" | "attemptsRemaining" | "retryAfterSeconds" | "correlationId">): string {
  switch (p.code) {
    case "INVALID_CREDENTIALS":
      return "Email or password is incorrect. Check both and try again.";
    case "ACCOUNT_DISABLED":
      return "This staff account is disabled. Ask a console administrator.";
    case "MFA_INVALID":
      if (p.attemptsRemaining === 0) return "Too many incorrect codes. Sign in again.";
      return p.attemptsRemaining != null
        ? `Incorrect code. ${plural(p.attemptsRemaining, "attempt")} left.`
        : "Incorrect code. Try the newest code from the app.";
    case "MFA_REQUIRED":
      return "Set up your authenticator app first.";
    case "RATE_LIMITED":
      return p.retryAfterSeconds != null
        ? `Too many attempts. Try again in ${formatWait(p.retryAfterSeconds)}.`
        : "Too many attempts. Wait a few minutes and try again.";
    case "UNAUTHENTICATED":
    case "TOKEN_EXPIRED":
      return "Your session ended. Sign in again.";
    case "FORBIDDEN":
    case "NOT_OWNER":
      return "Your role does not allow this.";
    case "NOT_FOUND":
      return "Not found, or you do not have access.";
    case "VALIDATION_FAILED":
      return "Some fields need attention.";
    case "INVALID_STATE":
      return "This change is not allowed in the current status. Reload and try again.";
    case "PRECONDITION_FAILED":
    case "IDEMPOTENCY_KEY_REUSED":
    case "REQUEST_IN_PROGRESS":
      return "Someone else changed this at the same time. Reload and try again.";
    case "NETWORK_ERROR":
      return "The Condo Ride API could not be reached. Check that it is running, then try again.";
    case "SERVICE_UNAVAILABLE":
      return "The service is temporarily unavailable. Try again shortly.";
    case "INTERNAL_ERROR":
      return p.correlationId
        ? `Something went wrong on our side. Quote reference ${p.correlationId} to support.`
        : "Something went wrong on our side. Try again.";
    default:
      return p.correlationId
        ? `Something went wrong (${p.code}). Reference ${p.correlationId}.`
        : `Something went wrong (${p.code}). Try again.`;
  }
}
