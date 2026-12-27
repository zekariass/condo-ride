# condo-website

Public website of Condo Ride (Next.js). Informational: booking and driver applications happen in the mobile app.

| Address | Page |
|---|---|
| `/en`, `/am` | Start page; also `/routes`, `/drive`, `/terms`, `/privacy` and `/delete-account` (the address that the app stores ask for) below each language |
| `/`, `/routes`, `/terms`, … | Lead to the language that the browser asks for |
| `/t/{token}` | A trip somebody shared |
| `/payment-return` | Where a payment provider sends the browser; leads back to the app |

```bash
npm run dev -- --port 3101   # the API: http://localhost:8095, see the CLAUDE.md of the repository
npm run lint && npm run typecheck && npm test && npm run build
```

## Settings

Read while building; build again after a change.

| Variable | Meaning | When missing |
|---|---|---|
| `NEXT_PUBLIC_SITE_URL` | Address of this website | `http://localhost:3101` |
| `NEXT_PUBLIC_API_URL` | The API, as browsers and this server reach it | `http://localhost:8095` |
| `NEXT_PUBLIC_APP_STORE_URL`, `NEXT_PUBLIC_PLAY_STORE_URL` | The app in the stores | "Coming soon" |
| `NEXT_PUBLIC_CONTACT_EMAIL`, `NEXT_PUBLIC_CONTACT_PHONE` | Contact | Only "Help" in the app is named |

The API needs this website's address in `CONDO_WEBSITE_URL`.

## Texts

- Pages: `lib/content/en.ts` and `am.ts`. Say only what the service really does.
- Terms and privacy policy: `lib/legal`. For a new version change `versions.ts` **and** `terms-version` / `privacy-version` in `condo-backend-api/src/main/resources/application.yaml`. A version that ends in `-draft` is marked as not in force.
- `npm test` checks that both languages match, and that versions and numbers agree with the API's settings.
