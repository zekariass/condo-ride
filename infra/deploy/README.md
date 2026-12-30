# Condo Ride on a server

For whoever sets up and runs the server, for staging and for production. What to do when something breaks is in the [runbooks](../../docs/CONDO_RIDE_RUNBOOKS.md).

Everything runs in containers on one Linux server ([compose.yml](compose.yml)):

| Part | What it does |
|---|---|
| `proxy` (Traefik) | The only way in, ports 80 and 443. Certificates, limits per address, and the choice of the API instance. The staff's part of the API, the health details and the storage's own functions are closed from outside |
| `api-1`, `api-2` | The API, twice, so that one can be replaced while the other works |
| `admin`, `website` | Staff console and public website |
| `postgres`, `redis`, `s3`, `osrm` | Database, counters, documents and photos (encrypted on the disk), driving times. No way in or out except through the others; the database reaches the backup machine |
| `backup`, `files-backup` | Each night a full backup of the database and a copy of the documents, encrypted, on another machine; the database's log goes there all the time. Kept 30 days |
| `alloy`, `loki`, `prometheus`, `alertmanager`, `grafana` | Logs and numbers for 30 days, alerts to Telegram, charts |

## What you need

- **A server in Ethiopia** (D-25), Linux with Docker 28 or newer: 8 processors, 16 GB of memory, 200 GB SSD with an encrypted disk. This is an estimate for the pilot; measure it with `infra/load`.
- **A backup machine in Ethiopia**, in another building, that accepts SFTP, with an encrypted disk of about 200 GB.
- **A domain** with four A records to the server: `example.et`, `api.`, `console.` and `files.example.et`. No AAAA records: over IPv6 Docker may hide who is asking, and then everybody shares one limit.
- **A Telegram bot** and two groups, for the team and for the safety desk. Alerts carry no personal data.
- **A check from outside**, on any other machine: `https://api.<domain>/actuator/health/readiness` must answer 200. The server cannot report its own death.

Open only ports 80, 443 and SSH in the provider's firewall. Docker goes around `ufw`.

## Setting up

1. Get this repository onto the server, and into `infra/deploy`.
2. `./init-env.sh staging example.et` (or `prod`) makes `.env` with new secrets. **Copy the two marked K to a sealed place outside the data centre**: without them the backups cannot be read.
3. Fill in what is empty in `.env`: e-mail for the certificates, first admin, backup machine. Then:
   ```bash
   ssh-keygen -t ed25519 -N '' -f secrets/backup/id                  # put id.pub into authorized_keys on the backup machine
   ssh-keyscan <backup machine> > secrets/backup/known_hosts          # compare it with the machine's own keys
   sudo chown -R 999 secrets/backup                                   # the database's user
   echo '<token of the bot>' > secrets/alerts/telegram_token
   echo '<number of the group>' > secrets/alerts/telegram_team
   echo '<number of the group>' > secrets/alerts/telegram_safety_desk
   sudo chown -R 65534 secrets/alerts                                 # Alertmanager's user
   ```
   With another port than 22, `known_hosts` needs the form `[machine]:port`; `ssh-keyscan -p` writes it.
4. `../osrm/prepare.sh` loads the road map (once, then every month with `--refresh`). It needs about 4 GB of memory.
5. Get the images, in one of three ways:
   - on the server: `./images.sh`
   - on another machine with a `.env` that holds only the lines above "Secrets": `./images.sh save`, copy the file, `docker load -i` it
   - through a registry: its address in `IMAGE_PREFIX`, `./images.sh push`

   The website has its addresses built in, so staging and production need images of their own.
6. `./deploy.sh <version>`; `images.sh` says which.
7. Sign in to `https://console.example.et` as the first admin and set up the authenticator. Then empty the three `CONDO_BOOTSTRAP_ADMIN_…` lines and run `./deploy.sh`.
8. Prove it: `docker compose logs backup files-backup` must say "Backup finished" twice; `./restore.sh` must pass; and stop one instance (`docker compose stop api-2`) to see the alert arrive after 15 minutes.

Until an SMS provider is chosen (D-24), nobody can sign in to the app here: codes have no way to the phones. The console and the website work.

## Every day

| | |
|---|---|
| New version | `./deploy.sh <version>`: migrates, replaces one instance, watches its log for 5 minutes, replaces the other. A new instance that does not start, or logs unhandled exceptions, gets no requests, and the old one goes on. The console and the website are away for some seconds |
| Back | `./deploy.sh <version before>`. The schema stays |
| Charts and logs | `ssh -L 3300:127.0.0.1:3300 <server>`, then http://localhost:3300 (`admin`, `GRAFANA_PASSWORD`). One request: Explore > Log, `{service=~"api-.*"} \|= "<correlationId>"` |
| What runs | `docker compose ps`; `deployments.log` has the history |
| Restore | `./restore.sh "2027-01-31 08:15:00+03"` restores beside the running database, checks it, and says how to switch over |
| Limits | `proxy/routes.yml`; counts as soon as it is saved |
| A new secret | Change it in `.env`, `./deploy.sh`. Not `CONDO_DATA_ENCRYPTION_KEY`, `BACKUP_PASSPHRASE` or the database passwords: those need more than that (runbooks §5) |

After a restart of the server everything starts by itself.

## Rehearsal

`./rehearse.sh` starts all of it on a developer's machine, with a certificate and a backup machine of its own, and checks who gets in, the limits, uploads, each alert, a restore with the switch to it, and a new version during use. Run it after every change here.

## What this does not do

- **Survive the loss of the server without a pause.** Then: a new server, steps 1 to 6 with the old `.env`, `./restore.sh`. That way onto a new server is not rehearsed yet: do it once with staging. A second server that takes over by itself needs a load balancer and a database replica.
- **Send alerts by SMS.** Calls for help do go to the safety desk by SMS, from the API itself.
