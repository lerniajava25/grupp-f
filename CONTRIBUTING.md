# Contributing to KommunFix

Read [AGENTS.md](AGENTS.md) first. It describes the architecture, TDD workflow, the test rule and
security/GDPR requirements that apply to everyone (humans and AI agents).

## Until the presentation (2026-12-18)

**All work goes to `demo`**, frontend and backend: branch from an up-to-date `demo` and open the pull
request against `demo`. `main` is frozen, and `main` and `demo` are never merged into each other. The
rest of this file describes how we work with `main` after the presentation. See the top of
[AGENTS.md](AGENTS.md) and [docs/demo.md](docs/demo.md).

## Branches

Never commit or push directly to `main`. Create a short-lived branch from an up-to-date `main`:

| Prefix | Use for | Example |
|--------|---------|---------|
| `feature/` | New functionality | `feature/report-image-upload` |
| `fix/` | Bug fixes | `fix/health-content-type` |
| `chore/` | Tooling, config, docs, dependencies | `chore/project-foundation` |

Use lowercase and hyphens. One topic per branch.

## Commits: Conventional Commits

Format: `<type>(optional scope): <short summary in imperative mood>`

```
feat(report): accept image upload for a report
fix(health): return JSON content type
test(report): cover missing location validation
chore: add docker-compose for PostGIS and Garage
docs: explain Garage bucket setup
```

Common types: `feat`, `fix`, `test`, `refactor`, `docs`, `chore`, `ci`, `build`.
Breaking changes: add `!` after the type (`feat!: …`) and explain in the body.

## Workflow

1. `git switch main && git pull`
2. `git switch -c feature/<topic>`
3. Work test-first (Red → Green → Refactor). Commit at green.
4. `./mvnw verify` (from the repo root) must pass locally. It runs the same tests and quality gates
   as CI. Fix formatting with `./mvnw spotless:apply`.
5. Push and open a pull request to `main`. Fill in the PR template checklist.
6. **Merge when all required checks pass:** `ci`, `frontend`, `codeql`, `gitleaks`, `test-guard`,
   `migration-guard` (details in [AGENTS.md §7](AGENTS.md#7-quality-gates-and-merging)). CI is the merge gate, so no
   general review is required.
   If a check fails, read the **CI report comment** on the PR: it explains each failure in Swedish
   and ends with a prompt you can paste into an AI agent.
7. **Exception: changes in another member's area need that member's approval** (an approving review
   on the PR). See the ownership areas in [AGENTS.md §7](AGENTS.md#ownership-areas).
8. **Never weaken or skip checks to get green:** no skipping, disabling, lowering thresholds, adding
   exclusions or renaming required jobs. Fix the code instead. Changing a gate needs explicit human
   approval with a reason in the PR.
9. Prefer squash-merge; delete the branch afterwards.

## Things that need explicit approval

Dependencies, database schema, CI (including quality-gate settings), security configuration and
any change to existing tests need explicit human approval in the PR. For test changes, a human adds
the label `tests-change-approved`; otherwise the `test-guard` check fails.
Dependabot opens weekly update PRs for Maven and GitHub Actions; merging one is the human approval
for that dependency change. See [AGENTS.md §5](AGENTS.md#5-changes-that-require-explicit-human-approval).
