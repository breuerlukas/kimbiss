# Kimbiss

A food diary you fill by taking a photo of your meal.

Snap your plate, Kimbiss estimates energy, protein, carbs and fat, you check
the numbers and save. A short setup guide turns your height, weight and
goal weight into daily targets. It runs as an installable web app, so it
works on an iPhone without the App Store.

## Modules

| Module | Stack | What it does |
|--------|-------|--------------|
| `kimbiss-api` | Spring Boot 4, Java 25, Postgres | Accounts, sessions, profile, meals, weights, photo estimate |
| `kimbiss-app` | React 19, Vite, Tailwind, PWA | The web app, served by nginx, which also proxies `/v1/` to the api |

## Run it

```bash
cp .env.example .env    # set POSTGRES_PASSWORD, KIMBISS_INVITE_CODE, CLAUDE_CODE_OAUTH_TOKEN
docker compose up -d --build
```

The app listens on `KIMBISS_PORT` (8090). Put HTTPS in front of it (your
reverse proxy, Caddy, a Cloudflare tunnel); iOS only installs a web app over
HTTPS.

**On the iPhone:** open the URL in Safari, Share, *Add to Home Screen*.

**On a shared server:** `docs/SERVER.md` runs it with its own TLS on its own
ports, without touching anything else on the host, and pulls every merge to
`main` by itself within five minutes.

## Who may use it

The photo estimate spends your Claude subscription, so the server is closed by
default:

- **Invite only.** Sign-up needs `KIMBISS_INVITE_CODE`. Once everyone has an
  account, empty it and restart the api; sign-up is then closed.
- **Sessions.** Every other route needs a bearer token: 32 random bytes, stored
  only as a SHA-256 hash, one per device, revoked on sign-out.
- **Daily cap.** At most `KIMBISS_ESTIMATES_PER_DAY` (30) estimates per user and
  day, so even a stolen session can't burn the subscription.
- **Sign-in throttle.** Five wrong passwords lock that name for 15 minutes.
  Passwords are PBKDF2-SHA256 hashed with 600,000 iterations.

## Photo estimate

The api runs the Claude Code CLI headless per photo, with web search as its
only tool, no MCP servers and no settings: there is no file, shell or fetch
tool, so text inside a photo cannot reach the server's secrets. The answer is
schema-checked JSON with one item per food. A saved meal keeps its photo
(`meal_photos`) and its foods, so both show again when the meal is opened.

The prompt is Insulink's: the model first writes down what it can read on the
packaging, then counts the pieces (slices, rolls, biscuits) one by one and only
then weighs them, since a miscount is the costliest mistake. A branded product
whose packaging doesn't show its weight and nutrition is looked up with one web
search. It runs on Opus, which counts noticeably better than Sonnet, and falls
back to Sonnet when Opus is overloaded. A run takes 5 to 20 seconds, 30 to 60
with a lookup; the CLI is killed after 120 s.

One run alone scatters: the same plate photographed twice came back a good
deal apart. So each photo starts three runs at once and keeps the one whose
kcal lie in the middle; the outlier on either side is dropped. That costs three
times the tokens, but still counts as one estimate against the daily cap.

While it runs, `GET /v1/meals/estimate/progress` answers the step the run is at
(`looking`, `searching` with the query, `estimating` with a food's name), read
off the CLI's stream as it arrives, and the app shows it in the zoom's place.
The model's own thinking is not shown.

While a photo is analysed, the camera's shutter turns into "New photo". It and
closing the camera call the estimate off: the app drops the request and sends
`POST /v1/meals/estimate/cancel` with the `run_id` its estimate carried, and the
api kills that run's CLI (or keeps a queued one from starting), so no tokens go
to an answer nobody reads. A cancel never stops another photo's run, and one
that arrives before its run opens stops it as it does.

Sign-in token: run `claude setup-token` on any machine with a browser and put
the token into `.env` as `CLAUDE_CODE_OAUTH_TOKEN`. It lasts about a year. For a
deployment that serves other people, use `ANTHROPIC_API_KEY` instead.

## Develop

```bash
# api on :18080 against a local Postgres
cd kimbiss-api
SERVER_PORT=18080 KIMBISS_INVITE_CODE=dev ./gradlew bootRun
./gradlew test

# app on :5173, proxies /v1 to :18080 (override with KIMBISS_API)
cd kimbiss-app
npm install
npm run dev
npm run check    # target maths and locale self-checks
```

## Daily targets

Mifflin-St Jeor resting energy times an activity factor gives the maintenance
intake. The pace (0.25, 0.5 or 0.75 kg a week) shifts it by 7700 kcal per kilo,
never below 1200 kcal (female) or 1500 kcal (male). Protein is 1.8 g per kilo of
the goal weight, fat 30 % of the energy, carbs the rest. The guide refuses
a goal weight below a BMI of 18.5. All targets stay editable.

Estimates, not medical advice.
