# 0124. Secret vaults launch their CLI through the host and are asked once per generation

- Status: accepted
- Date: 2026-12-29

## Context

Master shipped three secret-vault plugins, for KeePassXC, 1Password and Bitwarden. A setting written `<vault>:<reference>`
resolves through them. The owner's install unlocks KeePassXC with a key file and one of four YubiKeys, and four plugin
keys are references into it. Next's SPI could not express those vaults:

- `Processes.run` only starts a tool the manifest names, looked up on the server's `PATH`. It closes standard input and
  sets no environment.
- A `Credential` can only be attached to an HTTP request.
- The host asked a vault once per reference, as each plugin registered.

So a vault could not run the CLI its settings name (the owner's is a full path, because launchd's `PATH` does not
include it). It also could not hand KeePassXC a password, or give 1Password and Bitwarden their token or session. And
every reference would have cost the owner one YubiKey touch at every start.

`kernel.Secret` is revealed only through `Secret.Use`, which only kernel boundary modules can construct, and none of
them was a dependency of the process launcher.

## Decision

- SPI generation 26 adds `Processes.launch(Launch)`. It runs the program that one of the plugin's own settings names, and
  only when the manifest's `commands` grant lists that setting, as `AiRun` already does.
  - The program starts in an empty scratch folder with the launcher's base environment and the launch's entries; none
    of the server's other variables reach it.
  - Standard output comes back as lines and standard error as a bounded tail.
  - The host's `plugin-host.launches` settings bound the time, output and stop.
  - A `Processes.Part.Hidden(credential)` names a credential of the plugin's own settings. The host looks it up in the
    plugin's keyring and hands it to the launcher as a `Secret`.
- The new boundary part `boundary-process` (`SecretInput.revealed`) is the only place a secret becomes process input.
  Only `util-process-launcher` may depend on it (`SecretRevealSuite`). `Streamed.Launch.hidden` writes the secret lines
  to standard input before the plain ones, and puts the secret entries in the environment. The plugin never holds the
  plaintext, and a log or a problem shows only `Secret(hidden)`.
- `SecretVault.resolveAll(references)` asks a vault for every reference at once. By default it calls `resolve` for each.
- The host no longer asks vaults while plugins register. Once every plugin has registered, it asks each vault once, for
  all the references that name it (`PluginHost.batched`), and every plugin's credential is then answered from those
  answers.
- A plugin's keyring is filled as soon as its own credentials resolve, so a vault's own password, session or token is
  ready before anyone asks the vault.
- `env:` references keep their rule (`HISTMERSION_PLUGIN_SECRET_*` or `plugin-host.secret-variables`), so a vault cannot
  read the server's own secrets.
- The vaults (`modules/plugins/vaults`) are built in. Like the other first-party plugins, they are pre-approved under the
  grants-digest approval.
- KeePassXC reads several references through one `keepassxc-cli open` session fed on standard input, so it unlocks once
  and the YubiKey is touched once. With `ykman` it tries only the connected keys, and otherwise tries them in order.

## Consequences

- A plugin built against generation 25 must be rebuilt, including the owner's `oabooks` and `scadu`.
- A program a vault launches inherits `PATH`, `HOME`, the user, locale, `TERM` and the temporary folder (the launcher's
  base set), as the AI runtimes do.
- The KeePassXC session's answers are read from the prompts `keepassxc-cli` prints. A CLI that changes its interactive
  prompt makes the session unreadable, and the vault then refuses rather than guessing.
- Master remembered the YubiKey that opened the database last. Next asks once per generation, and tries the detected
  keys in their configured order.

## Code

- `modules/plugin-api/src/main/scala/com/histmersion/plugin/api/Processes.scala` (`launch`, `Launch`, `Part`, `Launched`)
  and `SecretVault.scala` (`resolveAll`); `modules/plugin-api/spi/26`
- `modules/boundary-process/src/main/scala/com/histmersion/kernel/boundary/process/SecretInput.scala`
- `modules/util/process/launcher/src/main/scala/com/histmersion/util/process/Streamed.scala` (`Hidden`)
- `modules/util/plugins/infra/src/main/scala/com/histmersion/util/plugins/guard/GrantedProcesses.scala` (`launch`),
  `guard/Guarded.scala` (`resolveAll`, the vaults' ownership) and `PluginHost.scala` (`batched`, `Asking`)
- `modules/util/plugins/model/src/main/scala/com/histmersion/util/plugins/Keyring.scala` (`admitted`)
- `modules/plugins/vaults` (`KeePassXc`, `OnePassword`, `Bitwarden`)
