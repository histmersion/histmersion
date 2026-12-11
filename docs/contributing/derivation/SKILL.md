---
name: derivation
description: Use when a Histmersion type needs a JSON codec, schema, config reader, CanEqual or DbCodec.
---

# Derivation (G18, G48, G62, G64, G67)

- **Request instances in the `derives` clause** (`derives JsonCodec, KindlingsSchema, ConfigReader, CanEqual`). Never
  a separate `given … = derived`, never a hand-written codec, schema or reader. If derivation fails, fix the model.
- **Codec and schema come from the same type and one Jsoniter config.** Schemas use Kindlings annotations.
- **No default arguments in wire records.**
- **circe appears only behind Chimp (MCP) and sttp-ai,** one adapter each.
- **A hand-written `DbCodec`,** only where derivation can't apply, implements `readSingleOption`.
