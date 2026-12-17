# Celerant GitHub SEO report

Audited `westernbear/celerant` on 2026-12-05 UTC. The scope covers the public GitHub listing and search results, the default-branch README and supporting docs at `9cca6a8`, the latest release, the live social card, and two comparable projects. [Repository](https://github.com/westernbear/celerant) · [Audited commit](https://github.com/westernbear/celerant/commit/9cca6a8a3a22fd422fc1aa18728cee1d5d8fcc43)

## Summary

**Overall rating: Good foundation with room to improve discovery and installation.** The current About already leads with “VRM avatar mod for Minecraft Java,” and the README opens with a download link and an in-game screenshot. The three biggest gaps are weak broad-query visibility, a multi-step install spread across separate sections, and a latest release whose description only links to a changelog comparison. The best opportunities are a short loader-specific path from download to first avatar, release notes that explain which files to use, and a share card that shows the avatar in-game.

## Findings

The action IDs link findings to the impact, effort, confidence, and acceptance checks in the [action plan](GITHUB-ACTION-PLAN.md).

| Area | Severity | Confidence | Finding and evidence | Action |
| --- | --- | --- | --- | --- |
| Repository name and About | Pass | Confirmed | `celerant` is short and branded. The README H1 and About supply its category, loaders, game version, and rendering context. The About website currently reaches the latest release. [Repository](https://github.com/westernbear/celerant) · [Metadata](https://api.github.com/repos/westernbear/celerant) | A3 |
| Topics | Pass | Confirmed | The 13 existing topics cover game, loaders, avatar format, rendering, and the MCglTF dependency. The most specific measured combination returned Celerant as its sole result. [Repository](https://github.com/westernbear/celerant) · [Topic result](https://github.com/search?q=topic%3Avrm-avatar+topic%3Aminecraft-mod&type=repositories) | A3 |
| README quality | Pass | Confirmed | One H1, clear download/install links, good opening keyword coverage, and descriptive image alt text. The keyword-configured README linter scored it **92/100**. Manual review found a missing support/contribution link and a long technical tail despite the strong opening. The linter's examples check keys off headings. The repository has sample assets and instructions. [README snapshot](https://github.com/westernbear/celerant/blob/9cca6a8a3a22fd422fc1aa18728cee1d5d8fcc43/README.md) | A1, A4, A6 |
| Install clarity | Warning | Confirmed | Java 25, Minecraft 26.2, both loader JAR patterns, and both load flows are documented. Readers have to combine Installation, Required mods, and Usage. Several prerequisites are plain text. Fabric declares Iris and OneConfig dependencies. NeoForge describes Iris and Sodium as needed for toon shading. Links for the latest release, MCglTF, OneConfig, and Compose resolved. [Install](https://github.com/westernbear/celerant#installation) · [Fabric manifest](https://github.com/westernbear/celerant/blob/v1.2.5/fabric/src/main/resources/fabric.mod.json) · [NeoForge manifest](https://github.com/westernbear/celerant/blob/v1.2.5/neoforge/src/main/resources/META-INF/neoforge.mods.toml) | A1 |
| Examples and screenshots | Warning | Confirmed | The CC0 Sendagaya Shino portrait (800 × 450) and standing/walking/jumping gallery (796 × 406) were opened and inspected. Captions identify the model, rendering setup, and capture date. The gallery discusses the model download, and links to the model terms, while the actual download command lives in the nested sidecar example. The sample ZIP endpoint responded successfully. [Gallery](https://github.com/westernbear/celerant/tree/main/docs/images) · [Sample](https://github.com/westernbear/celerant/tree/main/docs/examples/sendagaya-shino) | A4 |
| Releases | Warning | Confirmed | Stable `v1.2.5` was published on 2026-12-04. Both loader JARs and the developer API JAR match the published SHA-256 sums. The release body is a compare link. It leaves compatibility, artifact choice, and upgrade expectations to the README or raw diff. [Latest release](https://github.com/westernbear/celerant/releases/tag/v1.2.5) · [Release history](https://github.com/westernbear/celerant/releases) | A2 |
| Docs site | Info | Confirmed | GitHub reports Pages disabled, the conventional Pages URL returned 404, and the Wiki URL redirected to the repo. Public documentation is available in the README, sample, and API guide. The About website points to downloads, and the reviewed surfaces did not identify a standalone Celerant docs site. [Metadata](https://api.github.com/repos/westernbear/celerant) · [API guide](https://github.com/westernbear/celerant/tree/main/api) | A7 |
| Community health | Warning | Confirmed | GitHub reports **42%** on its community checklist. It recognizes README and the AGPL license. The community profile shows no contribution guide, code of conduct, issue template, or PR template. The tracked tree also has no security or support policy. Issues are enabled. [Community profile](https://github.com/westernbear/celerant/community) · [License](https://github.com/westernbear/celerant/blob/main/LICENSE) | A6 |
| Social preview | Warning | Confirmed | Live Open Graph and Twitter tags resolve to a 1200 × 600 image. Direct inspection showed GitHub's generated repo stats card with truncated About copy and no gameplay. The existing CC0 portrait provides source material for a custom share image. [Live repository](https://github.com/westernbear/celerant) · [GitHub social preview guidance](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/customizing-your-repositorys-social-media-preview) | A5 |
| GitHub search visibility | Warning | Confirmed | The repository appeared in four of six sampled queries. `minecraft vrm` returned it at 19 of 21, and `minecraft avatar mod` missed the top 30. The repository recorded 0 stars and 0 forks in the metadata snapshot. These public counts are adoption indicators. [Repository metadata](https://api.github.com/repos/westernbear/celerant) · [Search API](https://docs.github.com/en/rest/search/search#search-repositories) | A3, A8 |

## GitHub search benchmark

GitHub REST repository search via authenticated GitHub CLI at 04:55 UTC on 2026-12-05. Each query used GitHub's default best-match order with one page of up to 30 results. “Outside sample” means the repo was absent from that first page.

| Query | Celerant position | Inspected / API total |
| --- | ---: | ---: |
| `celerant in:name` | 2 | 8 / 8 |
| `minecraft vrm` | 19 | 21 / 21 |
| `minecraft vrm in:name,description,topics,readme` | Outside sample | 30 / 290 |
| `minecraft avatar mod` | Outside sample | 30 / 50 |
| `topic:vrm topic:minecraft` | 5 | 5 / 5 |
| `topic:vrm-avatar topic:minecraft-mod` | 1 | 1 / 1 |

GitHub supports field-qualified queries and explicit topics. Stars, forks, and recency are documented sort options. The weights behind best-match order are unspecified. Treat the focused topic result as proof of topic matching. Its pool of one gives no estimate of search demand. README, releases, community files, and a share image help visitors evaluate or adopt the project. Their effect on best-match position is unmeasured. The *HybridRec* study evaluates the relevance of recommended repository topics and provides context for assigning precise tags. [GitHub search qualifiers](https://docs.github.com/en/search-github/searching-on-github/searching-for-repositories) · [GitHub REST search ordering](https://docs.github.com/en/rest/search/search#ranking-search-results) · [HybridRec study](https://doi.org/10.1007/s10489-022-03864-y)

## Competitor positioning

The comparison uses one direct VRM competitor and one adjacent player-customization project. The requested competitor fields were placeholders. Counts are GitHub API snapshots from the audit date.

| Project | Positioning | Public evidence and takeaway |
| --- | --- | --- |
| Celerant | Local VRM 0.x/1.0 avatar import for Minecraft Java 26.2 on Fabric and NeoForge, with an Iris toon rendering path. | **0 stars / 0 forks.** Its clearest audience is players who already have a `.vrm` and want to use it as their player model. [Celerant README](https://github.com/westernbear/celerant#readme) |
| ArmorStand | Direct VRM overlap. Targets Minecraft 1.21.8 and advertises VRM alongside glTF, PMX, and PMD. | **29 stars / 9 forks.** Appeared at **#2** for `minecraft vrm`. Its docs show the model folder and the exact in-game key, and its Modrinth page gives players another entry point. Celerant can make its own loader-to-first-avatar setup equally explicit. [ArmorStand GitHub](https://github.com/TouchController/ArmorStand) · [ArmorStand Modrinth](https://modrinth.com/project/armor-stand) |
| Figura | Adjacent Minecraft avatar ecosystem centered on Blockbench, optional Lua, and multiplayer avatar visibility. | **528 stars / 158 forks.** Its download destinations, FAQ, and community resources help players find answers quickly. Celerant can lead with native `.vrm` import and explain local avatar visibility and loader differences at the point of installation. [Figura GitHub](https://github.com/FiguraMC/Figura) · [Figura wiki](https://figura-wiki.pages.dev/) |

## Prioritized follow-up

1. Put the loader-specific dependencies and first-avatar verification next to the download. Explain artifact choices on the release page.
2. Refine the About description, retain the relevant topics, and put the sample download within easy reach of the portrait.
3. Add a gameplay-based social preview and a clear support path. Measure the same queries after the changes have had time to appear in search.

See [the action plan](GITHUB-ACTION-PLAN.md) for copy-ready metadata and labels.

## Limits

This is a point-in-time search sample. Indexing lag, search volume, and ranking weights are unknown. No usable referrer baseline appeared in the audit window. The audit checked public instructions, links, release assets, and existing images. It did not run Minecraft or revalidate ShaderPack compatibility or rendering quality.
