# MedsetGo

A surgical kit supply-chain platform: the mymediset workflow, rebuilt as a standalone
SaaS application that integrates with SAP or Oracle where a customer has them, and runs
perfectly well where they do not.

```
medsetgo/
├── server/   Spring Boot 3.3 · Java 21 · H2 (in memory for the demo)
└── client/   React 18 · TypeScript · Vite
```

## Running it

Two terminals.

```bash
cd server && mvn spring-boot:run
```

```bash
cd client && npm install && npm run dev
```

Then open http://localhost:5173. The Vite dev server proxies `/api` to the backend on
port 8080, so the browser stays on one origin. The database is in-memory and reseeded on
every boot with nine cases spread across every lifecycle stage.

Tests: `cd server && mvn test` (lifecycle, integration hub over HTTP against the built-in
ERP simulator, and access control).

## Deploying (Railway)

The repository deploys as a single service. The `Dockerfile` builds the React client,
bundles it into the Spring Boot jar, and the jar serves the app and `/api` on `$PORT`.
`railway.json` tells Railway to use it.

1. In Railway: New project → Deploy from GitHub repo → pick this repository.
2. Settings → Networking → Generate domain.
3. Optional variable: `MEDSETGO_SECRET_KEY` (any long random string) to encrypt stored
   integration credentials with your own key instead of the demo default.

The database is in-memory, so every deploy or restart reseeds the demo data and signs
everyone out. The demo accounts are listed on the sign-in page. `H2_CONSOLE_ENABLED=true`
turns the database console back on; leave it off on a public URL.

## The architectural bet

**MedsetGo owns the process. It does not own the master data.**

mymediset can be thin because SAP already holds materials, stock, partners, pricing and
billing. Outside SAP none of that is guaranteed, so every entity is deliberately placed
in one of three columns:

| Data | Owner | What we do |
|---|---|---|
| Booking → reservation → set build → dispatch → return → inspection → invoicing | **Us** | This is the product |
| Physical kit instances, serials, lots, expiry in a tray | **Us** | We are the source of truth for *where a tray is* |
| What a case ordered, kits and loose materials alike | **Us** | `CaseItem` per line, `CaseKit` per physical tray |
| Kit templates, BOMs, materials, hospitals, surgeons, reps, stock | Mirrored | Read through a port, never edited here |
| Goods movements, billing documents | Delegated | We emit a command and record the result |

### Ports and adapters

Five capabilities are resolved at runtime, per tenant:

```
MATERIAL_CATALOG   kit templates, BOMs, material master
PARTNER            hospitals, surgeons, sales representatives
STOCK              on-hand stock for consumable implants
GOODS_MOVEMENT     posting goods issue / goods receipt
BILLING            creating billable usage / invoice requests
```

Each has an interface in `integration/port` and one or more adapters. Today the only
connector is `mock`, backed by JSON fixtures in `server/src/main/resources/mock/`. An
`SapODataAdapter` or `OracleFusionAdapter` is a new class implementing the same
interface plus a line in `application.yml` — the domain never changes, because it only
ever sees the canonical model in `integration/model` (no `MATNR`, no `WERKS`, no `VBELN`).

`AdapterRegistry.resolve(tenantId, capability, portType)` is the seam. The Integration
page in the UI renders the live wiring.

### A booking is a list of items

A booking is a basket: whole kits, loose materials, or both. `CaseItem` is what
was ordered — "2 x Spine Posterior Fixation Set, 24 x Set Screw 5.5" — and it is
kept separate from how that order gets fulfilled, so the order still reads as an
order after the trays have serial numbers on them.

A **kit** line becomes one `CaseKit` row per tray: `2 x SP_1` is two rows, not a
quantity column, because each tray is reserved, built, dispatched, returned and
inspected on its own and there is no such thing as half-returning a quantity of
two. Set build and inspection are therefore scoped to a tray, and the screens
group their lines by tray.

A **material** line has no tray and no BOM. It picks up a single build line and a
single inspection line with no `caseKitId`, which the screens show under a
"Loose" group. Loose lines are critical by definition: somebody asked for them by
name, unlike an optional line that happens to sit inside a tray. A booking can be
nothing but loose materials, in which case there is nothing to reserve and the
case moves straight on.

Reservation is all or nothing for trays: a case half reserved is a case the
warehouse cannot act on, so a shortage on the third tray rolls the first two back.
When inspection finds a discrepancy, only the tray that is actually short goes to
quarantine — a clean tray on the same case goes straight back into circulation.

### Availability is a yes or a no

