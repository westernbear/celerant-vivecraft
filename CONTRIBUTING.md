# Contributing to Celerant Vivecraft

Search [existing issues](https://github.com/westernbear/celerant-vivecraft/issues) before opening a report. Include the Minecraft, loader, Celerant, and MCglTF versions, steps to reproduce, and a minimal log excerpt. Use the [security policy](SECURITY.md) for vulnerabilities.

For a pull request, describe the behavior or documentation change and how you verified it. Build instructions and the test commands are in the instructions below. For loader-specific changes, identify which loader you verified. For rendering changes, include the model's reuse terms, relevant versions, and screenshot evidence. Keep private avatar files and personal data out of public reports.

Follow the [code of conduct](CODE_OF_CONDUCT.md) in project discussions.

## Build and test

Use Java 25. Fetch the Celerant API and loader JARs for the version pinned in `gradle.properties`:

```bash
bash .github/scripts/fetch-celerant.sh
./gradlew buildAll --no-daemon
```

Pass `-PlocalCelerantApi=/path/to/celerant-api-26.3-1.6.0.jar` to use a local API JAR. The common tests run as part of `buildAll`; run them alone with `./gradlew :common:test`.

## Release

Only GitHub Releases are used for the mod JARs. Bump `version` in `gradle.properties`, pass CI on the default branch, then push a matching `v<version>` tag (or dispatch the Release workflow). The workflow builds both loader JARs, writes `SHA256SUMS.txt`, and creates the GitHub Release.

To publish the built JARs to Modrinth and CurseForge, put `MODRINTH_API_TOKEN` and `CURSEFORGE_API_TOKEN` in `.env` and run:

```bash
python scripts/upload_stores.py
```

The script uploads `Celerant-Vivecraft-Fabric-<version>.jar` and `Celerant-Vivecraft-NeoForge-<version>.jar` from `build/libs` (downloaded from the GitHub Release or built locally) with Celerant as a required dependency, the 1.5.0 changelog, and Minecraft 26.3 / Java 25 metadata. New CurseForge files stay in moderation until approved. Never upload these binaries to upstream marketplace projects.
