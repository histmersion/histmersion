---
name: plugins
description: Use when writing or changing a Histmersion plugin, plugin-api, plugin-host or the plugin testkit.
---

# Plugins (G32, G99, G119, G120)

- **A plugin compiles against plugin-api only** (first-party ones also against upstreams). It never sees the app.
- **The world only through the Context:** a plugin reaches the world only through its `Context`, and gets only what its
  manifest declares.
- **Every plugin call runs inside the host's one guard.**
- **The SPI version is tied to the SPI surface.** The testkit's public API is recorded on purpose: bump and re-record
  deliberately.
- **plugin-api has its own small error type,** not the internal problem ADT.
- **Safe mode:** first-party plugins compile in safe mode, and `@assumeSafe` appears only in plugin-api's main sources.
- **No shading.** Third-party trust is an allow-list.
