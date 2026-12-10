# Audit: getting AA Install Source Fix into LSPosed module repositories

Date: 2026-12-10. Scope: research and gap analysis only, nothing changed.

## 1. Where modules actually get discovered

| Repository | Who sees it | Submission route | Cost |
|---|---|---|---|
| **Xposed-Modules-Repo** (feeds `modules.lsposed.org`, 1651 modules, rebuilt daily from GitHub releases) | Every LSPosed / Vector user through the Manager's Repository tab | GitHub issue titled `[submission] <application-id>` against `Xposed-Modules-Repo/submission`; a bot creates the mirror repo and invites the author | Low, but needs a conforming app id |
| **Androidacy Module Manager (AMM)** | Its own app + site, separate audience | Application form at androidacy.com/module-repository-applications/ | Medium, independent review |
| **IzzyOnDroid** (an F-Droid repo) | F-Droid client users | RFP issue; they build from source | High: build must be reproducible from the repo |
| **magisk.dev/lsposed**, assorted "best LSPosed modules" lists | Browsers | None, they scrape or hand-curate | Free once (1) is listed |

Route (1) is the one that matters. `modules.lsposed.org` is not a separate site — it is generated from the GitHub releases of the repos in the `Xposed-Modules-Repo` organisation, and that is the list LSPosed Manager displays.

## 2. What the official repo requires (from its README)

- Issue titled `[submission] <application-id>`; the bot then creates a repo named after the package, sets the module name as description, and invites the author as maintainer.
- **Application id rule**: reverse-domain notation must use a domain you own, with a TXT record `lsposed-modules-repo-verification=<github-username>` on the root domain. If you own no domain, the accepted escape hatch is the `io.github.<username>` prefix.
- Repo content: a `SUMMARY` file (shown on the front page), a `README.md`, and no source code.
- Every release: tag `[versionCode]-[versionName]`, changelog as release body, APK attached as an asset. The bot auto-corrects the tag only when the release is (re)submitted with the APK.
- An incomplete repo is not shown. Listing appears within 3 working days.

## 3. State of our module today

Repo: `Forsigh/AA-Install-Source-Fix-LSPosed-Vector-Module` (public, MIT, v1.0.0, release asset present).

| Requirement | Status |
|---|---|
| Public source repo with README | have |
| Licence | MIT, fine, no copyleft requirement in the rules |
| Release with APK asset | have (`v1.0.0`) |
| `META-INF/xposed/module.prop` | have — `minApiVersion=101`, `targetApiVersion=102`, `staticScope=true`, `autoHotReload=false` |
| Application id conforms | **no** — `com.forsigh.aahook` uses a domain not owned, and is not `io.github.*` |
| Release tag `[versionCode]-[versionName]` | **no** — ours is `v1.0.0`, must be `1-1.0.0` |
| `SUMMARY` file in the mirrored repo | **missing** (created with the mirror, must be written) |
| Domain TXT verification | not applicable if we go the `io.github` route |

## 4. The one real decision: the application id

The rules leave exactly one cheap path: rename `com.forsigh.aahook` to `io.github.forsigh.aahook`. Everything else about the module is agnostic to it — the hooks are keyed to Android Auto's classes, not to our own package.

Cost of renaming:
- New package = new install; anyone on `com.forsigh.aahook` gets no update and must uninstall/reinstall (no data to lose; module stores nothing).
- Vector/LSPosed scope must be granted again for the new package.
- README, release notes and any links need the new id.
- One rebuild and re-sign, then a fresh release tagged `1-1.0.0`.

Alternative, if the id must stay: own a domain, put a TXT record on it, and use that domain in the package. That means buying a domain and changing the id anyway.

## 5. Risks and unknowns

- **Maintainership sits on his GitHub.** The bot invites the author to a repo inside the `Xposed-Modules-Repo` organisation; accepting the invite and being able to publish there is his account's action, not something an agent can do for him.
- **Submitting is a GitHub write.** Under the standing rule, nothing touches GitHub (issues, releases, repos) without an explicit instruction in that conversation.
- **Review is not guaranteed.** The org can reject; two of the most common reasons are a dead app id and an APK that does not match the release tag.
- **No regressions expected in the hooks**, but the rename must be verified on the phone (module loads, AA still sees the injection) before the submission release is cut.

## 6. Suggested order, when he says go

1. Rename the package to `io.github.forsigh.aahook`; rebuild; install on the phone and confirm it still hooks.
2. Add `SUMMARY` (one sentence) and update README with the new id.
3. Re-release as `1-1.0.0` with the APK attached.
4. Open the `[submission]` issue; accept the org invite when it lands.
5. After listing appears, optionally file the Androidacy application; leave IzzyOnDroid alone unless he wants an F-Droid presence badly enough to support their build pipeline.
