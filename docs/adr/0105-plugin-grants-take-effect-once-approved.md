# 0105. A plugin's grants take effect once the owner approved their digest

- Status: accepted
- Date: 2026-12-23

## Context

The security review (finding M5) found that a plugin's grants were self-declared: a third-party plugin
named its own hosts, folders, programs and endpoints, and the host lent them without asking anyone. The
owner decided on 2026-12-23 that grants take effect only after the owner approved them once, that the
bundled plugins are pre-approved, that the plugin testkit approves by itself, and that a grants change
needs approving again; and that a user jar must not shadow a first-party plugin's grants.

## Decision

- `PluginsConfig.approval` reads the plugin's grants manifest. One that reaches nothing outside (only
  registry kinds) is approved. Otherwise its digest is the SHA-256 of the manifest's lists (`hosts`,
  `roots`, `tools`, `endpoints`, `commands`, `registries`, in that order, values in the manifest's order),
  and the grants are approved when `histmersion.plugin-host.approved-grants.<id>` holds that digest (an
  administrative setting: only the owner key writes it).
- `PluginHost` lends a plugin its grants only when it is first-party (`Guarded.firstParty`: a shipped
  provider class, by id and class name, on the host's own class loader) or its grants are approved;
  otherwise it is `PluginSet.Problem.Unapproved(id, digest)`, answered with the digest and
  `histmersion plugin approve <id>`.
- `histmersion plugin approve <id>` (a CLI command over the plugin list and the settings write) reads the
  digest the server names and writes it, reloading the plugins. When the server has no such plugin (one
  added to a native install and not linked yet), the CLI takes the digest from the relink kit's
  `--inventory`: the server binary's own `--plugins` inventory over the added jars on the JVM, whose
  `approval` row carries the digest `PluginsConfig.approval` computed. The write is still the server's
  settings save, so the digest and the approval each keep one implementation.
- `PluginsConfig.approving`, used by the plugin testkit and the server's media fixture, approves every
  manifest.
- A grants or defaults file that more than one jar carries is refused (commit "Refuse a plugin's grants
  or defaults that another jar also carries").

## Consequences

A plugin whose author reorders its manifest needs approving again; the digest is over what was written.
