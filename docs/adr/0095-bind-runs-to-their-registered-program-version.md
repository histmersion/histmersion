# Bind runs to their registered program version

Status: accepted under D1's master-as-specification rule.

Master stores a pipeline version at admission and refuses execution when the registered pipeline changed.
RunProgram now declares its version. Engine admission stamps that registered version into durable specification
metadata, overriding any supplied internal request value. Both ordinary programs and the retained-generation
adapter expose the registered version; execution checks the selected program again inside its retained bracket.

A stored version mismatch fails before starter resolution, client construction or checkpoint execution and asks
the caller to start a new run. Legacy absence remains accepted, matching master's optional version check. Program
and missing-starter refusals now have explicit public wording. No version is invented for historical rows and no
schema or enforcement setting changes.

The production adapter contract checks mismatch refusal without changing attempts or calling the client, while
its legacy run still replays. Both store twins check that admission persists the registered version rather than
the caller-supplied value. The production registry remains empty until the workflow-owning slices contribute
their real programs; this guard does not register placeholder workflows.
