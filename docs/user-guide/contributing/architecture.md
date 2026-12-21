# Architecture

The authoritative target is {{ repo_file("rewrite/design/README.md") }}. The build declares every
part and allowed edge in {{ repo_file("project/enforcement") }}; `build.sbt` declares no projects.
Master's `values → api → core → db` module table and its manual handler-wiring checklist do not
describe next.

## Parts and boundaries

Each domain area has separate model, wire, infrastructure and surface parts. Model services have
in-memory twins and repository ports; infrastructure implements persistence. Wire parts define
typed operations. Surface parts parse requests and call services with the required grants.
The server composes domains; CLI and web clients use the declared operations rather than the
database. See {{ repo_file("rewrite/design/modules.md") }} and
{{ repo_file("rewrite/design/features.md") }}.

```mermaid
flowchart LR
    CLI[CLI] --> HTTP[HTTP projection]
    WEB[Scala.js page] --> HTTP
    MCP[MCP client] --> TOOLS[MCP projection]
    HTTP --> OPS[Declared operations]
    TOOLS --> OPS
    OPS --> SERVICE[Domain services]
    SERVICE --> PORT[Repository ports]
    PORT --> DB[(PostgreSQL and PostGIS)]
```

An operation declares its input, output, permission and surfaces once. Surface exclusions carry
reasons. Adding an operation follows its area's catalogue and controller, rather than adding
independent CLI, HTTP and MCP inventories. M11 S8 projects the same registries into reference
pages.

## Capabilities and verification

Capture checking ties transactions, resources, plugin generations and other capabilities to
their scope. A write requires a write transaction and the operation's grant. Pure decisions in
verified parts are also checked by Stainless. Read
{{ repo_file("rewrite/design/capabilities.md") }} and
{{ repo_file("rewrite/design/verification.md") }} before changing their boundaries.

## Reading the design

| concern | source |
|---|---|
| types, years and wire codecs | {{ repo_file("rewrite/design/kernel.md") }} |
| SQL, transactions and stored formats | {{ repo_file("rewrite/design/persistence.md") }} |
| settings, reload, processes and logging | {{ repo_file("rewrite/design/runtime.md") }} |
| plugins and their grants | {{ repo_file("rewrite/design/plugins.md") }} |
| browser state and rendering | {{ repo_file("rewrite/design/web.md") }} |
| agents, tools and human writes | {{ repo_file("rewrite/design/agents.md") }} |
| library choices | {{ repo_file("rewrite/design/dependencies.md") }} |
| prose compiled from sources | {{ repo_file("docs/writing-guide.md") }} |
| map and timeline evidence | {{ repo_file("docs/visualization-guide.md") }} |
| inherited decisions and rewrite status | {{ repo_file("docs/adr/README.md") }} |

Master's retained research notes are historical context. The rewrite design, milestone acceptance
and actual catalogues determine what next provides. Existing live data, settings and the data
directory are compatibility constraints; migration evidence lives in {{ repo_file("rewrite/migration.md") }}.
