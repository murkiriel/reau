# Contributing to REau

Português (pt-BR): [CONTRIBUTING.pt-br.md](CONTRIBUTING.pt-br.md) · Español: [CONTRIBUTING.es.md](CONTRIBUTING.es.md)

REau has a single maintainer and is a spare-time project: there is no support contract and no fixed response time. A
short, clear report or a small, tested change helps the most.

## License

REau is under the **GNU Affero General Public License v3.0** ([LICENSE](LICENSE)). Anything you contribute is under the
same license. If a change brings in code, data or facts from another project, say where it comes from, so that the
[NOTICE](NOTICE) and the Credits screen (`app/src/main/java/com/reau/app/settings/Credits.kt`) can name it with its license.

## What may and may not be brought in

A contribution is an idea, or code under the AGPL-3.0 or a license that combines with it (Apache-2.0, MIT, BSD and
the like), with its origin named: the project, the file, the commit and the license, in the pull request and in the
header of the copied file. Never paste into an issue, a pull request, a test, a comment or a file:

- anything from a third-party app or from the dash's firmware: decompiled or disassembled code, images, icons, layouts, fonts,
  texts and translations, keys, certificates and tokens, firmware or update files, or screenshots of them;
- code, text or images from a project that has no license (no license means all rights reserved) or whose license does
  not combine with the AGPL-3.0 (for example a non-commercial license, or GPL-2.0-only);
- anything from a leak, from a private repository, or from a source that asks not to be copied.

What is welcome from such sources is the idea, said in your own words and written as your own code, and facts that you
observed yourself on your own dash (which byte does what, and on which firmware). A pull request that carries material of
the first two kinds is closed, and the material is taken out of the history. If in doubt, ask in an issue before sending
code.

## Running the tests

With JDK 21 and the Android SDK installed, from this folder:

```
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:detekt :app:lintDebug --console=plain
```

The first line runs the unit tests; the second runs the code analysis (detekt) and the lint. Fix what
they report in the code you wrote, and do not add anything to the detekt baseline. A warning of the Kotlin compiler fails the build too (`allWarningsAsErrors`): fix it, or, for a deprecated call that cannot be avoided, put a `@Suppress` next to it that says why. Some tests read files from the
repository (`docs/`, `NOTICE`, the READMEs, the changelogs, `app/src/main/res/`): Gradle knows they read those files, so
they run again by themselves when a text changes. The instrumented tests (`app/src/androidTest`) need an
emulator, as the README says; `scripts/emu/` has the scripts. Some of them change the phone's system (Wi-Fi, location, battery simulation, doze, screen) and are skipped on a real phone unless the run says `-e allowDeviceChanges true`: see `app/src/androidTest/README.md`.
The Python scripts have their own tests (`python3 -B -m unittest discover -p "test_*.py"` inside `scripts/`, `scripts/registro/`,
`scripts/dev/`, `scripts/emu/`, `scripts/painel_falso/` and `bench/`; the last one needs Pillow, pinned in `scripts/requirements.txt`), and the
continuous integration runs them too. It also checks their style: `ruff check .` at the root (rules in `ruff.toml`), `mypy --ignore-missing-imports *.py` inside each scripts folder and `shellcheck -S warning` on the `.sh` files; the versions of ruff and mypy are in `scripts/requirements-estilo.txt`.

To watch the navigation reach the panel without leaving home, `scripts/emu/rota_falsa.py` is a fake GPS: it walks a route (a GPX file, or a JSON list `[[lat, lon], ...]`; there are two synthetic ones in `scripts/emu/rotas/`) and injects the position every second. On the emulator (the default): `python3 scripts/emu/rota_falsa.py scripts/emu/rotas/volta_central.gpx` (`--nmea` sends GPGGA and GPRMC instead of `geo fix`; `--serial` or `ANDROID_SERIAL` pick an emulator other than `emulator-5554`). On a phone, once per device, with the cable or wireless debugging: `adb shell appops set --uid 2000 MOCK_LOCATION allow`, and then `--alvo celular`; when it ends (or on Ctrl+C) the test provider is removed, and `--alvo celular --limpar` also puts the appop back to `default`. Google Maps must be navigating (destination chosen, "Start") for the REau to receive the route: the script only moves the position. Other options: `--kmh`, `--intervalo`, `--inicio` (metres or `p12`, a point of the route), `--repetir`, `--acelerar N` and `--seco`, which only prints the adb commands. Coordinates go only to stdout and to the adb command line, never to a file.

