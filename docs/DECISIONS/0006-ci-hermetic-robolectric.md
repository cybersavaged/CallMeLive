# 0006 — Hermetic Robolectric dependency resolution (CI)

Date: 2026-12-14 · Status: Accepted · Build: 001.1

## Context

CI run for commit `5693501` failed with `MavenArtifactFetcher ... IOException`
from Robolectric's runtime download of the `android-all-instrumented` jar from
Maven Central. Unit tests had a hidden network dependency; five previously
passing tests failed together. Run 2 (`1c4b110`) also exposed a real test bug:
`CallMeLiveApplicationTest` asserted Robolectric device memory without seeding
`ActivityManager.MemoryInfo` (fixed by the `5693501` seed).

## Decision

- Declare a `robolectricDeps` Gradle configuration pinning
  `org.robolectric:android-all-instrumented:14-robolectric-10818077-i7`
  (the pre-instrumented android-all jar matching Robolectric 4.14.1 / SDK 34).
- Copy it into `app/build/robolectric-deps` before each `Test` task and set the
  `robolectric.dependency.dir` system property so Robolectric never fetches
  over the network at test time.
- Keep the memory-info seed in `CallMeLiveApplicationTest` (correct usage of
  the Robolectric shadow).

## Consequences

- Unit tests are hermetic: identical behavior regardless of Maven Central
  availability; faster, reproducible CI.
- Robolectric version upgrades must update the pinned jar deliberately.
