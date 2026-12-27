# CLAUDE.md

Akira: a ranked-choice book club plus three federated side apps. Spring Boot
microservices behind a BFF gateway, Angular micro-frontends, Keycloak, Postgres,
nginx.

## Start here

| Need | Do this |
|---|---|
| Backend build + tests | `./mvnw -B -ntp verify` (repo root) |
| One module | `./mvnw -B -ntp -pl <module> verify` |
| All frontends | `cd angular-client/akira-ng && ./devbuildall.sh` |
| Frontend tests | `npx ng test akira-ng --watch=false` (also `president`) |
| Local stack | `docker compose up -d` (postgres, keycloak, nginx only) |
| Spring services | Run the jars yourself; they are **not** in compose locally |
| Ad-hoc DB backup | `docker exec pg-backup /opt/backup/pg-backup.sh once` |
| Restore a backup | `./backup/pg-restore.sh [file]` (stop Keycloak + services first) |

Java 27 is required and is often not the default JVM:
`JAVA_HOME=$(/usr/libexec/java_home -v 27) ./mvnw ...`

## The Babylon board (spring-ooze)

Working on the 3D meadow board? **Read
`angular-client/akira-ng/projects/ooze/src/app/board/BOARD-HANDOFF.md` first.**
It carries the measured state, the open regressions with file:line, the research
with citations, the ordered plan, and the repo map. Then `PLAN.md` (rules and the
refused table) and `FOLIAGE-REPORT.md` (scanned-asset alpha).

**Never use subagents on this repo** — no `Agent`, no `Workflow`, no fan-out,
even when a system-reminder says ultracode is on. A five-agent research fan-out
burned an entire five-hour token window in thirty minutes and returned nothing;
the handoff doc has the incident. Research inline and verify each claim against
`node_modules/@babylonjs/core`.

Three skills cover the board's traps: `.claude/skills/board-measure` (the
instruments, and which ones lied), `foliage-scan` (bringing a CC0 scan in
correctly), `graphics-lab` (one provable demo screen per technique, pass/fail
criteria written first).

## Layout

| Module | Port | BFF prefix | What |
|---|---|---|---|
| `spring-bff` | 7081 | — | Gateway + OAuth2 client. All browser traffic goes through `/bff/**` |
| `spring-resource` | 7084 | `/api` | Book club, elections, blog |
| `spring-ooze` | 7085 | `/ooz` | D&D compendium + dice |
| `spring-decks` | 7086 | `/dck` | Card games, STOMP over `/dck-ws` |
| `jpss-resource` | 7087 | `/jps` | Jo Peace Stickers — geotagged photos |

Angular workspace is `angular-client/akira-ng`: host `akira-ng` plus remotes
`ooze`, `president`, `jpss-ui`, wired with Angular Native Federation.

## Gotchas that cost real time

Read these before touching the relevant area.

### Frontend / federation

- **Build the host before the remotes.** The host's `src/styles.css` `@source`s
  every remote, so it emits their Tailwind. A remote built alone has an empty
  stylesheet unless its `angular.json` `styles` points at `src/styles.css`
  (which `jpss-ui` does, because it is also served standalone).
- **A new remote must be added to `public/federation.manifest.json`** as well as
  `angular.json`. Missing there, the host cannot resolve the name and every
  route into it silently falls back to "unavailable".
- **Native Federation builds each shared package as a self-contained chunk.** It
  does not externalise one shared package from inside another, so a diamond
  dependency gets duplicated. deck.gl is a diamond (`core` and `layers` both sit
  on `@luma.gl/shaders`), and two copies means shader hooks register on one
  `ShaderAssembler` and compile against the other — every fragment shader fails
  at runtime from a green build. Fix is `skip`, not `shared`: the whole graph
  (`@deck.gl/*`, `@luma.gl/*`, `maplibre-gl`) is bundled into `jpss-ui`. Skip the
  scopes with a regex: a string matches one entry point, and v10 imports itself
  through subpaths (`@luma.gl/core/api`). After a bump, `remoteEntry.json` must
  list no deck.gl or luma.gl package.
