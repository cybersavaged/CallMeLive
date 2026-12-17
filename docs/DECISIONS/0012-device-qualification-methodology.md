# 0012 — Manual adb-driven device qualification with in-app JSON evidence export

Date: 2026-12-15 · Status: Accepted · Build: 003.1

## Decision

Qualify CallMeLive on physical devices with a **manual, adb-assisted scenario
procedure** (docs/DEVICE_VALIDATION_REPORT.md), where each scenario captures
its evidence through an **in-app JSON report export** plus targeted `adb`
commands, instead of building an automated on-device test suite (Espresso/
UIAutomator) or adopting a remote device farm now.

Concretely, Build 003.1 adds:

- `diagnostics/DeviceValidationReport.kt`: `DeviceFactsCollector` (static
  device facts: manufacturer, model, Android/SDK, hardware, `Build.SOC_MODEL`
  on API 31+, ABIs, display geometry, an emulator flag) and
  `DeviceValidationReport` (deterministic, dependency-free JSON writer,
  `schema: callmelive-device-report/1`, plus an app-private-directory save
  helper).
- `DiagnosticsCollector.validationReportJson()`: one call that produces the
  complete report (device facts + live performance snapshot) for capture.
- A `Save report` button in `MainActivity` that writes the report to
  `Android/data/com.callmelive.debug/files/validation/` (no storage
  permission; retrieved with `adb pull`).

## Rationale

- **The pipeline cannot be automated end-to-end without hardware.** Camera
  lifecycle is not simulatable under Robolectric (docs/TEST_PLAN.md "Camera
  lifecycle tests"), and no physical device or emulator is attached to CI.
  An automated UI test suite would test nothing real until devices exist,
  while a manual procedure with mandatory evidence produces trustworthy
  results the moment hardware is available.
- **Screenshots alone are not measurement.** The diagnostics overlay already
  computes median/p95 per stage; a JSON export makes those numbers
  machine-readable, timestamped, and attributable to a device profile —
  the fields the compatibility matrix requires.
- **Emulator isolation is enforced by the data, not by trust.** The report
  records an emulator flag (`fingerprint/model/hardware` markers); the
  reporting rules forbid recording an emulator report as a device result.
- **No new permissions, no new dependencies.** The app-specific external
  files directory needs no permission and the JSON writer is ~150 lines of
  Kotlin, avoiding a JSON library dependency for a debug-only surface.
- **Privacy preserved.** The report contains performance counters and device
  identifiers only — never frames, landmarks or coordinates (regression
  guard: `CameraPrivacyPolicyTest`, DV-16 logcat audit).

## Alternatives considered

- **Espresso/UIAutomator device suite in CI**: rejected for now — CI has no
  attached devices; camera-dependent assertions would be skipped or fake.
  Revisit once a persistent device lab exists.
- **Firebase Test Lab / device farm**: rejected for now — cost, and hosted
  devices do not provide the controlled lighting/scene setup the visual
  quality scenarios (VQ-01…) require. Still an option for later
  broad-compatibility sweeps.
- **Extended logcat-based telemetry instead of file export**: rejected —
  conflicts with the logcat privacy audit (DV-16) and is harder to collect
  reliably than `adb pull` of a single JSON file.

## Consequences

- Device validation is executed by a human following
  docs/DEVICE_VALIDATION_REPORT.md; the evidence trail (report JSONs,
  screencaps, screen recordings) lives with the report, not in CI.
- `Build.SOC_MODEL` is API 31+; on API 26–30 devices the report records
  `socModel: "unknown"` and the tester records the chipset manually
  (docs/DEVICE_COMPATIBILITY_MATRIX.md).
- The report schema is versioned (`callmelive-device-report/1`); future
  measurement additions (e.g. render-thread timings, thermal readings)
  extend the schema with a version bump, never by silently reinterpreting
  fields.
