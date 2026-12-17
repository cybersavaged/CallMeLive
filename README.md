# CallMeLive

AI face-transformation video app for mobile. Android first. All face processing
runs on-device — the app declares no INTERNET permission, so frames can never
leave the phone.

## Status

| Build | Scope | State |
|---|---|---|
| 001 | Camera preview foundation (CameraX, permissions, diagnostics) | Done |
| 001.1 | Foundation stabilization (CI, tests, lifecycle review) | Done |
| 002 | On-device face perception (detection, 468-pt landmarks, alignment, tracking) | Implemented — device validation pending |
| 003 | Offline face warp & compositing (face-width effect, GPU preview, CPU reference) | Implemented — device validation pending |
| 003.1 | Device validation & performance qualification framework (scenario catalog, JSON evidence export, compatibility matrix) | Framework done — physical-device execution pending |
| 003.2 | Integration stabilization (Builds 001–003.1 merged to `main`, pipeline audit, renderer mesh-ownership fix) | Done — release candidate on `main`, device qualification pending |
| 004 | Physical-device qualification & performance baseline (model/acceleration/thermal evidence, qualification tooling, DV-17 + T0–T4 procedures) | Implemented — physical-device execution pending |

## Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — module map, data flow, warp engine, frame-buffer strategy
- [docs/PRODUCT_SPEC.md](docs/PRODUCT_SPEC.md) — build scope and coordinate-system contract
- [docs/TEST_PLAN.md](docs/TEST_PLAN.md) — automated tests + physical device matrix
- [docs/DEVICE_VALIDATION_REPORT.md](docs/DEVICE_VALIDATION_REPORT.md) — physical-device scenario catalog (DV/VQ), evidence rules, execution log
- [docs/DEVICE_COMPATIBILITY_MATRIX.md](docs/DEVICE_COMPATIBILITY_MATRIX.md) — low/mid/high-tier device matrix (pending execution)
- [docs/REPOSITORY_ASSESSMENT.md](docs/REPOSITORY_ASSESSMENT.md) — findings from the latest repo state
- [docs/MODEL_LICENSE_REGISTER.md](docs/MODEL_LICENSE_REGISTER.md) — models & runtime, licenses, provenance
- [docs/PERFORMANCE_REPORT.md](docs/PERFORMANCE_REPORT.md) — what is measured and what is not
- [docs/PRIVACY_AND_SAFETY.md](docs/PRIVACY_AND_SAFETY.md) — enforced privacy guarantees
- [docs/DECISIONS/](docs/DECISIONS/) — architectural decision records (incl. 0013: integration order & stabilization)

## Build

```
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

CI runs these on every push (GitHub Actions, `Android CI`).