`POST /api/availability/check` answers one ordered line at a time: kits against
our own reservation ledger, materials against mirrored stock. It returns a bare
boolean on purpose. A booking goes ahead either way — the warehouse can be told to
make something ready — so *why* a line is short is the warehouse's problem, not
something to put in front of a representative at a surgeon's desk.

Nor do the booking screens show internal ids. You do not read a serial number off
a laptop before you buy it; a kit template id is the same kind of detail. Ids stay
on the warehouse screens, where somebody is physically matching a label to a tray.

### A short item is an order, not a refusal

The hospital sets the surgery date, so a booking is never blocked for want of
stock. Every line the check came back red on becomes a `DemandRequest` — a job on
the warehouse to *make this ready* — raised inside the booking transaction so no
case can exist with its shortfalls unrecorded. The warehouse works them as its own
queue, soonest surgery first.

The case itself lists only what is still outstanding. Once an order is fulfilled the
trays are held and the case is reserved, so it has stopped being something to chase:
it drops off, the timeline keeps the record, and the queue still lists it under
**All**. A refused line stays on the case, because that one is nobody's to chase.

The warehouse can take a job on, mark it ready, or refuse it with a reason. What
"ready" means depends on who owns the thing:

- **A kit** is ours. Marking it ready registers new tray instances against the
  template — which is why reserving a short case fails with *"the warehouse has an
  open order to make one ready"* rather than a bare shortage.
- **A material** is not. Stock lives in the customer's system, so all we can do is
  post a goods receipt through `GoodsMovementPort` and let the next mirror sync
  show it.

When the last order on a case is marked ready and none was refused, the case
reserves itself: `DemandService` publishes `CaseSupplyReady` and
`AutoReserveOnSupplyReady` holds the trays. Nobody has to come back and press the
button — getting the trays held for that date was the point of forcing the
warehouse. It listens `AFTER_COMMIT` and in a transaction of its own, so a
reservation that loses a race does not roll back the warehouse's work; the case
stays `BOOKED` and whoever opens it gets the real reason. An event rather than a
direct call because booking already depends on demands, and demands calling back
into booking would close the circle.

Refusal exists because forcing the warehouse is a policy, not a law of physics: a
tray that does not exist cannot be conjured, and a case nobody can serve should say
so in writing rather than fail quietly at reservation. A refused line keeps the case
`BOOKED` however much of the rest is ready — reserving round the hole would hide it.

### Availability is ours, not the ERP's

A kit is blocked for outbound transit, the surgery, return transit *and*
re-sterilisation turnaround, and each template has its own turnaround, so a case
with two templates has two different blocked windows. No ERP availability check models a time-window hold on a
physical tray, so `AvailabilityService` projects it from our own reservation ledger.
A quarantined kit is excluded however free its calendar looks.

### The lifecycle is a table, not scattered conditionals

`LifecycleEngine` holds the transition graph as data. Customers differ — some skip set
build for pre-assembled trays, some want a second inspection signature — so making the
graph per-tenant later is a change of where the map comes from, not a rewrite. Every
move appends to `case_event`, which is both the UI timeline and the traceability record
medical device regulation requires.

Anything that reaches a remote system checks the transition *before* the port call:
rolling back our transaction does not un-post a goods issue the ERP has accepted.

### Pending reservations

The hanging step off inspection. Whatever does not reconcile — missing or damaged —
opens a pending reservation against the hospital, and the case parks in
`PENDING_RESOLUTION` without blocking the warehouse. The hospital's answer decides
whether it closes free or becomes a charge. It is a queue of its own in the UI, because
that is how the warehouse works it: across all cases, not one case at a time.

## Test controls

Clicking a case through a whole surgery to reach the screen you want to look at
gets old fast, so a case detail page carries a **Test controls** panel:

- **Advance to** replays the real transitions until the case reaches the target.
  It reserves trays, picks the set, posts a goods issue, invents plausible
  inspection counts and creates the billing document, so the case you land on has
  genuine data and a genuine timeline behind it. It only goes forwards, and
  refuses a target the lifecycle cannot reach.
- **Force** sets the status outright, including backwards, running nothing. The
  case may well be inconsistent afterwards, so the timeline records it as
  `STATUS_OVERRIDDEN` rather than letting it pass for a real transition.

The same flag prefills hospital, surgeon and representative on the booking form,
so a test booking is a procedure and one click. It is behind the flag rather than
on by default because a prefilled hospital on a real booking is a good way to
send a tray to the wrong one.

This lives in `DemoControlService`, deliberately separate from `CaseService` and
mounted only when `medsetgo.demo.allow-status-override` is true. The lifecycle
rules are the product; nothing in the real flow should be able to reach past them
by accident. Set the property to false and the endpoints and the panel are gone.

## Customers, sign-in and roles

