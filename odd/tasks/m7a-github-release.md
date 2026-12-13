# M7a — Open-source release on GitHub

Publish the e-reader as open source on the owner's GitHub so people can download the APK and
sideload it, with the Play Store coming later (M7b). Branch: `feature/m7a-github-release`
(work units only; push/PR/publish stay the owner's decisions).

## Specs

- **S1** (user request 2026-12-12, verbatim): "me gustaria publicar la app de codigo abierto en mi github para que la gente pueda descargar el apk e instalarlo en sus moviles. Aunque el plan original era ir directo a play store me gustaria que evaluaras si es viable hacerlo de esta manera (primero open source el github y en un futuro a play store) de ser asi actualiza la lista de pendientes y dime que falta y que deberiamos hacer a continuación". Scope it sets: GitHub-first distribution (downloadable APK), Play Store later — never Play first.
- **S2** (user decision 2026-12-12, verbatim option): "MIT (recomendada)" — the app's own code ships under the MIT license. Readium (BSD-3) and the Apache-2.0 libraries keep their own licenses and must be attributed (in-repo THIRD_PARTY_LICENSES/NOTICE).

## Tasks

- T1 · S1 · Release signing: release keystore + validated backup + gitignored `keystore.properties` + `signingConfig` on the release build + a release-signed APK that installs on a device · route: worker + gentle-ai-verify (`Risk: item 2 (credentials and the release signing chain)`) · commit: pending
- T2 · S1 · Release build hardening: R8/minify on (never exercised — every smoke ran debug), keep rules proven against Readium/Room/kotlinx-serialization, release smoke on a device · route: worker + gentle-ai-verify (`Risk: item 5 (R8 changes what the shipped bytecode is)`) · commit: pending
- T3 · S2 · Repository hygiene: LICENSE (MIT, the owner named as copyright holder), README (sideload instructions incl. "install unknown apps", minSdk 26), THIRD_PARTY_LICENSES/NOTICE (Readium BSD-3 verbatim from `ui/settings/ReadiumLicense.kt` + Apache-2.0 inventory = M7/R33), privacy note from `docs/DATA_SAFETY.md`, changelog · route: inline · commit: pending
- T4 · S1 · GitHub Release v0.1.0: create the repo, decide branch delivery, tag, publish signed APK + SHA-256 + notes (optional Actions CI = R31) · route: Ask first (publishing is the owner's explicit action) · commit: pending

## Log

- **L1** (2026-12-12, verbatim): "Antes de continuar, me gustaria publicar la app de codigo abierto en mi github para que la gente pueda descargar el apk e instalarlo en sus moviles. Aunque el plan original era ir directo a play store me gustaria que evaluaras si es viable hacerlo de esta manera (primero open source el github y en un futuro a play store) de ser asi actualiza la lista de pendientes y dime que falta y que deberiamos hacer a continuación". EVALUATION (parent, endorsed): viable and advisable — GitHub APK distribution does not block Play later, it validates the app on real phones (the T18 remainder), and M6/T11's backup/restore JSON covers data migration across signing keys. Two costs named up front: Android vitals reports nothing for sideloaded APKs (crash reporting for sideload builds stays an OPEN PRODUCT DECISION — the T14 zero-SDK decision stands for Play), and different signatures cannot update over each other (the README must say so; backup/restore is the migration path). Roadmap updated at 31c1675 (M7a/M7b split). LICENSE DECIDED at the T3-Ask, verbatim option: "MIT (recomendada)".
