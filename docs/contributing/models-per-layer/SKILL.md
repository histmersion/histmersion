---
name: models-per-layer
description: Use when defining a record that crosses Histmersion layers (wire, domain, stored) or converting between them.
---

# Models per layer (G5, G7)

- **Wire, domain and stored models are separate,** each in its own package. Chimney converts between them.
- **chimney-iron converts same-named newtypes with the same constraint** for free. Write a `Transformer` to opt out,
  or when the conversion must check.
- **One concept has one type per layer;** no second name for the same thing.
- **Codecs, schemas and `DbCodec`s live in wire, stored and config packages,** never on a domain companion.
- **Plugins have their own types.**
