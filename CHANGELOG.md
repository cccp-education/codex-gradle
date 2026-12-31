# Changelog

All notable changes to `codex-gradle` are documented in this file.

The format is based on [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed

- Re-pinned workspace catalogue to 0.0.281 and conventions workspace plugin to 0.0.62; locks refreshed.
- CNV-20.7 guard deduplication: removed the local `CodexPluginPublicationTest`
  copy in favour of the convention `verifyPublishedPin` guard;
  `verifyNoGuardDuplication.enabled=true` is now durably activated in
  `gradle.properties`.

### Added

- Adoption of the `education.cccp.build.hygiene` convention (CNV-HYG-3 rollout):
  `verifyActionsPinned` scans the repository `.github/` tree,
  `verifyChangelogEntry` validates this root `CHANGELOG.md`, and `verifyEvals`
  stays a zero-fixture no-op; all three are wired to `check`. The convention is
  consumed from the `conventions-gradle` source tree via a conditional
  `includeBuild` (`.deps/conventions-gradle/conventions-plugin` in CI, sibling
  fallback locally) with no release or version bump. Every Gradle CI job checks
  out the source tree into `.deps/conventions-gradle` first.
- GitHub Actions pinned by full commit SHA across `.github/workflows/test.yml`
  and the composite action `.github/actions/checkout-conventions-source`.

### Validation

- Local gates: `compileKotlin compileTestKotlin ktlintCheck validatePlugins --offline`
  and `verifyActionsPinned verifyChangelogEntry verifyEvals --offline` green.
- CI proof: manual `test.yml` run documented in the session report.