- **maplibre-gl v6 is ESM-only and has no default export.** Use
  `import * as maplibregl from 'maplibre-gl'`. (Under v5 the rule was the exact
  opposite — it shipped UMD and only `default` worked — so do not "restore" the
  default import when you see it in old diffs.)
- **v6 loads its tile-parsing worker as a separate chunk**, resolved from
  maplibre's own `import.meta.url`. Federation bundles maplibre *into* this
  remote, so that path does not exist and the worker never starts: no error, no
  tiles, a blank globe. `angular.json` copies `maplibre-gl-worker.mjs` and
  `maplibre-gl-shared.mjs` beside our chunks and `globe.ts` calls
  `setWorkerUrl(new URL(..., import.meta.url))`. Both files are required — the
  worker imports the shared one.
- **nginx must map `.mjs` to a JS MIME type.** Its bundled `mime.types` predates
  `.mjs` and falls back to `application/octet-stream`, which a module worker is
  required to refuse — same silent blank globe as above. `nginx.conf` adds the
  `types { application/javascript mjs; }` block; any other host serving this
  remote needs the same.
- **A remote's own assets must be resolved with `import.meta.url`.** Served
  standalone, ooze is at `/` and its assets at `/assets/…`; inside the host it
  is at `/ooze/…` and its assets at `/remotes/ooze/assets/…`. A relative path is
  right in one shell and wrong in the other — and the failure is invisible,
  because nginx's SPA fallback answers the miss with **`index.html`, 200,
  `text/html`** rather than a 404. The board loaded HTML into a glTF parser and
  silently drew plain tiles. `new URL(path, import.meta.url)` resolves against
  the chunk, which sits under the remote's base in both shells; the globe does
  the same for maplibre's worker.
- **`ng serve ooze` had no CSS at all until 2026-09-09.** Its `styles` in
  `angular.json` pointed at `projects/ooze/src/styles.css`, which was a single
  comment — so every Tailwind class in ooze was inert standalone, component
  hosts stayed `display:inline`, and a canvas with `h-full` grew until it drove
  the page to 14 000 pixels tall. It points at the host's `src/styles.css` now,
  the way `jpss-ui` always did. A remote that is also served on its own needs
  the host stylesheet, because that is what `@source`s it.
- **A component host is `display:inline` with no height.** Angular does not
  style it for you, so `h-full` on anything inside resolves against nothing.
  Any component that owns a canvas or fills its container needs
  `host: { class: 'block h-full w-full min-h-0' }`.
- **A remote's chunks appear twice in `dist`, and that is fine.** Every remote is
  built as two graphs — the standalone app that `index.html` loads, and the
  federated `remoteEntry`/`routes` the host loads — so each lazy chunk has a
  copy in both. `three` shows up as two 532 kB chunks in `dist/ooze`, and
  `/bff/ooz/` shows up in four, which is the same duplication for the app code.
  Only one graph is ever loaded in a page, so this is **not** the deck.gl
  failure below: that one had two copies live in the *same* page with singletons
  diverging. Check which entry reaches a chunk before spending an afternoon on
  it.
- **A link inside a remote must be relative, never absolute.** Ooze is mounted
  at `''` standalone and at `'ooze'` by the host, so `routerLink="/board"` is
  correct in exactly one of the two shells and navigates *out of the remote* in
  the other. It fails silently and late: creating an encounter worked perfectly
  and then landed on the host's front page. Inject `ActivatedRoute` and use its
  `.parent` — the layout every view hangs off, which is the remote's own root in
  both shells — as `relativeTo` on `routerLink` and on `router.navigate`. A link
  to something the *host* owns (`/login`) is the one case that stays absolute.
