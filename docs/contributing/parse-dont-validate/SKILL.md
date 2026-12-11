---
name: parse-dont-validate
description: Use when a Histmersion type has an invariant, when input is checked, or when reading stored or client data.
---

# Parse, don't validate (G6, G8, G68, G100)

- **A type with an invariant has a private constructor** and a smart constructor on its companion returning `Either`:
  `final case class Period private (…)`.
- **A record built only from valid typed parts** keeps its public constructor.
- **Only the server checks,** once, where wire becomes domain, answering 400 with the reason. Client newtypes (api,
  web, cli, plugin-api) are `Pure`.
- **Everything read from storage is parsed;** never `assume`.
- **No empty string for "absent":** blank text is refused; absence is `Option`.
