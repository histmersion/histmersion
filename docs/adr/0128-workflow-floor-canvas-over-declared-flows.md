# 0128. The workflow floor draws declared flows on a canvas, with buttons for the keyboard

- Status: accepted
- Date: 2027-01-02

## Context

Issue #149 asks for a live isometric view of the automation: every kind of work as a small building on a grid, the
lines between them as arrow tape coloured by status, and each building's queue over its roof
(`rewrite/design/workflow-floor.md`, the owner-reviewed second round, and its mock). Three choices had to be made
before it could be built.

- **Where the lines come from.** The lines between kinds of work live in each kind's code (`evaluate`, `afterDone`,
  the chained items), not in any registry, and inferring them from history would show only what ran lately.
- **How the floor is drawn.** The stylesheet rule says a value that comes from data crosses into the page as a CSS
  custom property. An SVG floor would put layout coordinates into geometry attributes (`points`, `transform`), which
  the rule does not name, and would animate dozens of dash offsets through the DOM.
- **How a person who does not use a mouse reads it.** A canvas is invisible to assistive technology.

## Decision

- **Flows are declared by the owner of each kind.** `Contributions` gains `flows` (`Flow(from, to)` between
  `Flow.End`s: an item kind, a decision kind, a person's list, the scheduler) and `sites` (the building a kind is drawn
  as). The library declares its own (`WatchKind.flows`), research its own (`SeedManagerKind.flows`), so automation
  names no library or research word. `Workflows.of` refuses a flow whose item kind nobody registers, a flow declared
  twice, a kind sited twice and a site no flow or kind names. The server's `AgentRegistry` passes on only the flows
  whose kinds the running instance registered.
- **One read, one projection.** `Floorplan` (automation model) projects the topology and the facts the scheduler,
  managers, approvals and lists already hold onto one status per line, with the scheduler's own `Pass.Why`, the
  backoff, the hold or the decider carried as the cause; the only floor rule is the total mapping from a cause to a
  severity and the order that picks a line's dominant one (`Person > Setting > Provider > Drain > Capacity >
  Scheduled`). `FloorOperations.ShowFloor` serves it on REST (`GET /api/agents/floor`), MCP (`floor`) and the CLI
  (`histmersion agent floor`).
- **Canvas 2D, as the map markers and the citation graph do (ADR 0025).** `web.floor.FloorLayout` lays the graph out
  in pure Scala (layers by longest path, barycentre rows, routes along the grid's two axes only) once per topology;
  `FloorArt` describes every building and tape as shapes in grid space; `FloorPainter` draws them through the one
  2:1 projection, every colour read from a `--floor-*` token and every tint mixed from the family token. The page's
  state changes no layout, so nothing moves while the owner watches.
- **Buttons carry the keyboard and the names.** A list of buttons, one per building and per pipe that is not idle,
  is laid over the canvas through `--floor-x` and `--floor-y`; each button's accessible name says what the building
  does, what waits and why. The arrow keys follow the pipes. A table of the same rows is always in the accessibility
  tree and shown on demand.
- **Motion only while something works.** One `requestAnimationFrame` loop runs while a pipe is working or a building
  runs, the window is mounted and the system does not ask for reduced motion; otherwise the floor is drawn once per
  change, every part at rest and the arrows still.

## Consequences

- A new kind of work appears on the floor as soon as its owner registers it; a line appears once its owner declares
  the flow. A kind that starts chaining somewhere new without a flow is not yet caught by a test (the design's
  `FlowsLaw` over the kinds' contract suites is a follow-up of #149).
- The floor polls `ShowFloor` at `ui.job-poll-ms` while the document is visible; the answer is computed from the
  scheduler's last pass and three small reads, so no new index is needed.
- The goal and pipeline scopes, rates, the bottleneck marker and the stations inside a workflow are not built yet
  (#149 stays open for them).
