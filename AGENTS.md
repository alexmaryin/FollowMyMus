# AGENTS.md — FollowMyMus

Kotlin Multiplatform (KMP) app targeting Android, iOS, Desktop (JVM).

## Modules

| Module | Role |
|---|---|
| `:composeApp` | Shared library — all common UI, domain, data layer |
| `:androidApp` | Thin Android wrapper, depends on `:composeApp` |
| `iosApp/` | iOS Xcode project (Swift entry point) |

## Key Commands

```shell
# Android debug build
./gradlew :androidApp:assembleDebug

# Desktop run (JVM)
./gradlew :composeApp:run

# Run all tests
./gradlew :composeApp:allTests

# Run JVM tests only
./gradlew :composeApp:jvmTest

# Clean + rebuild (needed after KSP / BuildKonfig changes)
./gradlew clean :composeApp:assembleDebug
```

iOS: open `iosApp/` in Xcode and run from there.

## Setup Requirements

- **JDK 21** — enforced by `jvmToolchain(21)` in `composeApp/build.gradle.kts`
- **`local.properties`** at project root — required by BuildKonfig plugin:
  ```
  projectId=<supabase-project-id>
  publishableKey=<supabase-publishable-key>
  secretKey=<supabase-secret-key>
  ```
  Without these the build fails. Values are Supabase credentials.

## Architecture

See [openspec/architecture.md](openspec/architecture.md) for the full architecture reference.

## Project Skills (`.agents/skills/`)

This project keeps its agent skills under `.agents/skills/<skill-id>/SKILL.md`. OpenCode discovers that
directory automatically (project compatibility path), and supporting files (`references/`, `scripts/`,
`assets/`, samples) live beside each `SKILL.md`.

**Rule:** before working in a skill's domain, load the matching skill with the `skill` tool using the
exact directory ID (e.g. `decompose`, `kmp-unit-testing`, `supabase-postgres-best-practices`). Do not rely
on memory when a skill covers the task. When a skill points to a relative file, read it from its base
directory.

Catalog by domain:

| Domain | Skill IDs |
|---|---|
| Compose / UI | `kmp-compose-components`, `compose-adaptive-layouts`, `edge-to-edge`, `frontend-design`, `design`, `android-ui-screenshot-verify` |
| Decompose / navigation | `decompose` |
| Kotlin language | `kotlin-coroutines`, `kotlin-flows` |
| Data / backend | `kmp-data-layer`, `kmp-error-handling`, `supabase`, `supabase-postgres-best-practices`, `dependency-conflict-resolver` |
| Android platform | `android-background` |
| Testing | `kmp-unit-testing`, `kmp-integration-testing`, `kmp-ui-testing`, `android-ui-testing` |
| Migration / tooling | `kmp-migration`, `kotlin-tooling-agp9-migration` |
| Planning / docs | `careful-planning`, `architecture-decision-record`, `agent-onboarding`, `project-breakdown` |
| OpenSpec | `openspec`, `openspec-propose`, `openspec-apply-change`, `openspec-explore`, `openspec-ff-change`, `openspec-continue-change`, `openspec-update-change`, `openspec-sync-specs`, `openspec-verify-change`, `openspec-archive-change` |

Explicit-invocation-only skills (`disable-model-invocation: true`): they are hidden from the
auto-advertised skill list but remain registered and **can still be loaded explicitly by ID** with the
`skill` tool when the user asks for them or when the task clearly matches:

- `review` — user asks to review a diff / PR (`/review`)
- `issue` — turn a rough idea/bug into a ticket (`/issue`)
- `never-again` — turn code feedback into a permanent check (`/never-again`)
- `openspec-artifact-review` / `openspec-artifact-review-light` — review an OpenSpec change's artifacts

## KSP Codegen

Koin annotations and Room both use KSP. Generated common metadata goes to:
`composeApp/build/generated/ksp/metadata/commonMain/kotlin`

If you add a new `@Module`, `@Single`, `@Factory`, or `@Component` annotation, run a build to regenerate. The `ksp*` tasks depend on `kspCommonMainKotlinMetadata`.

## Tech Stack (versions)

| Library | Version |
|---|---|
| Kotlin | 2.3.10 |
| Compose Multiplatform | 1.11.0-alpha04 |
| AGP | 8.12.3 |
| Koin | 4.1.1 |
| KSP | 2.3.0 |
| Supabase BOM | 3.4.1 |
| Ktor | 3.4.1 |
| Decompose | 3.4.0 |
| Room | 2.8.4 |
| Coil | 3.4.0 |
| kotlinx-coroutines | 1.10.2 |
| MockK | 1.14.9 |

## Supabase Breaking Change — Data API Exposure (Oct 30, 2026)

Starting **October 30, 2026**, Supabase will no longer auto-expose new tables in the `public` schema to the Data API (PostgREST). Explicit `GRANT` statements will be required.

### Impact on this project

- **Table**: `favorite_artists` (used via `supabase.from()` in `DefaultSupabaseDb.kt`)
- **Existing table**: keeps current grants, stays reachable
- **New tables**: will NOT be reachable via Data API without explicit `GRANT`

### Required action for any new table in `public`

```sql
grant select, insert, update, delete on public.your_table to anon, authenticated, service_role;
alter table public.your_table enable row level security;
create policy "your_policy" on public.your_table for all to authenticated using (true);
```

See `docs/issues/supabase-change.md` for full details.

## OpenSpec

This project uses [OpenSpec](https://github.com/Fission-AI/OpenSpec) for spec-driven change management.

- `openspec/specs/` — main capability specs (one file per capability: `releases`, `media`, `paging`, etc.)
- `openspec/changes/` — active changes (proposal, design, specs delta, tasks)
- `openspec/changes/archive/` — archived changes (one per day: `YYYY-MM-DD-<name>/`)
- Skills (in `.agents/skills/`): `openspec` (start here), `openspec-propose`, `openspec-apply-change`,
  `openspec-archive-change`, `openspec-explore`, `openspec-continue-change`, `openspec-ff-change`,
  `openspec-update-change`, `openspec-sync-specs`, `openspec-verify-change`, plus explicit-only
  `openspec-artifact-review` / `openspec-artifact-review-light`
