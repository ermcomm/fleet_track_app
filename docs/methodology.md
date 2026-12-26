# Development methodology

## Working cycle

1. Read the current behaviour and limitations, inspect the code and `git status`,
   and identify the smallest complete user-visible change.
2. State any new assumptions. Defaults may be selected for this prototype, but
   label tuning values as provisional and record them in architecture and tests.
3. Implement domain decisions in plain Kotlin; keep Android APIs in adapters and
   the foreground service. Keep UI rendering independent from tracking lifetime.
4. Add behaviour-focused tests for decisions or lifecycle/storage guarantees
   touched by the change. Test failure paths and transition boundaries, not just
   field getters or implementation-shaped assertions.
5. Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Fix
   failures, inspect lint, and rerun relevant checks after corrections.
   In Windows PowerShell use `.\gradlew.bat` for the same tasks.
6. Test the affected behaviours on physical fleet phones when claiming operational
   readiness. Record handset, OS, settings, duration and observed gaps.
7. Update documentation in the same change and report the checks actually run,
   along with any remaining limitations. Never describe simulated fixes as a road test.

## Engineering choices

- Kotlin application code and Kotlin Gradle scripts; keep the working Gradle/AGP
  baseline unless an upgrade is needed and verified. Pin dependency versions.
- Native Android views retain a small dependency set for this one-screen app.
  Avoid introducing Compose, a DI framework or a backend for the logging prototype.
- Explicit GPS/network provider selection implements the requested priority.
  Do not swap to fused high-accuracy requests without discussing the changed
  source-selection semantics.
- Prefer immutable measurement records and nullable absent values. Preserve
  units at the collection boundary; perform UI/protocol conversions explicitly.
- Single-writer SQLite stores the bounded log and independent delivery queue.
  Use simulated transports in tests. Verify live acceptance on a dedicated
  test object before relying on the server response.
- Use an ongoing notification and visible Start/Stop controls. No automatic boot
  start or location upload should appear as an incidental implementation change.

## Documentation maintenance

| Change | Documents to update |
| --- | --- |
| Driver controls, build prerequisites or limitations | `README.md` |
| Selection, lifecycle, permissions, schema or measurements | `docs/architecture.md` |
| Commands, tests, device results or known unverified behaviour | `docs/testing.md` |
| Endpoint, protocol, units, authentication or queue semantics | `docs/gpswox.md` |
| Workflow or contribution rules | `docs/methodology.md`, `AGENTS.md` |
| Significant decision or remaining milestone | `docs/decisions.md` |
| Agent onboarding, development environment or handoff status | `docs/handoff.md` |

Keep one authoritative location for configurable values (`TrackingConfig`) and
keep its documented table synchronized. Review source links when Android or
server requirements change. Do not copy secrets or real trip logs into fixtures.
