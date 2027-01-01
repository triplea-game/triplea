# .build/ — Static Analysis & Code Style Configs

This directory holds the PMD ruleset and IDE formatter settings (Eclipse).

## Files

| File | Purpose | Applied via |
|------|---------|-------------|
| `pmd.xml` | PMD rules: naming, switches, empty blocks, unused code | `triplea-base-project` convention plugin; any violation fails the build |
| `eclipse/` | Eclipse IDE formatter and import order settings | Manual IDE import (not build-enforced) |

## code-convention-checks/

The `check-custom-style` bash script runs grep-based style checks beyond what
PMD covers. It is **not wired into the Gradle build** — the root
`verify` script (and so CI) runs it after Gradle.

### Active checks (enabled in the script)
- **Unused `@Slf4j` annotations** — flags files with `@Slf4j` but no `log.` usage
- **Static imports in tests** — flags `Mockito.when(...)` etc. that should be statically imported
- **`javax.annotation.Nonnull` over `lombok.NonNull`** — enforces consistent null annotation
- **LF line endings in git** — flags text files committed with CRLF (fix with `git add --renormalize <file>`)
- **`isEmpty()` over `size() == 0`** — flags `size()` compared with 0 or 1
- **Links in the docs** — flags relative Markdown links to files or folders that do not exist (anchors are not checked)
- **Gradle paths in the docs** — flags `gradlew` commands with nested project paths like `:game-app:game-core` (projects are flat: `:game-core`)

### Checks on added lines only (existing code has violations)
These look only at the lines added to `src/main/java` since `CHECK_BASE`, uncommitted changes
and new files included. `CHECK_BASE` defaults to `origin/main`; set it if your main branch is
elsewhere, eg: `CHECK_BASE=upstream/main`. CI uses `HEAD^1`, the target branch of the pull
request.
- Prefer `List.of()`/`Map.of()`/`Set.of()` over `Collections.*` methods
- Assign collections to interface types (e.g. `List` not `ArrayList`)
- Use `org.triplea.report.Report` instead of a logger (`@Slf4j`, `@Log`)
- Get UI texts from `I18n` instead of hardcoding them (see `docs/development/i18n_languages.md`)

### Style include files
- `style.include/concrete-collection-types` — grep patterns for concrete collection assignments
- `style.include/disallowed-collection-calls` — grep patterns for legacy `Collections.*` calls
- `style.include/hardcoded-ui-texts` — grep patterns for UI components created with a literal text

## translation-gaps

Lists the UI texts that German, French or Italian do not translate yet. Run it with
`just translation-gaps`.

## Key rules to follow when writing Java code

- **Naming**: camelCase members/params/locals; type parameters are one capital letter or end in `T` (eg: `ViewDataT`)
- **Switch statements** must be exhaustive or have a default case; fall-through is flagged
- **Empty catch blocks** must name the variable `expected` or `ignored`, or hold a comment
- **No unused** parameters, local variables, or private fields
- **Use `javax.annotation.Nonnull`**, not `lombok.NonNull`
- **Static import** test utilities: `when(...)` not `Mockito.when(...)`
- Star imports and modifier order are fixed by `./gradlew spotlessApply`
