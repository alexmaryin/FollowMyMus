# Decompose skill package

Targets **Decompose 3.7.0** / **Essenty 2.7.1** / **Compose Multiplatform 1.13.0**.

- `SKILL.md` — router: rules, workflow, task → reference table, repo-specific conventions.
- `references` — one focused file per topic: steps, canonical snippet, pitfalls. Pure Decompose/Essenty knowledge, portable across projects.
- `samples` — standalone illustrative Kotlin files (not compiled here). `samples/README.md` maps each sample to references and dependencies.

## Reading order for a new feature

1. `references/components.md` + `references/navigation-overview.md`
2. The chosen `navigation-*.md`
3. `state-preservation.md` / `instance-retaining.md` / `scopes.md` as needed
4. `extensions-compose.md`
5. `version-and-imports.md` before finishing

Each reference links its official source doc (arkivanov.github.io/Decompose, developer.android.com Compose state guides).