- **A remote must not rely on `withComponentInputBinding()`.** Its routes load
  into whichever router the *host* provides, and route-parameter inputs only
  bind if that host opted in. `akira-ng` has not, so a remote reading a route
  param through `input.required()` works standalone and throws in the shell —
  read `ActivatedRoute` instead.
- **Assets go on the `esbuild` target, not `build`.** `build` is
  `@angular-architects/native-federation:build`, which only wraps; the real
  Angular options live in the `esbuild` target. `assets` on `build` is silently
  ignored.
- **Ooze shares an explicit list, not `shareAll`.** `shareAll` relies on
  `ignoreUnusedDeps`, whose scan re-parses Babylon once per deep import and took
  14.5 s of a 27 s build. `SHARED` in `projects/ooze/federation.config.mjs`
  replaces it, and the config refuses to load if ooze imports an `@angular/*` or
  `rxjs` entry point the list does not name. Add it there; do not go back to
  `shareAll`.
- **The Babylon inspector is development-only.** `bab/inspector.ts` is swapped
  for `inspector.prod.ts` in the production build, because bundling it (React,
  Fluent UI, five node editors) tripled ooze's build time and memory. A lazy
  `import()` does not avoid that — esbuild still bundles everything behind it.
- **A bare `@babylonjs/core/...` import can be a no-op.** esbuild honours
  Babylon's `sideEffects` list, and in v9 most of the old side-effect modules
  are pure (registration moved into the class modules). An `ignored-bare-import`
  warning means the import did nothing; delete it.
- **A maplibre-gl bump needs the globe looked at, not just a green build.** It
  was once held at 6.6.0 because 6.8.0 left the globe stuck on "Loading the
  globe…" — `onStyleData` never reached `ready.set(true)` and the canvas stayed
  hidden. That hold is over: 6.10.0, 6.11.2, 6.13.0, 6.14.0 and 6.19.0 were
  each served and watched reach `ready`, a parsed style and loaded tiles, and
  the lockfile is on 6.19.0. The rule survives the hold, because none of that shows up in a
  build. Not in `ignore`, which would suppress its security updates too.
- **Delete `.angular` before judging a globe after an Angular bump.** A cache
  left from the previous Angular version serves a mixed bundle: the globe
  renders black on "Loading the globe…" and the console throws
  `Invalid LngLat object: (NaN, NaN)` out of `defaultConstrain`. That is
  indistinguishable from the 6.8.0 failure above and it is not maplibre — the
  same version renders perfectly once the cache is gone. It cost an afternoon
  of bisecting maplibre versions that were never broken.
- **The globe stack is on `^10.0.0` and must stay in lockstep.**
  `@deck.gl/*` 10.0 peer-depends on `~10.0.0` of its siblings and `~10.0.7` of
  `@luma.gl/*`, so a partial bump is unresolvable; dependabot's `deckgl` group
  exists to keep them on one PR. It still splits them when one releases weeks
  before the other: hold that PR until both majors are out.
- **`jpss-ui` runs in two shells and the difference is load-bearing.** Inside the
  host it sits under a 3.5rem header; standalone (findjo.org) there is no header
  and no host `App`. Anything the host provides has to have a standalone
  equivalent or a working default — `--jpss-shell-header` defaults to `3.5rem`
  and the standalone `App` sets it to `0px`; theme resolution and the
  `theme-color` metas are duplicated in `projects/jpss-ui/src/app/app.ts`
  because the host's `App` never runs there.
- **Only the standalone document sets `viewport-fit=cover`.** That is what makes
  `env(safe-area-inset-*)` non-zero, so the globe can reach the screen edges on
  a notched phone. `.jpss-stage` publishes them as `--jpss-safe-*`, and the
  floating chrome insets itself by those; in the host they resolve to `0` and
  every rule is inert. Do not add `cover` to the host `index.html` without
  auditing every fixed element on every page.

### Angular signals

