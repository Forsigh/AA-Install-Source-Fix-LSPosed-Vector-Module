# Changelog

## 1.0.0 - 2026-12-10

Repository release. Same hooks as the 2026-12-05 build, with two packaging changes required to be
listed in the Xposed Module Repository:

- Application id is now `io.github.forsigh.aahook` (was `com.forsigh.aahook`)
- Release tag follows the repository convention `versionCode-versionName`

If you installed the earlier build, uninstall `com.forsigh.aahook` first: the package id changed, so
the two are separate apps and running both would hook Android Auto twice.

## 1.0.0 - 2026-12-05

First release.

- Hooks `InstallSourceInfo#getInitiatingPackageName` and `#getInstallingPackageName` inside
  `com.google.android.projection.gearhead`
- Also covers the deprecated `ApplicationPackageManager#getInstallerPackageName(String)`
- Pass-through for values Android Auto already accepts, so genuine Play installs keep their record
- Diagnostic hooks on `getInstallSourceInfo(String)` and `getPackageSource()` that only log
- One-time self-test at Android Auto start, capped logging, no background work
