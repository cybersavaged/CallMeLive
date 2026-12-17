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

- Resolve each needed android-all jar via its own detached Gradle configuration:
  `org.robolectric:android-all-instrumented:14-robolectric-10818077-i7` (SDK 34,
  matching Robolectric 4.14.1) and
  `org.robolectric:android-all-instrumented:15-robolectric-12650502-i7` (SDK 35,
  the app `targetSdk`, which Robolectric resolves while loading the app package
  even when the sandbox runs on SDK 34). A shared configuration would
  version-conflict resolve them (same group:name) down to a single jar.
- Copy them into `app/build/robolectric-deps` via a registered `Copy` task that
  every `Test` task depends on, and set the `robolectric.dependency.dir` system
  property so Robolectric never fetches over the network at test time.
- Keep the memory-info seed in `CallMeLiveApplicationTest` (correct usage of
  the Robolectric shadow).

## Consequences

- Unit tests are hermetic: identical behavior regardless of Maven Central
  availability; faster, reproducible CI.
- Robolectric version upgrades must update the pinned jars deliberately (one
  per SDK level the tests or the app manifest touch).
- During bring-up, two silent pitfalls were hit and fixed: a custom
  configuration without `isCanBeResolved = true` makes the copy contribute no
  files, and version-conflict resolution drops the lower android-all version
  from a shared configuration. Both are encoded in `app/build.gradle.kts`.
