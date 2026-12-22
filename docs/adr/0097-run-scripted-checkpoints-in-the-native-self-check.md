# Run scripted checkpoints in the native self-check

Status: accepted under S7's scripted native-step smoke requirement.

The existing server --self-check now runs a database-free scripted engine before reporting success. It reads the
bundled document, supervision, watchdog and step settings, takes an in-memory lease, checkpoints a model answer,
pauses, resumes and replays that completed answer through the production JSON checkpoint codec. The following
code step records a dry write without performing it. Success requires one model call, two completed checkpoints,
unchanged dry mode and no performed write. The clock comes from the entry point; the JVM test injects one.

The payload uses an existing wire type's Kindlings-derived codec. No alternate codec, reflection metadata,
production workflow registration, provider call or database is introduced. This scripted workflow is confined
to the explicit diagnostic entry point. The existing CI native-hello command already invokes server --self-check
and now fails if this run check fails, so no workflow or build-rule edit is required.

The JVM contract proves the entry point and script run successfully. A native-image run of this head is still
required CI evidence. The lane neither builds native images locally nor pushes under this task's instructions.
