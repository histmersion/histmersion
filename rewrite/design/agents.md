# The application's AI agents under tracked capabilities (TACIT)

The owner (2026-12-04): capabilities "also for agentic work to keep it safe via https://github.com/lampepfl/TACIT".
This file applies TACIT's model to Histmersion's agent engine (runs, steps, roles, tools; `../inventory/background.md`,
`../inventory/mcp-tools.md`). The capture-checking facts and flags it relies on are in
[`capabilities.md`](capabilities.md).

## 1. What TACIT is (read from the repository, release 0.2.3 of 15 Oct 2026)

- **Purpose.** "TACIT (Tracked Agent Capabilities In Types) is a safety harness for AI agents. Instead of calling tools
  directly, agents write code in Scala 3 with capture checking", which "enforces that agent code cannot forge access
  rights, cannot perform effects beyond its budget, and cannot leak information from pure sub-computations". Paper:
  Odersky, Zhao, Xu, Bračevac, Pham, "Securing Agents With Tracked Capabilities", Proceedings of the ACM Conference
  on AI and Agentic Systems (CAIS) 2026, doi 10.1145/3786335.3813127, arXiv 2603.00991.
- **Components.** The Scala 3 compiler (agent code "type-checked with capture checking enabled in *safe mode*"), a
  Scala REPL that runs the compiled code (stateless, or sessions capped at 100), and a capability library, "the sole
  gateway through which agent code interacts with the real world". It is an MCP server over stdio with six tools:
  `execute_scala`, `create_repl_session`, `execute_in_session`, `list_sessions`, `delete_repl_session`,
  `show_interface`.
- **The capability API.** Scoped request methods lend a capability to a block, from which it cannot escape:
  `requestFileSystem[T](root: String)(op: FileSystem^ ?=> T)(using IOCapability): T`,
  `requestExecPermission[T](commands: Set[String])(op: ProcessPermission^ ?=> T)(using IOCapability): T`,
  `requestNetwork[T](hosts: Set[String])(op: Network^ ?=> T)(using IOCapability): T`; operations take the capability
  as a `using` parameter (`def access(path: String)(using fs: FileSystem): FileEntry^{fs}`). Every capability class
  extends `caps.SharedCapability` and has a `private[library]` constructor, so agent code can neither instantiate nor
  extend one. A server-side policy (`commandPermissions`, `networkPermissions`, `allowedRoots`) bounds what a scope
  may request: "a command must be in both to actually run".
- **Information flow.** Files under classified paths read as `Classified[String]`, whose `map` takes only a pure
  function, so "you can transform the data, but you cannot send it anywhere"; a separate trusted local LLM
  (`chat(Classified[String]): Classified[String]`) may see it ("dual LLM"); a classified value may reach an
  allowlisted host only as a secret header or a classified POST body.
- **Safe mode.** `import language.experimental.safe`: no unchecked casts or matches, nothing from `caps.unsafe`, no
  `@unchecked`, no runtime reflection, capture checking and explicit nulls on, global objects only if "implemented
  safely" (or marked `@assumeSafe`, "assumed to be callable from agent-generated code"). The README: "Safe mode is an
  experimental feature still under active development"; by default TACIT also runs a regex validator over the agent's
  code (`CodeValidator`: `java.io`, `java.nio`, `ProcessBuilder`, `java.net`, `.asInstanceOf`, `caps.unsafe`,
  reflection, `System.getenv`, `new Thread`, …).
- **Results reported.** In classified mode, Claude Sonnet 4.6 and MiniMax M2.5 reached "100% security across all 131
  trials", utility 99.2 % and 90.0 %; on τ²-bench and SWE-bench Lite the capability harness "match[es] or slightly
  exceed[s] standard tool-calling baselines".
- **How it is built.** sbt 1.13.0 (README: "JDK 17+ and sbt 1.12+"), `-release:17`, and a **pinned Scala nightly**:
  `val scala3Version = "3.10.2-RC1-bin-20261015-88be2f5-NIGHTLY"`; the library compiles with
  `-language:experimental.captureChecking -language:experimental.modularity -Yexplicit-nulls -Wsafe-init`; the server
  depends on `scala3-compiler` and `scala3-repl` at run time, circe, scopt and openai-java; licence Apache-2.0
  (compatible with Histmersion's AGPL). Its README: "Capture checking is experimental … Compiler behavior may change
  across Scala 3 nightly versions." The execution timeout is "best-effort … a robustness guard, not a sandbox
  boundary". A ready-made terminal agent on it, ATC (`lampepfl/atc`), offers "deny by default, with temporary and
  per-session grants".
- **Its own recommendation for agent clients:** disable the agent's built-in file, shell and network tools so every
  effect goes through the harness. Histmersion's command-line runtimes already do so (Claude Code with `--tools ""`
  and `--allowedTools` limited to the role's tools; Codex with shell, web and plugins off and a read-only sandbox), and
  the new runtime plugins keep it.

## 2. Tool capabilities in the engine (built in M9)

Today a run's token selects its agent and `/mcp/agent` offers only that role's allowlisted tools (ADR 0037); the
allowlists are data (`workflows.txt`), checked at run time. The new engine makes the allowlist a set of capabilities,
TACIT's way:

```scala
package com.histmersion.domain.automation.agents

final class ToolGrant[T <: Tool] private[agents] (run: Id[Run]) extends Authority

trait ToolContribution[T <: Tool, In, Out]:
  def call(input: In)(using ToolGrant[T]): Either[Problems, Out]

abstract class Role[Tools <: Tool](val name: Role.Name)
object ArticleFixer extends Role[GetSource & Passages & Neighbors & Search & Query & CheckEdits](Role.Name("article-fixer"))

def step[R <: Role[?]](role: R)(work: Toolbox[R]^ ?=> Step.Outcome)(using Scope): Step.Outcome
```

- **No forging.** `ToolGrant`'s constructor is private to the engine (TACIT's `private[library]` rule); a contributed
  tool (library, research) can only be called by code that holds its grant, and only the engine's `step` lends grants.
