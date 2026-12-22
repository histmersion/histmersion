# Run scripted checkpoints in the native self-check

Status: accepted under S7's scripted native-step smoke requirement.

The existing server --self-check now runs a database-free scripted engine before reporting success. It reads the
bundled document, supervision, watchdog and step settings, takes an in-memory lease, checkpoints a model answer,
pauses, resumes and replays that completed answer through the production JSON checkpoint codec. The following
code step records a dry write without performing it. Success requires one model call, two completed checkpoints,
unchanged dry mode and no performed write. The clock comes from the entry point; the JVM test injects one.

The initial harness supplied an answer directly. The completed harness uses the production plugin discovery,
registration, model-client factory, command grant, whole-step adapter, streamed process, JSON answer decoder and
RunModels token bracket. Admission and resume use the shared run controller. A temporary executable emits a fixed
Claude-code stream after consuming the prompt.
The check requires its reported model and observed input usage in the durable attempt. Its command setting,
home and generated trees belong to that temporary scope; outbound HTTP is refused. No installed AI executable,
credential or real provider is used. Token and process bounds come from the bundled settings.

The payload uses an existing wire type's Kindlings-derived codec. No alternate codec, reflection metadata,
production workflow registration or database is introduced. This scripted workflow is confined to the explicit
diagnostic entry point. The existing CI native-hello command already invokes server --self-check and now fails
if this run check fails, so no workflow or build-rule edit is required.

The JVM contract proves the entry point and script run successfully. A native-image run of this head is still
required CI evidence. The lane neither builds native images locally nor pushes under this task's instructions.