The debug build (`./gradlew :app:assembleDebug`) is a second app, **REau Dev** (`com.reau.app.dev`, its own icon with a "DEV" seal), installed beside the published one: it does not replace it and shares no settings, pairing or logs with it. The newest REau Dev has a fixed link that is the APK itself, `https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk`, to put on the site, in the notes or to send to a tester: the Dev lives in ONE pre-release of the repository, titled "REau Dev", with the tag `dev-build`, which is mutable (the published Releases stay immutable) and holds ONE file, `REau-Dev.apk`, with the commit it was built from in its label (GitHub's `label` of the file, exactly `REau-Dev.apk (<hash8>)`: the app reads it to know which one it is). The repository's "immutable releases" option stays OFF by default, because a release made immutable can never have its files or tag changed again (that is how the first fixed tag, `dev-latest`, was frozen for ever: it is no longer read, and a Dev installed up to commit 71fff794 needs its first installation of the new one by hand); it is turned on only while a production release is published, by `scripts/publicar_release.sh` (below), which turns it off again on the way out. The `dev-build` release is created once, by hand, as a pre-release with the option off: `gh api -X DELETE repos/Murkiriel/reau/immutable-releases` (turns the option off; skip it if `gh api repos/Murkiriel/reau/immutable-releases --jq .enabled` already says `false`) and then `gh release create dev-build --prerelease --title "REau Dev" --notes "..." --target <the dev commit>` (the tag is made on the commit of `dev`; `publicar_dev.sh` moves it afterwards). Each new Dev is put there with `scripts/dev/publicar_dev.sh <hash> <apk> --notas FILE` (`--ensaio` only checks): before any writing it checks that the repository's option is off (`gh api repos/Murkiriel/reau/immutable-releases --jq .enabled` must say `false`; if it is on, or cannot be read, it stops) and that `dev-build` exists, is a pre-release and is not immutable (`gh release view --json isImmutable`; if it is, it stops), then uploads `REau-Dev.apk` with the label (`gh release upload dev-build "REau-Dev.apk#REau-Dev.apk (<hash8>)" --clobber`), deletes any other `REau-Dev-<hash>.apk` left, moves the tag to the commit with a forced push of the tag alone (no branch is touched), sets the notes from the file with one more invisible line at the end (`<!-- reau-dev-commit: <commit> <its time in ms> -->`, a comment the page does not show: it is how the app compares the published commit with the installed one) and checks that the release has exactly one `.apk`, `REau-Dev.apk`, with that label, that the line is in the text and that it is still not immutable; it never creates the release. The commit must already be in a branch of the remote, and that remote (`REMOTO`, `origin` by default) must be the same repository `gh` uses; if a step of the writing fails midway, run the script again (it is idempotent). The old `reau-dev-<hash>` pre-releases and the frozen `dev-latest` are not read any more: a Dev installed before `dev-build` does not find the new one, so the first one is installed by hand. The code keeps its namespace `com.reau.app` (so `R`, `BuildConfig` and the class names do not change); only the package the phone knows does, so a command that names the installed app takes the Dev's id (`adb exec-out run-as com.reau.app.dev ...`; `scripts/coletar_do_celular.sh` takes the package as its third argument or `REAU_PACOTE`, and by itself picks the Dev when it is installed). The two cannot project at once: the one turned on second refuses to start (`ProjectionLock`, a socket on the phone's own loopback address that only one of the two can hold). The lock protects only against versions that carry it: the published 0.4.0 and earlier do not take it, so a Dev beside one of them is not kept out (nor does it keep that one out); until the next release, do not project with both at once.

The APK is audited too: `python3 -B scripts/apk_audit.py <apk>` compares the permissions, libraries, native libraries and URL hosts that an APK carries with `scripts/apk_audit_baseline.json`, and checks that a release APK has the release shape (not debuggable, no debug classes, only the listed components). The continuous integration builds the release (`-PreauDebugSigned=true`, since the repository has no signing key) and runs it; when something new is meant to enter the APK, look at what it is and accept it with `--gravar`.

Every code change comes with a new or adjusted test. The project has three languages: texts that people read go in English
(the default), Portuguese (pt-BR) and Spanish, in the `strings.xml` files of `values`, `values-pt` and `values-es`, and the docs have one file
per language. The text behind an (i) gives the general idea in at most 3 sentences and 100 words, with no abbreviation that ends in a period
(`InfoTextsTest` checks it in the three languages).

## Fuzzing and the mutation test

The parsers that read bytes from outside (the dash's packets, a browser's WebSocket frames and HTTP head, and Android Auto's messages, video units, video size header and navigation messages) have fuzz targets in
`app/src/test/java/com/reau/app/fuzz/ParserFuzzTargets.kt`, written with [Jazzer](https://github.com/CodeIntelligenceTesting/jazzer)
(Apache-2.0, a test dependency only: it never goes into an APK). In the normal unit-test run each target only replays its seeds, the
files under `app/src/test/resources/com/reau/app/fuzz/ParserFuzzTargetsInputs/<target>/`, as a regression test. To really fuzz, steered by
the code each input reaches, set the environment variable (20 seconds per target, `JAZZER_MAX_DURATION` changes it):

```
JAZZER_FUZZ=1 ./gradlew :app:testDebugUnitTest --tests '*ParserFuzzTargets*' --console=plain
```

With `JAZZER_MAX_DURATION` set (for example `5m`) only the first target of a run fuzzes for that long and the others just replay their seeds: run one target at a time (`--tests '*ParserFuzzTargets.dashPacket'`). A run leaves its working corpus in `app/.cifuzz-corpus/` and, if an input broke a parser, a `crash-<hash>` file in `app/` (both ignored by
git). After fixing the bug, copy that file into the target's seed folder, so the same input is tried in every run from now on. A new
target is a method with `@FuzzTest` that takes a `ByteArray`, with a few small seeds of its own (never real captures: see "Personal data").
The unit tests run on the JUnit Platform for this (the vintage engine runs the JUnit 4 ones).

`python3 scripts/dev/mutacoes.py` is the mutation test: it changes one decision of the code at a time and checks that a unit test fails.
`--lista` counts the mutations and `--fatia I/N` runs one slice of them (the weekly workflow runs dozens of them, see `qualidade.yml` for how many, and `mutacao-mensal.yml` runs one of twelve each month, the month's number); a mutation that survives means a test that
does not hold that decision.

## Benchmark, managed devices and the dependency check

**Startup benchmark and baseline profile (`macrobenchmark/`).** This module builds without a device (`./gradlew :macrobenchmark:assemble`) but only RUNS on a phone with USB debugging
or on an emulator, and it measures the `benchmark` build type of the app (the release code, signed with the debug key, so it needs no release key). With a device connected:

```
./gradlew :macrobenchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.reau.app.macrobenchmark.StartupBenchmark
```

`StartupBenchmark` measures the cold start twice, without a baseline profile and with the one of the app; the numbers are `timeToInitialDisplayMs` in the output. Accept the terms
of use on the device first, or it measures the terms screen. On an emulator add `-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR`
(the numbers of an emulator say nothing about a phone). `BaselineProfileGenerator` (same command, with `class=com.reau.app.macrobenchmark.BaselineProfileGenerator`) records what runs while the app opens and
prints where it left the file on the device. The build does not use that file: the app's profile, `app/src/main/baseline-prof.txt`, is written by hand, and you compare the two and add by hand
what is worth adding. The `androidx.baselineprofile` Gradle plugin is not used: it would add build types and generated profile folders that overlap the hand-written one.

**Devices that Gradle manages.** `pixel6Api34` is declared in `app/build.gradle.kts` (the light `aosp-atd` image, for the instrumented tests) and in `macrobenchmark/build.gradle.kts` (the `aosp` image, which can be rooted).
Declaring them downloads nothing. The first run of one of these downloads a system image of some hundreds of MB and creates the virtual device by itself:

```
./gradlew :app:pixel6Api34DebugAndroidTest
./gradlew :macrobenchmark:pixel6Api34BenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR
```

They need hardware virtualization (KVM). They do not use, change or delete the virtual devices you made yourself.

**A new dependency and the PGP check.** `gradle/verification-metadata.xml` checks every artifact the build downloads: by the PGP signature, against the keys in `gradle/verification-keyring.keys`,
when the publisher signs it, and by the sha256 otherwise (many artifacts of Google's Maven are not signed). A build with a dependency that is not in the file fails with
"Dependency verification failed". The key servers are off (`<key-servers enabled="false"/>`), so no build asks the network for a key; to add a dependency, set
it to `enabled="true"` for this one command and back to `"false"` before the commit (a test checks it). To add it, run, with the network and from the repository's folder:

```
./gradlew --write-verification-metadata pgp,sha256 --export-keys help testDebugUnitTest detekt lintDebug assembleDebug assembleAndroidTest assembleRelease -PreauDebugSigned=true :macrobenchmark:assemble
```

Gradle keeps the sha256 entries already in the file, adds the new ones, and adds a `trusted-key` for each key that signs the new artifacts (and exports it to the keyring). Then READ the diff: who the key belongs to
and for which group it is trusted; that no sha256 entry was removed; and that no `ignored-key` (a key that could not be downloaded) hides an artifact that had a sha256 before, which would leave it
with no check at all. Commit the metadata and the keyring together (`gradle/verification-keyring.gpg`, the binary copy that Gradle also writes, is not kept). Then run the build again with `--offline`.

## The bench panel

`scripts/painel_falso/painel_falso.py` stands in for the bike's dash on a computer, so that a real phone with REau connects and projects with
no bike. It uses only Python's standard library. It listens on the dash's UDP ports (2000 for control, 5000 for video; the answers go to the
phone's 2002), answers the greeting with an RSA-1024 public key made on the spot (the private key stays in memory and is never written),
takes the AES-256 session key, sends the dash's heartbeat, answers each video frame with the dash's notice, puts the RTP video back together
into a `.h264` file and presses the joystick from the standard input (`press left`; `help` lists the commands). What arrives, what is
answered and every protocol error go to the terminal and to a log file, both in `painel_falso_saida/` (`--out` changes it; `.log` and `.h264`
are never versioned). The route's title, the song and the caller's name are written only by their size unless `--show-text` is given: do
not share a log made with it.

The phone finds the computer when the computer is what the app looks for: a Wi-Fi access point with WPA2, a name that begins with `RE_`
(say `RE_BENCH_0001`) and the passphrase the app has for the dash (the factory one, `12345678`, unless you changed it), with the computer
at `192.168.1.1` (mask `255.255.255.0`) and a DHCP server that hands the phone an address in `192.168.1.x`. The app sends its control
packets to `192.168.1.255` and the video to `192.168.1.1`. On Linux with NetworkManager, `scripts/painel_falso/ponto_de_acesso.py` makes
that access point without taking the computer off its own Wi-Fi:

1. `python3 scripts/painel_falso/ponto_de_acesso.py check` only reads, and says whether the access point can go up here and why. The Wi-Fi
   card has to take a station and an access point at once (`iw list` shows `managed` and `AP` in one combination). Most cards that do
   allow a single channel for the two, so the access point goes up on the channel the computer's own network is on, 5 GHz included; that
   channel must not be one where nothing may start transmitting (`no IR`, radar detection), and a computer whose network is already
   `192.168.1.x` is refused. Where it cannot go up, put the computer on the internet by cable or use a USB Wi-Fi adapter, and make the
   access point described above by hand.
2. `sudo python3 scripts/painel_falso/ponto_de_acesso.py up` creates it (`--ssid` and `--password` change the name and the passphrase;
   `--dry-run` writes the commands and runs none). Underneath, it adds a virtual interface of the access-point kind (`reauap0`, with a
   random locally administered address) on the same card, and on it a NetworkManager connection in access-point mode with the "shared"
   IPv4 method, which gives the address and the DHCP server. It never calls `sudo` itself. `down` in the place of `up` takes it all away
   again, also after an `up` that stopped half-way.
3. Do what `up` says at the end: with a VPN on, turn on its "Local network sharing", or what the phone sends never reaches the panel; with
   a firewall on, let UDP in on ports 2000 and 5000 (for `ufw` it writes the command).
4. Start the panel: `python3 scripts/painel_falso/painel_falso.py --ssid RE_BENCH_0001`. With `--ssid`, a session key sent with another
   name is rejected, as the dash checks its own name; without it any name is taken. `--ver` also shows the video live, in an `ffplay`
   window for each session; without `ffplay`, or once the window is closed, the video is still written to the file.
5. On the phone, with the bike off or out of reach, forget the dash in REau (so it looks for one by its name again), pick the access point
   and connect as you would to the bike.

`--selftest` tries the panel against a minimal phone side on the computer's own loopback, with no network, and the tests are in the same
folder. The panel is written from the app's own code and answers only what that code shows the dash answering; anything else the phone sends
is only logged. It proves the phone's side of the link, not that a dash takes it: for that, see the next section. `test_sincronia.py` reads
the ports, the button codes, the packets and the exit sequence from the Kotlin sources, so a change in the app fails there until the panel follows.

## Publishing a version

Only the maintainer publishes a version, and one rule rules it: **the code of the tag is the code of the APK**. A Release APK is built from a
clean tree, at the commit that the tag `v<version>` points to, and nothing changes after the tag: a fix means a new version and a new tag.

1. Raise `appVersionName` and `releaseVersionCode` in `app/build.gradle.kts` (the comment there explains the numbering, and `VersionCodeSchemeTest` checks it).
2. Write the version's section, `## [0.3.1] - YYYY-MM-DD`, at the top of the three changelogs (`CHANGELOG.md`, `CHANGELOG.pt-br.md` and `CHANGELOG.es.md`), with
   the same entries in each: what changed for whoever uses the app, grouped as Added, Changed and Fixed, and with "not yet tried on the bike" on what was not.
   Before the commit, the **download button** of the site (`docs/`: the home and install pages of each language) downloads the APK of the newest Release, `https://github.com/Murkiriel/reau/releases/latest/download/REau.apk`, and the three READMEs lead to its page, `https://github.com/Murkiriel/reau/releases/latest`; neither needs a change per version. GitHub Releases are immutable (what is published does not change, and a deleted tag cannot be made again), so a link stuck to a version stays old: `scripts/release.sh` stops (step 2c) when a README does not carry the Release page link or carries the direct file link, when the button of a home or install page is not the direct file link, at any `.../releases/download/vX.Y.Z/...` link in `docs/` or the READMEs (the link of the REau Dev, `.../releases/download/dev-build/REau-Dev.apk`, is not one of a version and passes), and at the name of an APK with a version in their text (`REau-0.5.0.apk`: the file of the Release is `REau.apk`), and prints the `sed` that swaps the links. The links to READ (the Releases list, a version's notes, the changelog) stay as they are.
3. Commit steps 1 and 2 on `dev` (only what is committed there goes into the release). `main` has one commit per version, so make that commit from the tree of `dev`, on top of the current `main` (run `git fetch origin` first): `git commit-tree dev^{tree} -p origin/main -m "REau 0.3.1"` prints its hash. Check it out and make the tag on it: `git tag -a v0.3.1 -m "REau 0.3.1"`. The script never makes the tag.
4. Set the four variables of the release key (the key is never in the repository): `REAU_KEYSTORE` (the absolute path of the file), `REAU_KEY_ALIAS`,
   `REAU_KEYSTORE_PASSWORD` and `REAU_KEY_PASSWORD`. Write the text of the Release (what the changelog section says, for someone who does not know the project) in a file.
5. Run `scripts/release.sh 0.3.1` (add `--notas NOTES.md` to check the text of the Release too). This first round builds and checks the APK, keeps it, and sends nothing to GitHub. It stops at the first problem; it does these steps, in this order:

- it checks that the tree is clean and that the tag exists and points to the HEAD;
- it checks that the build's `versionName` is that version and that the section, with at least one item, is in the three changelogs;
- with `--notas`, it checks that the notes name the version and that the links they make to files of the tag (`.../blob/v0.3.1/FILE`) point to that tag and to a file that exists in it;
- it checks (step 2c) that the READMEs carry the Release page link and not the direct `REau.apk` link, that the button of the home and install pages is the direct one, that no download link of `docs/` or the READMEs is stuck to a version (`.../releases/download/vX.Y.Z/...`) and that no text there names an APK by its version;
- it checks that the four key variables are set and that `REAU_KEYSTORE` is a file (it names the ones that are missing, never their values);
- it builds from scratch, with `./gradlew --no-build-cache clean :app:assembleRelease` (a reused build folder once gave an APK different from the one of a clean build);
- it runs `apksigner verify` (the v2 signature must verify, and the certificate's SHA-256 must be `63f5c3ba687699b0b4288a878bd8372bed2c9632222d7f673ea71073aa208970`, the one every Release has had, which `ApkAttestationTest` and the install page also hold);
- it reads the commit the build wrote in the APK (`BuildConfig.GIT_COMMIT`, in the dex, and the `revision` of `META-INF/version-control-info.textproto`, with `scripts/apk_commit.py`) and stops if it is not the commit of the tag: build the release in a clone, not in a worktree (there the build writes no `revision`);
- it checks that the APK's `versionName` is the version (`aapt2 dump badging`) and runs `scripts/apk_audit.py` (nothing new against the baseline);
- it copies the APK as `REau.apk` (the fixed name that the download buttons of the app and of the site need, through `releases/latest/download/REau.apk`; the only APK of the Release since the version after 0.5.0), with its `SHA256SUMS`, to `build/release-0.3.1/` (`--saida` changes the folder). It does not replace a different `REau.apk` that is already there, since that may be the one you tried: delete the folder to build another.

6. Install `build/release-0.3.1/REau.apk` on the phone and try it. If something is wrong, do not push the tag: fix it, start again at step 1, and delete that folder.
7. Push the tag, and only it (`git push origin refs/tags/v0.3.1`): the draft is made with `--verify-tag`, which stops when the tag is not on GitHub. Then run `scripts/release.sh 0.3.1 --publicar --notas NOTES.md` (with the same `--saida`, if you used one). **It does not build again**: it takes the `REau.apk` of step 5, so what goes to the Release is byte for byte the file you tried. It repeats the checks of step 5 on it (the key variables are still asked for), stops if the APK or its `SHA256SUMS` is missing or the two do not match, and creates the Release on GitHub as a DRAFT (`gh release create v0.3.1 --draft --verify-tag`), with those two files (`REau.apk`, `SHA256SUMS`: a published Release takes no new file).

Without `--publicar` the script only prints the command it would run to create the draft. Two other ways to run it:

- `--so-conferir --apk FILE` only runs the checks on an APK that is already built;
- `--ensaio` (or `--dry-run`) walks the path with no side effect, so it can be run before tagging: the checks and the build run for real (the build with the debug key, `-PreauDebugSigned=true`, never the release key, so the APK's certificate is not the project's), also with `--publicar`, and what would change the repository, the output folder or GitHub is only printed as `[ensaio] faria: <command>`. A check that fails becomes a pending item listed at the end (the exit is 1) instead of stopping the script, and it ends with `Ensaio terminado: nada foi publicado.` (or `Ensaio interrompido: nada foi publicado.` when a step such as the build breaks).

What stays with the maintainer, since the script publishes nothing and pushes nothing:

- read the draft on GitHub (title, text and the two files) and publish it with `scripts/publicar_release.sh 0.3.1` (`--ensaio` only checks), NOT with the site's "Publish" button: the repository's "immutable releases" option stays off outside that script, so a release published by the button would come out mutable. The script checks that the draft is there (a draft, not a pre-release, with those two files and no other), sets a trap that always turns the option off on the way out (success, error or Ctrl-C), turns it on and checks it, publishes the draft as the "Latest" one (`gh release edit v0.3.1 --draft=false --latest`), checks that the release came out immutable (`isImmutable`; if not, it fails loudly and says what to do) and turns the option off again and checks it. Then see that it is the "Latest" one: the fixed link only follows the Latest; check `curl -sIL https://github.com/Murkiriel/reau/releases/latest/download/REau.apk` too;
- download what was published (`gh release download v0.3.1`) and check it: `sha256sum -c SHA256SUMS`, and the certificate with `apksigner verify --print-certs`;
- the build is reproducible, and the CI proves it on every pull request and every push to `main`: the job "Auditoria dos APKs" builds the release twice, the second time from scratch in another copy of the commit, and `scripts/apk_compare.py` fails if the two differ in anything but the signature (it is signed with a random salt, so it changes at every build). To check that a published APK comes from the public code, check out the tag (a clone with its `.git`: the build writes the commit, 12 characters, in the log header, and with no `.git` it writes `?` and the bytes differ), build it with JDK 21 (`./gradlew :app:assembleRelease -PreauDebugSigned=true`) and run `python3 scripts/apk_compare.py REau.apk app/build/outputs/apk/release/app-release.apk`: the two SHA-256 it prints (of each APK without its signature) must be the same;
- on `main`, move it forward to the tag (`git merge --ff-only v0.3.1`; it only works because the tag is on the one commit made in step 3) and push it, so the default branch shows the code that was released.

## What not to change without a test on the bike

The Android Auto protocol and the dash protocol (`aa/` and `dash/protocol/`), the dash handshake and the video path (the
encoder, the compositor, the pacing) only prove themselves on a real dash. The unit tests do not replace that: do not
change them unless you can say what you tried on the dash, with its firmware. It was tested on a single dash; on another
dash or firmware nothing is guaranteed.

## Personal data

Logs, recordings and photos may contain places you went, Wi-Fi names, phone numbers or contact names. Read through them
and cut out anything private before attaching them anywhere, and never put personal data in a test, a log sample or a
screenshot you commit. When in doubt, describe it in words.

A security problem is not reported in a public issue: follow [SECURITY.md](SECURITY.md).

## Reporting a bug

Use the bug report template: it asks for the REau version, the Android Auto version, the dash's firmware and
the phone, and tells where the app shares its logs.