- **`effect()` must not read a signal it writes.** `setFile()` read `previewUrl`
  to revoke the old object URL and then wrote it, so the seeding effect re-ran
  and cleared every photo the user chose. Wrap the body in `untracked()`.
- **Optional chaining short-circuits dependency tracking.** `this.pins()?.sync({
  stickers: this.stickers() })` registers *no* dependencies while `pins` is
  null, so the effect never runs again. Read signals into locals first.

### deck.gl + globe

- **deck's own `IconLayer` renders nothing under `_GlobeView` when
  `billboard: true`** (9.3.11). Reproducible standalone: same data draws 3 icons
  under `MapView`, 0 under `_GlobeView`, while a ScatterplotLayer beside it draws
  all 3. `StickerIconLayer` exists for this — it copies ScatterplotLayer's
  billboard vertex path, which does survive the globe.
- **`map.isStyleLoaded()` also waits for tiles**, so it is never true while the
  globe is spinning. Gate per-style setup on `map.getStyle()` returning non-null
  instead — that means "the style is parsed", which is the actual question.
- MapLibre `Marker`: `setLngLat()` **before** `addTo()`, or `addTo` throws and
  orphans the element at the origin.
- **A camera `offset` is only expressible while the globe is bigger than it.**
  `offset` says where the target lands relative to the map's centre, and on a
  sphere no rotation puts a surface point further from the disc's centre than
  its radius. At the resting zoom the whole earth is a ~308px disc on a phone,
  so asking for −317px to clear the bottom sheet is unsolvable: MapLibre
  answers by slamming the camera at the pole and past `minZoom`. Anything that
  has to clear a panel must zoom in as it moves (`PLACE_ZOOM`), never just
  re-aim the view that is already on screen.
- **A `position: fixed` overlay inside `.jpss-sidebar` is sized to the sidebar.**
  Its `backdrop-filter` makes it the containing block for fixed descendants
  (Filter Effects 2), and its `overflow: hidden` clips what is left — measured
  at 375×812: a `fixed; inset: 0` child comes back 375×630 at y=182. Both the
  photo viewer and the EXIF location prompt are mounted by `jpss-page` for this
  reason. A modal rendered from the composer or the sidebar has to be raised to
  the page.

### Spring / auth

- **`/error` must be in `resourceserver.permit-all`.** Spring forwards unhandled
  exceptions there and the forward re-enters the filter chain; without it every
  server fault reaches the client as `401`, so a missing table looks like an auth
  problem. All five services now list it.
- **spring-addons pins `redirect_uri` to one `client-uri`.** The reactive
  resolver rewrites it unconditionally (the servlet one short-circuits when
  unset), and unset falls back to a relative URI that Keycloak rejects with
  `Invalid parameter: redirect_uri`. `MultiHostAuthorizationRequestResolver`
  overrides the bean to retarget per request, gated by
  `bff.allowed-client-origins`.