- **Grants equal the role's type.** The step's `Toolbox[R]` holds exactly the grants of the role's tool types; the
  dispatcher that answers a model's tool call is built from it, so a tool outside the role is not in its table. What
  the model asks for is still decided at run time; the type guarantees the dispatcher cannot reach anything else. A
  workflow that names a tool no area contributes fails the registry's construction in its test.
- **No escape.** A grant lives for one step: kept in a field, returned, or captured by a fork that outlives the step,
  it is the "outlives its scope" error. A paused run resumes with new grants for its next step, never stored ones.
- **Agents read; people write.** A `ToolGrant` is not a `Granted[P]` for any write permission, and every service write
  method requires one (`features.md` §5): a tool's `call` can reach read methods only, so an agent tool cannot write,
  by type. What an
  agent changes is a proposal its step answers, settled by the workflow through the contributor's service under the
  approving principal's `Granted[P]` (the approvals of today; auto-approval within caps is a `Principal.System`
  grant, E34).
- **Reads by declaration.** A tool declares the read permissions its call needs; with `ToolGrant[T]` the step lends
  exactly those `Granted[P]` (minted through the registry's `Authorizer` for the run's `Principal.Agent`), so a tool
  cannot read beyond its declaration either.
- **Capped by the person.** The run's grants are the role's tools intersected with the starting person's permissions
  (features.md §5); the intersection is computed when the run starts and a missing permission removes the tool from
  the role's `Toolbox` for that run, shown in `run show`.
- **Secrets and the provider.** API keys reach a provider only through `util.http`'s signing (`Secret.Use`), never
  agent-visible, as TACIT's `secretHeaders`. Personal data (notes, bookmarks, read marks) is not offered to any agent
  tool; if a later feature offers it, it is a `Classified` value that only a provider declared local may read
  (TACIT's dual-LLM rule), decided then.

## 3. TACIT itself as an agent runtime (spike in M9, feature after the cut-over)

TACIT's stronger form lets the agent write code against a capability API instead of calling tools one by one. For
Histmersion that is a Histmersion capability library over the same read services (`requestLibraryRead { search(…);
passages(…) }`, `requestArticleCheck { checkEdits(…) }`), compiled in safe mode for a role that is granted it, and
offered as one more runtime of a role (`execute_scala` beside the role's MCP tools).

- **Where it runs.** It compiles and loads code at run time, which a closed-world native image cannot do
  (`runtime.md` §6): a JVM sidecar supervised by `util.process`, speaking MCP over stdio (TACIT's own transport), with
  the role's grants passed as its policy (`networkPermissions` empty, no `requestFileSystem`, no `requestExecPermission`:
  the library offers only Histmersion reads, which it calls back over the run's token).
- **Why not in M9 proper:** TACIT pins a Scala nightly (§1), safe mode is "experimental … still under active
  development", each session "carries a full compiler instance" (memory on a machine the owner shares with other
  work), and the timeout is best-effort. The spike measures memory per session, start-up time and whether a stable
  3.10.x compiler suffices; the feature is decided after the cut-over (decision D18).
- **Enforcement for it,** when adopted: the capability library is its own project (`agent-sandbox`), the only part
  where `@assumeSafe` is allowed (E-SUPPRESS names the part in its definition); the sidecar's policy is generated from
  the role's type, never written by hand.

## 4. The rewrite's own coding agents

The owner's words can also be read as running the lanes (the coding agents that build the rewrite) under TACIT or ATC.
The plan's guarantee for the code they write is the build (`../enforcement.md`); a harness would bound what a lane can
do on the machine (files, processes, network), a different and complementary property. Lanes need sbt, git, gh and
the native-image toolchain, which TACIT would have to allow as commands, and every one of them runs arbitrary code from
the build. Decision D19 records the choice; the recommendation is to trial ATC on one lane for a week in M0 and decide
from its friction log.