Every operational row carries a `tenant_id`; Hibernate filters every query by the
signed-in user's customer, and a post-load guard refuses any entity of another customer
even when loaded by id. Sign in at http://localhost:5173 — the login page lists the demo
accounts (`admin/admin123` for the admin console, `acme.user/acme123` for a customer
administrator, `acme.rep`, `acme.warehouse`, `acme.finance` for the other default roles).

**Permissions** are fixed by the product (`access/Permission`): view/book/reserve/cancel
cases, build sets, dispatch, inspect, work on-demand orders, invoice, resolve pending
reservations, view data sources, test controls, manage users, manage roles.

**Roles** are per customer. Each customer starts with five defaults (`DefaultRole`):
customer administrator, sales representative, warehouse operator, finance, read only.
A customer may change them, reset them, or add its own. A user may hold several roles
and gets the union. Roles and users are managed by the platform admin (admin console →
customer → Users & roles) or by the customer's own administrator (Team & roles).

The rules:

- **Deny by default.** Every customer API declares `@RequiresPermission`; one without it
  is refused, and a test fails the build if any endpoint is missing it.
- **No escalation.** A customer user can only grant permissions they hold, and cannot
  edit an account more powerful than their own or change their own roles.
- **No lockout.** The customer administrator role is locked to everything, and no change
  may leave a customer without an active user who can manage users.
- **Immediate effect.** Permissions are resolved on every request, so revoking a role or
  disabling a user or customer takes effect on their next click.

## Notifications and working together

Every timeline entry is also published as a `CaseActivity` event. `CaseNotificationRules`
picks it up **after commit** (a booking that rolled back tells nobody) and decides who
hears about it:

- **whoever acts next**, found by permission, so it follows each customer's own roles:
  a new booking reaches everyone who may reserve; a reservation reaches set builders;
  an inspected case reaches finance;
- **whoever the case is for**: the user linked to the case's sales rep (Team & roles →
  user → "Is sales rep") and the user who booked it. They hear about reservations,
  dispatch, delivery, shortfalls, discrepancies and cancellations.

Nobody is told about their own click. `SurgeryReminders` runs hourly and warns when a
surgery is close and nothing is reserved, or the trays have not left — once per case,
state and day. Platform admins hear about failing integration syncs.

Each user chooses, per category, in-app and/or email (Notifications → Settings).
Critical alerts always show in the app. Email goes through an outbox drained by
`EmailDispatcher`; there is no mail server in the demo, so it is logged and visible to
the admin under **Email outbox**.

Cases have **comments**; `@username` notifies that colleague (same customer only). The
**board** shows cases as cards moving left to right through the lifecycle, with a
countdown to surgery and one square per tray (filled = reserved). **Schedule** lays the
next weeks out by day, the overview shows **Needs your attention** for your role, "Mine"
filters to your cases, and ⌘K / Ctrl+K searches cases and pages.

## Audit log

Every administrative change is written to `audit_log`, append-only (no update or delete
path exists): roles, users and password resets, customers, connections (secrets recorded
as "changed", never their value), endpoints, field mappings, capability switches, OAuth
consent, currency settings and exchange rates, plus sign-ins and failed sign-ins. Each
entry has the actor from the verified session (or `system`), the IP address and a
field-by-field before/after. Entries are written in the same transaction as the change,
so a refused change leaves no trace; failed sign-ins are committed on their own.

The platform admin sees everything (admin console → Audit log, or per customer). A
customer's administrator sees their own customer's entries — including changes MedsetGo
staff made to their integration. Both can filter and export CSV (formula-injection safe).

## Currencies

Each customer has a **base currency** (any trading ISO 4217 code), a **number format**
(locale), a rounding mode, and **exchange rates** quoted as "1 unit = n base". Materials
may carry a price currency (mapped from the customer's system, e.g. SAP `WAERS`); every
billable line is converted to the base currency at the moment it is priced, rounded to the
currency's minor unit, and keeps its source price and rate so a converted invoice line
can be explained. A missing rate refuses to bill rather than treating euros as rupees.
Changing the base currency clears rates quoted against the old one; lines already billed
keep their currency. Configured by the customer (*Manage settings* permission) under
Settings → Currency, or by the platform admin per customer. Seeded: Demo INR / en-IN,
Acme EUR / de-DE, Zenith USD / en-US (with an INR rate for the demo price list).

## What is deliberately not here yet

A real identity provider (tokens are in memory, passwords PBKDF2-hashed), platform-side
roles for MedsetGo staff (one admin role today), Postgres and Flyway instead of H2, the outbox/inbox and
exception workbench that real ERP integration needs, the offline-first mobile app for
representatives, and GS1/UDI barcode scanning.