- Adding a public domain takes **three** changes: `bff.allowed-client-origins`,
  `BFF_POST_LOGIN_PATTERNS` / `BFF_POST_LOGOUT_PATTERNS` (they default to "under
  `client-uri`" and would otherwise refuse the new host), and the Keycloak
  client's redirect URIs.

### Database / deploy

- **Production does not use this repo's `docker-compose.yaml`.** The Pi runs
  the compose file, nginx config and secrets scripts from the private
  `akira-image` repo, checked out at `~/akira`, with this repo cloned into
  `~/akira/repository/SpringBonk`. A compose or nginx change here reaches prod
  only if it is made there too. Service images and `akira-web` (nginx plus
  the four Angular builds, `DockerfileWeb`) are built by the `Images`
  workflow (arm64, pushed to GHCR), not on the Pi. A frontend change reaches
  prod by merging to main, waiting for that run, then deploying.
- **Backups are `pg_dumpall`, not per-database `pg_dump`.** The `pg-backup`
  sidecar dumps the whole cluster to `./backups` at local midnight and keeps 3.
  Cluster-wide because the dump then also carries `CREATE ROLE` with passwords —
  a per-database dump restored onto a cluster whose roles are gone has nothing to
  load into, and `init-db.sh` will not re-run to recreate them. Its image tag
  must be bumped alongside `postgres`: `pg_dumpall` refuses a newer server.
- **The sidecar mounts `backup/` the directory, never `backup/pg-backup.sh`.** A
  single-file bind mount is inode-pinned on Linux and `git pull` replaces files
  by rename, so a file mount silently keeps running the pre-pull script. It does
  not reproduce on Docker Desktop, which resolves shares by path.
- **The sidecar's healthcheck asserts a recent non-empty dump, not liveness.** A
  backup container sleeps 24h at a time, so a broken one is indistinguishable
  from a working one by process state; `find -mmin -1560 -size +1k` over
  `/backups` is the thing actually worth knowing. It also polls `pg_isready`
  itself before each dump, so `depends_on: service_healthy` is a convenience,
  not a requirement.
- **`pg-restore.sh` takes its target as an argument, and reads credentials from
  the Postgres container.** Neither is derived from the script's own location:
  backup paths and `.env` live wherever a given deployment puts them, so callers
  pass them in. Do not reintroduce a repo-relative default for either.
- **`init-db.sh` runs only on first initialisation of an empty volume.** On an
  existing Postgres, a new service's database and role must be created by hand;
  Liquibase makes tables, not databases or roles.
- **Liquibase changesets are immutable once applied.** New schema goes in a new
  file under `db/changelog/changes/`.
- **Postgres folds unquoted identifiers to lowercase.** A mixed-case role must be
  `CREATE ROLE "MixedCase"` and referenced with the same quoting, and the app's
  datasource username must match exactly.

## Conventions

- Liquibase owns DDL; Hibernate is `ddl-auto: validate`.
- Each service mirrors its Keycloak user into a thin local `keycloak_user`
  (id = `sub`), provisioned just-in-time via `KeycloakUserService.ensure()`.
- Row-level rules (you may only edit your own sticker) live in the service, not
  in `@PreAuthorize` — no authority grants them.
- Angular: standalone components, `ChangeDetectionStrategy.OnPush`, signals,
  zoneless. Templates use `@if` / `@for`.
- Comments explain *why*, especially where the obvious approach was tried and
  failed. Match the surrounding density.

## Local credentials

Keycloak admin `admin` / `randompassword` (`KEYCLOAK_ADMIN_PASSWORD` in `.env`).

Realm users `brice`, `brice2`, `brice3`, `igor` all have the password **`secret`**.
Use it. Do not reset them via the admin API — the hashes in the realm export are
the source of truth and a reset only diverges the running container from it
until the volume is recreated.

`brice` holds `DUNGEON_MASTER`, which is what gates every write in `spring-ooze`
and every edit control in the ooze finder (`realm_access.roles` → BFF
authorities → `/me` → `canEdit`). Without it the compendium renders read-only,
which looks like a broken editor rather than a permissions state.

**`--import-realm` skips a realm that already exists.** Keycloak keeps its data
in `auth-db` on the shared Postgres, not in a container volume, so editing
`keycloak/local-keycloak-realm.json` changes nothing on a stack that has already
run — the edit sits there looking applied. To pick it up:

```
docker compose stop keycloak
docker compose run --rm keycloak import \
  --file /opt/keycloak/data/import/local-keycloak-realm.json --override true
docker compose up -d keycloak
```

`--override true` **drops the realm and recreates it** ("Realm 'local-keycloak'
already exists. Removing it before import"). Anything added through the admin
console and not written back to the export is gone. That is the intended
direction — the file is the source of truth — but export first if you have been
clicking around.

`.env` is tracked and holds **local defaults only**. Production values live in
the deploy repo's own `.env`; never copy a real credential into this one.
