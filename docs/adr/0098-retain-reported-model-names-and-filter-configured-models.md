# Retain reported model names and filter configured models

Status: accepted under D1's master-as-specification rule; corrects the summary interpretation in ADR 0114.

Master's AgentRepo.usedModel and runFacets use jobs.model and agent_steps.model for run filters and facets.
They do not use actual_model. That separate column retains the name reported by the provider, which can be an
unqualified name such as scripted. Preferring actual_model in summaries loses configured step references and
can invent a provider facet from an unqualified served name.

Both summaries now collect configured step models, alongside the run's configured model at the read boundary.
The production model adapter records the served name verbatim rather than adding the configured provider.
Detail and comparison retain that value independently. Existing stored values are read unchanged; this corrects
new writes and filtering without rewriting adopted data or changing the public schema.

Shared contracts cover configured run and step models, an unqualified legacy served name and a qualified
reported name. They require exact configured model/provider facets and reject a served-name-only match.
Production adapter tests retain raw served names through retries and provider/runtime failure attempts.
