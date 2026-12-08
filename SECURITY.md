# Security policy

## Supported versions

| Version | Supported |
| --- | --- |
| 0.1.x (`+26.3`) | ✅ |

## Reporting a vulnerability

**Please don't report security problems in public issues.** Use GitHub's private vulnerability reporting
instead: **Security → Report a vulnerability** on
[github.com/bejulian1/chloride](https://github.com/bejulian1/chloride/security/advisories/new).

Please include the affected version, the steps or files that reproduce the problem, and what an attacker could
achieve. You should hear back within 7 days. We'll agree on a disclosure date with you once a fix is ready, and
credit you in the changelog unless you'd rather not be named.

## What Chloride reads and writes

Chloride is a client-only renderer. It has no network code of its own and never downloads anything.

- **Settings:** `config/chloride.json`. Read at start-up and written when you press *Done* in the Video Settings
  screens, through a temporary file that is then moved over the old one. Loading never throws: unknown enum values
  fall back to their default, numbers are clamped to their range, and a file that cannot be parsed is kept as
  `chloride.json.broken` and replaced by the defaults. Vanilla options shown on the same screens stay in vanilla's
  `options.txt`.
- **Resources:** block models, textures and the terrain shader include `assets/chloride/include/terrain_vertex.glsl`
  are read through Minecraft's own resource system, so resource packs follow vanilla's rules.
- **Other mods:** Chloride calls the `chloride:shader_menu` entrypoints that other installed mods declare, and the
  optional Mod Menu entrypoint. Anything in your `mods/` folder already runs with full rights; a malicious mod there is
  out of scope.

## Out of scope

- GPU driver bugs or crashes triggered by valid Vulkan or OpenGL calls.
- Performance problems (please open a normal issue).
- Anything that requires the attacker to already control the player's `mods/` folder or game files.
