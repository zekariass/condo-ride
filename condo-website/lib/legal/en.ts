import type { LegalTexts } from "./versions";

/** Draft by the product team, for a lawyer to check. Says what the service does today, in the order of Figma W05. */
export const en: LegalTexts = {
  terms: [
    {
      title: "Who we are",
      body: [
        "Condo Ride brings together passengers and licensed drivers who travel the same fixed route at the same time. The drivers carry the passengers in their own name and with their own licence. Condo Ride checks the drivers, sets the routes, stops and fares, and runs the app.",
        "Condo Ride is not a taxi service: you book a seat on a planned trip, not a car.",
      ],
    },
    {
      title: "Your account",
      body: [
        "You need to be at least 18 years old and have an Ethiopian mobile number of your own. You sign in with a code that we send to this number.",
        ["Give your real name.", "Do not give your sign-in code to anybody. We never ask you for it.", "Do not let other people use your account."],
      ],
    },
    {
      title: "Booking a seat",
      body: [
        "Before you book, the app shows the driver, the vehicle, the stops, the times and the price. When the app confirms your booking, the seat is yours.",
        "You can also ask for a seat on a trip that has already started. It is booked only when the driver accepts.",
        "Times are planned times. Traffic can delay a trip; the app shows where the vehicle is.",
      ],
    },
    {
      title: "Prices and payment",
      body: [
        "Condo Ride sets the fares. The price you see when you book is what you pay for the trip, with taxes and fees. The driver cannot ask for more.",
        "You pay the driver in cash. Paying in the app comes later; the app then shows the ways to pay.",
      ],
    },
    {
      title: "Cancelling",
      body: [
        "You can cancel a booking in the app until the driver starts the trip.",
        [
          "Up to 60 minutes before departure, cancelling is free.",
          "Later, we may keep up to half of the fare of a booking that you paid for in the app. The app shows the amount before you cancel.",
          "If you pay in cash, cancelling costs nothing.",
          "If the driver or Condo Ride cancels, you pay nothing and get back what you have paid.",
        ],
      ],
    },
    {
      title: "Getting on",
      body: [
        "Be at your stop on time. Check the number plate, then show the driver your PIN or your code. Do not get into a vehicle with another plate.",
        "The driver waits 3 minutes with a car or minivan and 5 minutes with a minibus, and never leaves before the planned time. After that the driver may leave without you.",
      ],
    },
    {
      title: "Driving",
      body: [
        "Drivers need a valid driving licence, an operating licence for carrying passengers, and a registered, inspected and insured vehicle. We check the papers before the first trip and when they are renewed. Without valid papers you cannot publish trips.",
        [
          "Drive the trips you publish: on the route, at the time, with the vehicle in the app.",
          "Take the fare that the app shows, and nothing more.",
          "Pay Condo Ride its commission. The app shows how much it is before you publish a trip, and what you owe afterwards. If you owe too much or for too long, you cannot publish new trips until it is paid.",
          "Follow the traffic rules. Stop only where it is allowed.",
        ],
      ],
    },
    {
      title: "Rules for everybody",
      body: [
        [
          "Treat each other with respect. Harassment, violence and discrimination are forbidden.",
          "No weapons, and nothing dangerous or illegal in the vehicle.",
          "Do not smoke in the vehicle. Wear the seat belt where there is one.",
          "Use names and phone numbers only for the trip.",
        ],
        "If somebody breaks these rules or puts others in danger, we can limit or close the account. You can ask that a person at Condo Ride looks at the decision again.",
      ],
    },
    {
      title: "When something goes wrong",
      body: [
        "In danger, call the police first: 991. The app can also send a call for help (SOS) to the people you trust and to our safety desk. It does not replace the police or an ambulance.",
        "For lost items, a wrong amount or a complaint, write to us in the app under Account, Help.",
        "Nothing in these terms takes away rights that the law of Ethiopia gives you. The law of Ethiopia applies.",
      ],
    },
    {
      title: "Changes",
      body: ["If we change these terms, the new version is on this page with a new version number. We tell you in the app before an important change applies."],
    },
  ],
  privacy: [
    {
      title: "Who we are",
      body: ["Condo Ride decides how your data is used in the app and on this website. This page says what we collect, why, who sees it, and what you can ask for."],
    },
    {
      title: "What we collect",
      body: [
        [
          "Your account: phone number, name and language.",
          "Your trips: searches, bookings, stops, times, prices, ratings, the places you save, and your block if you ask to be picked up there.",
          "Money: what was paid for a trip and how; for drivers also the commission.",
          "Help: what you write to us, and calls for help.",
          "What passengers and drivers write to each other about a trip. We do not record phone calls.",
          "People you trust: the names and phone numbers that you add. Please ask them first.",
          "Drivers: a photo, national ID, licences, the vehicle and its papers.",
          "Technical data: the address your phone uses for messages, and records that protect the service from misuse.",
        ],
        "This website sets no advertising or tracking cookies. If you change the language of a shared trip, your browser remembers it.",
      ],
    },
    {
      title: "Where you are",
      body: [
        [
          "Drivers: during a trip the app sends us the position of the vehicle, so that passengers know when it arrives. It does so from the moment the trip is ready until it ends, also while you use another app or the screen is locked. Your phone shows it all that time. Nothing is sent at other times.",
          "Passengers: we do not follow your phone. Only if you send a call for help does the app share your position, while it is open and until you say that you are safe.",
        ],
      ],
    },
    {
      title: "Why we use it",
      body: [
        [
          "To give you the service: booking, getting on, payment, messages and help.",
          "To keep people safe: checking drivers, and helping in an emergency.",
          "To plan routes and times, with numbers that do not name you.",
          "To meet duties under the law, for example for taxes.",
        ],
        "We send you advertising only if you agree. We do not sell your data.",
      ],
    },
    {
      title: "Who sees it",
      body: [
        [
          "The driver sees your first name, your stops and your seats. If you ask to be picked up at your block, the driver of that trip also sees the block, until the trip is over.",
          "You see the driver's first name, photo, rating, vehicle and number plate. The photo is the one the driver sent us and we checked; only people who are signed in see it.",
          "You and your driver see each other's phone number, so that you can call: from 30 minutes before the trip starts until 1 hour after you got off. Not before, and not after.",
          "What you and your driver write to each other is for the two of you. Our safety team can read it only if one of you reports a problem on that trip or calls for help, and each reading is recorded.",
          "Whoever has a link to your trip sees your first name, the vehicle and where it is, until you get off or stop sharing.",
          "The people you trust get a message only when you call for help.",
          "Our staff see what they need for their work. Looking at sensitive data is recorded.",
          "Companies that send text messages and notifications for us get only what they need for that.",
          "Authorities get data when the law requires it.",
        ],
      ],
    },
    {
      title: "Where it is kept",
      body: ["We keep personal data in Ethiopia. Notifications to your phone pass through Google or Apple; they contain a short text, and no phone numbers or addresses. ID and licence numbers are stored encrypted."],
    },
    {
      title: "How long we keep it",
      body: [
        [
          "Sign-in codes: 30 days.",
          "Searches: 90 days.",
          "Where a vehicle went: 90 days.",
          "Links to a trip: 30 days after the end.",
          "What was written about a call for help: 90 days.",
          "Messages in the app: 12 months.",
          "What passengers and drivers write to each other: 90 days after the last message, also if you delete your account.",
          "An account you delete: 14 days, in case you change your mind.",
          "Drivers' papers: as long as you drive with us, and then as long as the law requires.",
          "Bookings and payments: as long as the law requires for accounts and taxes.",
        ],
      ],
    },
    {
      title: "Your rights",
      body: [
        "Under the Personal Data Protection Proclamation 1321/2024 you can ask us",
        [
          "what we know about you, and for a copy of it,",
          "to correct what is wrong,",
          "to delete your data; what the law makes us keep stays, without your name where possible,",
          "that a person looks at a decision that a computer made about you,",
          "to stop using your data for something you had agreed to.",
        ],
        "The app gives you a copy and deletes your account under Account, Your data. For everything else write to us under Account, Help. You can also complain to the Ethiopian Communications Authority.",
      ],
    },
    {
      title: "Children",
      body: ["Condo Ride accounts are for people of 18 years and older."],
    },
    {
      title: "Changes",
      body: ["If we change this policy, the new version is on this page with a new version number. We tell you in the app before an important change applies."],
    },
  ],
};
