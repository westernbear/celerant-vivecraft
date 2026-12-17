# Celerant GitHub SEO action plan

Target repository: `westernbear/celerant`. Start with the download-to-first-avatar path. The current About and topics already capture the intended Minecraft VRM category. [Audit and search baseline](GITHUB-SEO-REPORT.md)

Impact estimates reflect discovery, click-through, or onboarding as indicated. Effort is **Low** for a short edit, **Medium** for coordinated edits or verification, and **High** for ongoing site maintenance. Confidence reflects the evidence for the recommendation.

| ID | Order | Recommendation | Impact | Effort | Confidence | Done when |
| --- | --- | --- | --- | --- | --- | --- |
| A1 | First | Put a loader-specific quickstart next to Download. Give Fabric and NeoForge each one row with Minecraft and Java versions, the exact Celerant JAR, linked runtime dependencies, and the first in-game action. Explain Fabric's required Iris/OneConfig and NeoForge's optional toon setup in place. Bring the current local-avatar visibility wording into the quickstart and confirm it against the release before publishing. | High, install completion | Medium | Confirmed | A reader can select the right files without jumping between sections. Each path has a visible success check. Fabric opens the control center with `V` and replaces the player. NeoForge loads `celerant/models/avatar.vrm` by running `/celerant vrm load avatar.vrm` and `/celerant vrm avatar true`. Dependencies, UI labels, and scope match the release. |
| A2 | First | Update the latest release and use the same notes structure in the release workflow. Lead with Minecraft/Java compatibility, player-facing changes, known upgrade or compatibility notes, and links to the loader quickstarts. Label the API JAR for developers and retain checksum and changelog links. | High, download choice | Low | Confirmed | The latest release explains which JAR to install before the assets list, and the next release uses the same structure. |
| A3 | First | Keep the `celerant` slug and publish the About copy below. Retain the current topics and the latest-release website link while it serves as the download landing page. | Medium, discovery and relevance | Low | Confirmed for metadata fit | About copy matches the released versions and features. Both existing VRM topic filters still return the repo after indexing. |
| A4 | Next | Add a **Try a sample avatar** link near the README portrait. Connect the CC0 ZIP and attribution to the loader quickstart and show the expected result beside the motion gallery. Keep the sidecar generation instructions available from the sample guide. | Medium, onboarding | Low | Confirmed | A new player can find, extract, and load the sample using the in-game instructions. The gallery makes the expected result recognizable. |
| A5 | Next | Upload a 1280 × 640 social preview under 1 MB using the CC0 in-game portrait, the Celerant name, and a short “VRM avatars for Minecraft Java” label. Crop for readability at small sizes and preserve model credit in the gallery. | Medium, share click-through | Medium | Confirmed for the preview gap | GitHub serves the new image in `og:image` and `twitter:image`. The avatar and label stay legible at thumbnail size. |
| A6 | Next | Add a README support link, a bug form for loader/dependency versions and reproduction steps, and a short contribution guide. Add a PR template, code of conduct, and security reporting route as maintainer responsibilities are defined. | Medium, support and contributor trust | Medium | Confirmed | The README directs players to Issues and contributors to `CONTRIBUTING.md`. The issue form captures enough setup detail to reproduce a report. |
| A7 | After setup docs | Use a Markdown landing page to connect install, sample, troubleshooting, and the API guide. Consider a standalone site when versioned guides or recurring support questions justify the upkeep. | Medium, docs navigation | Low for Markdown / High for a site | Likely | Players have one stable setup URL for the release notes. A site decision uses actual support and documentation needs. |
| A8 | After publication | Repeat the six baseline queries on the same GitHub REST surface at weeks 2 and 4. Record rank, result count, sample depth, and date. Take weekly private snapshots of GitHub traffic and compare download-count changes separately for each player JAR. | Medium, measurement | Low | Confirmed for baseline and method | The same queries and depth are comparable over time. An improvement would be a repeated rise from #19 for `minecraft vrm` or a first-page appearance for `minecraft avatar mod`. Capture traffic weekly to preserve the 14-day views and clones window. |

## GitHub About metadata

**Repository name** `celerant` · **Impact** Medium · **Effort** Low · **Confidence** Confirmed

**Description** · **Impact** Medium · **Effort** Low · **Confidence** Confirmed for product fit

> VRM avatar mod for Minecraft Java 26.2. Use VRoid exports and other VRM 0.x/1.0 models as your local player avatar on Fabric or NeoForge, with Iris toon shading.

**Topics** · **Impact** Medium · **Effort** Low · **Confidence** Confirmed for relevance and tested topic matching

```text
minecraft, minecraft-java, minecraft-mod, vrm, vrm-avatar, vroid, player-model, fabric, neoforge, iris-shaders, toon-shader, gltf, mcgltf
```

The recommended list retains all 13 current topics. The measured `vrm-avatar` + `minecraft-mod` intersection is specific to the intended audience. [Current repository metadata](https://api.github.com/repos/westernbear/celerant) · [GitHub topics guidance](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/classifying-your-repository-with-topics)

**Website** `https://github.com/westernbear/celerant/releases/latest` · **Impact** Medium · **Effort** Low · **Confidence** Confirmed

## Measurement notes

- Capture the public benchmark with the same search terms, best-match order, and first-page size of 30. Search changes measured after a batch of edits show movement over time. Establishing causality requires more evidence. [GitHub repository search API](https://docs.github.com/en/rest/search/search#search-repositories)
- Track unique visitors, referrers when available, and download-count deltas for the Fabric and NeoForge JARs. A download can come from automation or an existing user, and GitHub traffic does not identify which search phrase led to a download. [GitHub traffic API](https://docs.github.com/en/rest/metrics/traffic)

## Execution on 2026-12-05

| Actions | Outcome |
| --- | --- |
| A1, A4, A7 | Published loader-specific setup, a CC0 sample path, troubleshooting, and API navigation. The Markdown guide is the public docs entry point. [Player guide](https://github.com/westernbear/celerant/blob/main/docs/README.md) |
| A2 | Updated v1.2.5 release notes and published the reusable release notes step. Verified the workflow with a mocked release command for stable and prerelease tags. [Release](https://github.com/westernbear/celerant/releases/tag/v1.2.5) · [Commit](https://github.com/westernbear/celerant/commit/a7099a016cf88cee0c280b4ef777f72886945d1c) |
| A3 | Updated the About description. Verified all 13 topics and both VRM topic queries. [Repository](https://github.com/westernbear/celerant) |
| A5 | Uploaded the 1280 × 640 CC0-based card. GitHub serves it in both social tags. [Live image](https://repository-images.githubusercontent.com/1323713059/33d24653-9942-4a55-8f8f-d8f21d60d7ec) |
| A6 | Published the contribution guide, code of conduct, issue form, PR template, and security policy. Enabled private vulnerability reporting. GitHub's community checklist reached 100%. [Community profile](https://github.com/westernbear/celerant/community) |
| A8 | Saved a private traffic, download, and search baseline. Weekly captures are scheduled for December 12, 19, 26, and January 2 at 14:30 KST. The December 19 and January 2 runs include the six GitHub search queries. |
