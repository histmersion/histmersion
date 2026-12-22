# Share durable run operations across surfaces

Status: accepted for M9 S7 under D6's shared-operation and unreleased-shape decisions.

The run catalogue declares REST, MCP and CLI operations once. The existing MCP names `start_run` and
`run_status` retain their meaning. The latter remains a combined detail/comparison/list read, while the CLI
keeps its dedicated run, runs, show, compare, pause, resume and cancel commands. A compact status read lets the
ordinary CLI job projection follow the same run id and state under its existing deadline and retry policy.
No-wait returns the queue acknowledgement; a waiting or paused run does not keep the client polling.

List and compact status read bulk step summaries through the journal owner, without loading checkpoints' output
documents or message traces. The PostgreSQL projection groups all requested runs in one query and uses only
precompiled tuple codecs; Chimney maps the four token columns into usage with the adopted schema's zero reasoning
field. Both twins sum failed as well as successful attempts. After the master comparison in ADR 0098, run model
filters and facets use each step's configured reference; its provider-reported name remains separate in detail.
Detail and comparison retain every attempt and ordered message separately.

Run lists use one domain query for repeated filters, UTC time bounds, keyset cursors and counts. Each facet ignores
only its own dimension; state counts ignore the status filter. Configured run models participate alongside the
step summaries. Legacy absent origins read as person without supplying any missing execution principal. Pages
retain the shared search/default maximum and remain bounded for refreshes through an upTo cursor. JSON groups
the rows and page metadata in the body so REST, MCP and CLI can render the same counts and continuation.
The facet bound preserves master's 40-value default and is a positive, reloadable setting.

Wire records are distinct from domain and storage records. Chimney derives context, observation, step and trace
projections, with explicit lifted transformers where role names differ. JSON documents travel as document strings,
as agent-state values already do. This retains complete stored error data and opaque workflow parameters without
giving the wire layer a second JSON tree representation. Admission uses the existing bounded JSON document parser.

The controller requires the supervisor's current lease for start and control. The engine rechecks that lease in
the publication transaction. The caller's principal is stored separately from optional creation attribution.
The controller adopts configured budgets at admission, rejects negative overrides and preserves immutable request
context through resume. Authorization is shared by all transports. Handler captures are named, so a scoped
controller cannot be silently stored in a capture-free handler.

The infrastructure catalogue does not invent registered programs. Workflow-specific preflight and comparison
interpretations remain with the program owners assigned by the milestone plan. These surface contracts establish
infrastructure behavior, not whole workflow replay or native-image evidence.
