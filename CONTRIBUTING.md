# Contributing to Celerant Vivecraft

Search [existing issues](https://github.com/westernbear/celerant-vivecraft/issues) before opening a report. Include the Minecraft, loader, Celerant, and MCglTF versions, steps to reproduce, and a minimal log excerpt. Use the [security policy](SECURITY.md) for vulnerabilities.

For a pull request, describe the behavior or documentation change and how you verified it. Build instructions and the test commands are in the instructions below. For loader-specific changes, identify which loader you verified. For rendering changes, include the model's reuse terms, relevant versions, and screenshot evidence. Keep private avatar files and personal data out of public reports.

Follow the [code of conduct](CODE_OF_CONDUCT.md) in project discussions.

## Build and test

Use Java 25. Download the four MCglTF 26.3-2.5.4 artifacts from the [upstream release](https://github.com/westernbear/MCglTF/releases/tag/v26.3-2.5.4). For local builds:

```bash
./gradlew buildAll --no-daemon --max-workers=1 \
  -PlocalMcgltfApi=/path/mcgltf-api-26.3-26.3-2.5.4.jar \
  -PlocalMcgltfCommon=/path/mcgltf-common-26.3-26.3-2.5.4.jar \
  -PlocalMcgltfFabric=/path/MCglTF-Fabric-26.3-2.5.4.jar \
  -PlocalMcgltfNeoForge=/path/MCglTF-NeoForge-26.3-2.5.4.jar
```

The common tests run as part of buildAll. Use the same dependency arguments to run the loader client GameTests with :fabric:runClientGameTest and :neoforge:runClientGameTest. On Linux use Xvfb. Follow the ShaderPack test resource limits in AGENTS.md for full visual regression testing.

## Release

Only GitHub Releases are used. A prerelease requires successful CI at the exact default-branch commit and a matching version in gradle.properties. Dispatch the Release workflow on the default branch, or create an exact-match branch named release/github-v<version>. Both player JARs are verified and taken from that CI run. Never upload these binaries to upstream marketplace projects.
