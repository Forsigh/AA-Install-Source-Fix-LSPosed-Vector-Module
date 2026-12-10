# AA Install Source Fix - LSPosed / Vector Module

An LSPosed / Vector module that stops Android Auto from asking who installed an app.

If you have ever sideloaded a car app and watched Android Auto ignore it while the same APK works
fine on a friend's phone, this module is the missing piece. It does not fake a Google installer, it
does not touch your system partition, and it does not rename anything. It simply answers Android
Auto's question differently, inside Android Auto's own process.

## The problem

Since Android Auto 11, a sideloaded app is accepted only when the install session says it came from
Google's own installer:

```java
pm.getInstallSourceInfo(pkg).getInitiatingPackageName()  // must be com.google.android.packageinstaller
```

That package exists on Pixel and Samsung firmware. Xiaomi, and a fair few other Chinese ROMs, ship
`com.android.packageinstaller` and `com.miui.packageinstaller` instead, so on those phones every
sideload is refused no matter how you installed it. Morphe's "install as Play Store", KingInstaller,
Shizuku, `adb install -i`, InstallerX: all of them produce the same result, because they can only
write the *installer* field, and Android Auto reads the *initiator* field, which no `pm` flag can set.

The usual workaround is to put a package literally named `com.google.android.packageinstaller` on
the phone so the install record looks right. It works, but you are now carrying an impostor Google
package that HyperOS security, Play Protect and various banking apps are entitled to dislike, and in
practice they delete it.

This module takes the other route.

## What it does

Inside `com.google.android.projection.gearhead`, and only there, it rewrites the answers:

| API | What Android Auto now sees |
|---|---|
| `InstallSourceInfo#getInitiatingPackageName()` | `com.google.android.packageinstaller` |
| `InstallSourceInfo#getInstallingPackageName()` | `com.android.vending` |
| `ApplicationPackageManager#getInstallerPackageName(String)` | `com.android.vending` |
| `InstallSourceInfo#getPackageSource()` | left alone, logged only (diagnostic) |
| `ApplicationPackageManager#getInstallSourceInfo(String)` | left alone, logged only (which apps AA asks about) |

A real Play installation keeps its truthful record: the hook reads the real value first and passes
it through if it is already one of the two strings Android Auto accepts. Only genuine sideloads get
rewritten.

Nothing is patched on disk. Android Auto's obfuscated classes are never referenced, so an app update
cannot break the module by renaming things. The only thing that would break it is Google changing
which API they consult.

## Requirements

- Android 13 or newer (the module targets `InstallSourceInfo`, which landed in API 30, and is built
  against SDK 36)
- LSPosed (JingMatrix fork works), Vector, or any runtime that supports the modern `libxposed` API
  (API 101+, target 102)
- Root. This is a framework hook, it needs Zygisk/KernelSU-style injection
- Scope is fixed in the APK (`staticScope=true`): `com.google.android.projection.gearhead`

## Install

1. Install the APK from [Releases](../../releases).
2. Enable it in LSPosed / Vector. The scope is already correct, so there is nothing to tick.
3. Force-stop Android Auto once, or just wait for the next start. The hook is installed when the
   process loads.

## Checking that it is working

The module is deliberately chatty for the first few calls and silent afterwards. In logcat:

```
aahook: AA queried install source of com.example.patchedapp
aahook: getInitiatingPackageName real=com.android.shell -> com.google.android.packageinstaller
aahook: getInstallingPackageName real=null -> com.android.vending
aahook: self-test com.google.android.projection.gearhead initiating=com.android.vending (kept) installing=com.android.vending (kept)
```

`(kept)` means the app was already a legitimate Play install and was left alone. The `self-test`
line is produced once per Android Auto start, so you can confirm the module is live without waiting
for a car session.

## What this module does not do

Worth being straight about, because it saves time:

- **It does not make Android Auto accept apps that are not car apps.** Android Auto independently
  validates what an app declares. You will still see `CAR.VALIDATOR: Package DENIED; Uses for MEDIA
  not defined [some.app]` for apps that lack the right manifest entries. This module only removes the
  install-source objection; it cannot invent car capabilities.
- **It does not change any APK's signature.** A patched build still cannot update over the Play
  version (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) and the Play Store will never update it afterwards.
  If you want patched code and an untouched Play record at the same time, bind-mount the patched APK
  over the stock one instead of reinstalling.
- **It does not hide root.** It has nothing to do with Play Integrity, and it does not make a phone
  look unrooted.

## Performance

Every hook is request-response: it runs the real method, compares the result against a two-element
array, and returns. There is no polling, no timer, no service, no wake lock, and nothing runs at all
while Android Auto is closed. The module lives inside AA's process and dies with it. Logging is
capped in code (12 lines per getter, 60 for the query hook), so it cannot become a background writer.
The APK is about 17 KB.

## Uninstall

Disable it in LSPosed/Vector and force-stop Android Auto. Nothing outside the AA process was ever
modified, so there is nothing to clean up. Apps installed while the module was active keep their
existing install record either way.

## Building

No Gradle needed. `build.sh` runs `javac`, `d8`, `aapt2`, `zipalign` and `apksigner` directly:

```bash
export JAVA_HOME="/path/to/jdk-21"
export ANDROID_HOME="/path/to/android-sdk"
./build.sh
```

You need `libs/libxposed-api.jar` (from the libxposed API project) and your own keystore in `keys/`.
Set `AAHOOK_KS_PASS` to that keystore's password; `build.sh` generates a fresh keystore if none exists.
The module's own source is one file: `module/src/io/github/forsigh/aahook/Module.java`.

## Credits and licence

Built on the [libxposed API](https://github.com/libxposed/api) used by LSPosed and Vector. The idea of deleting the check instead of satisfying it comes from the older practice of planting a
fake `com.google.android.packageinstaller`. This is the same outcome without the impostor package.

MIT. Do what you like with it, no warranty.
