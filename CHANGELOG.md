# Changelog

## 1.0.0 - 2026-12-05

First release.

- Hooks `InstallSourceInfo#getInitiatingPackageName` and `#getInstallingPackageName` inside
  `com.google.android.projection.gearhead`
- Also covers the deprecated `ApplicationPackageManager#getInstallerPackageName(String)`
- Pass-through for values Android Auto already accepts, so genuine Play installs keep their record
- Diagnostic hooks on `getInstallSourceInfo(String)` and `getPackageSource()` that only log
- One-time self-test at Android Auto start, capped logging, no background work
