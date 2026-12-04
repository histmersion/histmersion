# Spike: Kindlings derivation policy scopes (M0, E-DERIVE / M-DERIVE)

Run on 2026-12-04 with Kindlings 0.4.1 (jsoniter, tapir-schema, sconfig), Scala 3.10.2-RC2. Sources: branch
`m0-spikes`, `spikes/derivation-policy/` (`cases/` one file per case, `run.sh`).

Settings per namespace (`jsoniterDerivation`, `tapirSchemaDerivation`, `sconfigDerivation`), one `-Xmacro-settings`
option per key: `policy.enabled` set to `opt-in`; `policy.allowedScopes` set to `com.histmersion.api`,
`com.histmersion.config` and `<stored>`, separated by semicolons; `policy.optInByImport` set to `false`.

| case | package | `<stored>` = `com.histmersion.domain.*.stored` | `<stored>` = `com.histmersion.domain.library.stored` |
|---|---|---|---|
| `Allowed` (`derives KindlingsJsonValueCodec, KindlingsSchema`) | `com.histmersion.api.library` | compiles | compiles |
| `Config` (`derives ConfigReader`) | `com.histmersion.config.library` | compiles | compiles |
| `StoredWildcard` (`derives KindlingsJsonValueCodec`) | `com.histmersion.domain.library.stored` | **fails** | compiles |
| `DeniedModel` | `com.histmersion.domain.library` | fails | fails |
| `MarkerImport` (imports `allowDerivationForJsoniterDerivation`) | `com.histmersion.domain.research` | fails | fails |

The error: "Macro derivation failed with the following errors: - Derivation of
KindlingsJsonValueCodec[com.histmersion.domain.library.Source] is enabled only in the following scopes: -
com.histmersion.api - com.histmersion.config - com.histmersion.domain.*.stored".

## Findings

- The policy does what M-DERIVE needs: a `derives` outside the scopes is a compile error, and with
  `optInByImport=false` the marker import is not an escape hatch.
- **Scopes are prefixes, not patterns**: `com.histmersion.api` covers `com.histmersion.api.library`, but
  `com.histmersion.domain.*.stored` matches nothing (the `*` is taken literally).

## Decision for the plan

The enforcement plugin generates `allowedScopes` from the architecture table: `com.histmersion.api`,
`com.histmersion.config`, and one `com.histmersion.domain.<area>.stored` entry per area (`kernel.md` §6's wildcard
becomes that generated list). No upstream change is required; a pattern syntax would be a convenience (a Kindlings
feature-request draft is in the lane's handoff, optional). Lane A: the test configurations that derive scalacheck
generators (law suites) need their own scope (the law-suite package) for `scalacheckDerivation`, or the settings
applied to `Compile` only.
