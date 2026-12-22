package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}
import util.runtime.Live
import util.storage.{Content, Files, Key, Location, Root}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class AgentGeneratorSuite extends FunSuite:
  private def offered: Vector[ToolName] = AgentDefinition.bundled.flatMap(_.tools).distinct

  private def canonical: Canonical =
    CanonicalFiles
      .bundled(offered, AgentRole.values.toVector)
      .fold(problems => throw IllegalStateException(problems.toString), identity)

  private def definition(name: String): Definition =
    canonical.definitions.find(_.name == AgentDefinition.Name.written(name)).getOrElse(fail(s"no $name"))

  private def system(definition: Definition, style: ToolStyle): String =
    canonical.system(definition, style).fold(problems => fail(problems.toString), _.text)

  private def tools(definition: Definition): Vector[String] = definition.tools.map(_.text)

  private def generation(
      claudeMod: AgentGeneration.Mod,
      codexBase: AgentGeneration.CodexBase,
      tokens: AgentGeneration.Tokens
  ): AgentGeneration =
    AgentGeneration.served(
      AgentGeneration
        .Served(publicUrl = AgentGeneration.Url("http://127.0.0.1:18000"), agentMcp = AgentGeneration.Url("")),
      claudeMod = claudeMod,
      interactiveMod = AgentGeneration.Mod.Off,
      codexToolOutputTokens = tokens,
      codexBase = codexBase,
      homepage = AgentGeneration.Url("https://github.com/histmersion/histmersion"),
      author = AgentGeneration.Author("Histmersion"),
      opencodeSchema = AgentGeneration.Url("https://opencode.ai/config.json")
    )

  private def settings: AgentGeneration =
    generation(
      claudeMod = AgentGeneration.Mod.On,
      codexBase = AgentGeneration.CodexBase.Full,
      tokens = AgentGeneration.Tokens(0)
    )

  private def tree(generation: AgentGeneration, runtime: AgentRuntime): Map[String, String] =
    RuntimeTrees
      .generated(canonical, generation, Vector(runtime), canonical.known(offered).toSet)
      .fold(problems => fail(problems.toString), _.files.map(file => file.path.text -> file.text.written).toMap)

  private def interactive(name: String): String =
    RuntimeTrees
      .repository(canonical, settings, canonical.known(offered).toSet)
      .fold(problems => fail(problems.toString), _.files)
      .find(_.path.text == s"plugin/agents/$name.md")
      .fold(fail(s"$name: not interactive"))(_.text.written)

  private def file(files: Map[String, String], path: String): String = files.getOrElse(path, fail(s"no $path"))

  test("every bundled definition parses, and every bundled fragment and skill holds text"):
    assertEquals(canonical.definitions.map(_.name), AgentDefinition.bundled.map(_.name))
    assertEquals(canonical.skills.size, 19)
    canonical.fragments.foreach(fragment => assert(fragment.body.text.trim.nonEmpty, fragment.name.text))
    canonical.skills.foreach(skill => assert(skill.body.text.trim.nonEmpty, skill.name.text))

  test("the manifest: role, tools, includes, interactive spec"):
    val skeptic = definition("article-skeptic")
    assertEquals(skeptic.role, AgentRole.Skeptic)
    assertEquals(tools(skeptic), Vector("get_source", "passages", "neighbors", "search", "query", "followups"))
    assertEquals(
      skeptic.include,
      Vector(Fragment.Name("review-common"), Fragment.Name("review-skeptic"), Fragment.Name("writing-rules"))
    )
    assertEquals(skeptic.interactive.map(_.tools.map(_.text)), Some(Vector("Bash", "Read")))
    assertEquals(tools(definition("article-cold-reader")), Vector.empty, "the cold reader reads the article only")
    assertEquals(tools(definition("enrich-classify")), Vector("facets", "search"))
    assert(!definition("enrich-classify").runtimes.contains(AgentRuntime.Interactive))

  test("the fixer answers with edits and dry-runs them; the compile writer may lint its draft"):
    val fixer = definition("article-fixer")
    assertEquals(tools(fixer), Vector("get_source", "passages", "neighbors", "search", "query", "check_edits"))
    assertEquals(fixer.maxTurns, Definition.MaxTurns(12))
    val prompt = system(fixer, ToolStyle.Claude)
    assert(prompt.contains("`mcp__histmersion__check_edits`") && prompt.contains("Edits, not a rewrite"), prompt)
    assert(!prompt.contains("WHOLE revised body"))
    assert(system(fixer, ToolStyle.Bare).contains("evidence: [[citekey]] @offset"))
    val writer = definition("compile-writer")
    assertEquals((tools(writer), writer.maxTurns), (Vector("check_edits"), Definition.MaxTurns(4)))
    assert(system(writer, ToolStyle.Bare).contains("check_edits"))
    Vector("article-skeptic", "article-rules-reviewer").foreach(name =>
      assert(system(definition(name), ToolStyle.Bare).contains("`{citekey, offset, quote}`"), name)
    )
    assert(!system(definition("article-cold-reader"), ToolStyle.Bare).contains("offset, quote"))

  test("#958: nobody writes the Not used list or the Method note — the writer and the fixer give reasons"):
    val writer = system(definition("compile-writer"), ToolStyle.Bare)
    assert(writer.contains("`reasons`: for each source of the claim table you do NOT cite"), writer)
    assert(
      !writer.contains("Open questions, Not used, Glossary") && !writer.contains("`_Method_` note at the end stating")
    )
    val fixer = system(definition("article-fixer"), ToolStyle.Bare)
    assert(
      fixer.contains("**Coverage reasons.**") && fixer.contains("<generated-sections>") &&
        fixer.contains("never written into the body"),
      fixer
    )
    assert(interactive("article-fixer").contains("--reason <citekey>=<why>"))
    assert(!fixer.contains("*Unresolved / Open questions*, and *Not used*"))
    val rules = definition("article-rules-reviewer")
    assertEquals(tools(rules), Vector("get_source", "passages", "neighbors", "search", "query", "article_coverage"))
    val reviewer = system(rules, ToolStyle.Claude)
    assert(reviewer.contains("`mcp__histmersion__article_coverage`") && reviewer.contains("check the REASONS"))
    assert(
      system(definition("article-skeptic"), ToolStyle.Bare).contains("A source dismissed\n  there whose record bears")
    )
    assert(writer.contains("never write those by hand") && writer.contains("histmersion article coverage <slug>"))

  test("the headless prompt: body, includes in order (the guide under its heading), skills inlined"):
    val skeptic = definition("article-skeptic")
    val prompt = system(skeptic, ToolStyle.Bare)
    assert(prompt.startsWith("You are the **specialist skeptic**"), prompt.take(80))
    val (common, notes, guide) = (
      prompt.indexOf("## Running inside the Histmersion server"),
      prompt.indexOf("Database errors you notice go in `proposals`"),
      prompt.indexOf("# The writing guide (docs/writing-guide.md)")
    )
    assert(common > 0 && notes > common && guide > notes, (common, notes, guide).toString)
    assert(!system(definition("article-cold-reader"), ToolStyle.Bare).contains("# The writing guide"))
    assert(system(skeptic, ToolStyle.Claude).contains("`mcp__histmersion__get_source`"))
    val withSkill = Canonical(
      Vector(skeptic.modify(_.skills).setTo(Vector(Skill.Name("histmersion-query")))),
      canonical.fragments,
      canonical.skills
    )
    assert(
      withSkill
        .system(withSkill.definitions.head, ToolStyle.Bare)
        .exists(_.text.contains("# Skill: histmersion-query"))
    )
    val missing = skeptic.modify(_.include).setTo(Vector(Fragment.Name("nope")))
    assertEquals(
      canonical.system(missing, ToolStyle.Bare).left.map(_.toVector),
      Left(Vector(Definition.Refused(missing.file, Definition.Flaw.IncludeMissing(Fragment.Name("nope")))))
    )

  test("Claude Code: the generated agent carries exactly the prompt the engine sends, its tools, and the mod"):
    val files = tree(settings, AgentRuntime.ClaudeCode)
    canonical.definitions.filter(_.runtimes.contains(AgentRuntime.ClaudeCode)).foreach { headless =>
      val name = AgentDefinition.Name.text(headless.name)
      assert(
        file(files, s"claude-code/headless/agents/$name.md")
          .endsWith(s"\n---\n${system(headless, ToolStyle.Claude)}\n"),
        s"$name: the generated agent drifted from the engine's prompt"
      )
    }
    val skeptic = file(files, "claude-code/headless/agents/article-skeptic.md")
    assert(
      skeptic.contains("tools: mcp__histmersion__get_source, mcp__histmersion__passages, mcp__histmersion__neighbors"),
      skeptic.take(400)
    )
    assert(skeptic.contains(", StructuredOutput\nmaxTurns: 21\n"), skeptic.take(600))
    val roles = file(files, "claude-code/roles/article-skeptic/settings.json")
    assert(
      roles.contains("\"defaultMode\": \"dontAsk\"") && roles.contains("\"Bash\"") &&
        roles.contains("\"StructuredOutput\"") && !roles.contains("disableAllHooks"),
      roles
    )
    assert(file(files, "claude-code/headless/hooks/quota-guard.ts").contains("$.turn.abort"))
    assert(!files.keys.exists(_.startsWith("claude-code/headless/.mcp.json")))
    assert(!file(files, "claude-code/headless/skills/review-article/SKILL.md").contains("allowed-tools"))
    assert(file(files, "claude-code/histmersion/skills/review-article/SKILL.md").contains("allowed-tools"))
    assert(file(files, "claude-code/histmersion/.mcp.json").contains("http://127.0.0.1:18000/mcp\""))
    assert(file(files, "claude-code/.claude-plugin/marketplace.json").contains("\"histmersion-local\""))
    assert(!files.values.exists(_.contains("{{tool:")), "no placeholder survives")
    val unmodded = tree(
      generation(
        claudeMod = AgentGeneration.Mod.Off,
        codexBase = AgentGeneration.CodexBase.Full,
        tokens = AgentGeneration.Tokens(0)
      ),
      AgentRuntime.ClaudeCode
    )
    assert(!unmodded.keys.exists(_.contains("quota-guard")))

  test("Codex: everything off in the base, one profile per role with its prompt and tools"):
    val files = tree(settings, AgentRuntime.Codex)
    val base = file(files, "codex/home/config.toml")
    Vector(
      "shell_tool = false",
      "web_search = \"disabled\"",
      "sandbox_mode = \"read-only\"",
      "approval_policy = \"never\"",
      "[agents]\nenabled = false",
      "enabled_tools = []",
      "bearer_token_env_var = \"HISTMERSION_RUN_TOKEN\""
    ).foreach(setting => assert(base.contains(setting), setting))
    val skeptic = file(files, "codex/home/article-skeptic.config.toml")
    assert(
      skeptic.contains(
        "enabled_tools = [\"get_source\", \"passages\", \"neighbors\", \"search\", \"query\", \"followups\"]"
      ),
      skeptic.takeRight(300)
    )
    val approved = "(?m)^\\[mcp_servers\\.histmersion\\.tools\\.([a-z_]+)\\]\\napproval_mode = \"approve\"$".r
      .findAllMatchIn(skeptic)
      .flatMap(found => Option(found.group(1)))
      .toVector
    assertEquals(approved, Vector("get_source", "passages", "neighbors", "search", "query", "followups"))
    val cold = file(files, "codex/home/article-cold-reader.config.toml")
    assert(!cold.contains("approval_mode"), "no tools: nothing approved")
    assert(
      skeptic.contains(
        s"developer_instructions = ${RuntimeTrees.tomlString(system(definition("article-skeptic"), ToolStyle.Bare))}"
      )
    )
    assert(cold.contains("enabled = false"), "no tools: no MCP server at all")
    assert(files.contains("codex/plugin/.codex-plugin/plugin.json"))
    assert(files.contains("codex/home/skills/histmersion-query/SKILL.md"))

  test("Codex: the base keeps the skills list and big tool outputs out of every request"):
    val base = file(tree(settings, AgentRuntime.Codex), "codex/home/config.toml")
    assert(base.contains("[skills]\ninclude_instructions = false\n\n[skills.bundled]\nenabled = false"), base)
    assert(!base.contains("tool_output_token_limit"), "0: the model's own limit")
    val limited = file(
      tree(
        generation(
          claudeMod = AgentGeneration.Mod.On,
          codexBase = AgentGeneration.CodexBase.Full,
          tokens = AgentGeneration.Tokens(6000)
        ),
        AgentRuntime.Codex
      ),
      "codex/home/config.toml"
    )
    assert(limited.contains("\ntool_output_token_limit = 6000\n"), limited)
    assert(limited.indexOf("tool_output_token_limit") < limited.indexOf("[skills]"), "a top-level key")

  test("Codex lean: the home carries Histmersion's base prompt and names it; builtin writes neither"):
    val files = tree(
      generation(
        claudeMod = AgentGeneration.Mod.On,
        codexBase = AgentGeneration.CodexBase.Lean,
        tokens = AgentGeneration.Tokens(6000)
      ),
      AgentRuntime.Codex
    )
    val base = file(files, "codex/home/config.toml")
    assert(base.contains("\nmodel_instructions_file = \"base-instructions.md\"\n"), base)
    assert(base.indexOf("model_instructions_file") < base.indexOf("[skills]"), "a top-level key")
    val instructions = file(files, "codex/home/base-instructions.md")
    Vector(
      "headless step of the Histmersion research server",
      "never ask a question",
      "`functions.exec`",
      "`await Promise.allSettled([...])`",
      "a few at a time",
      "the JSON object alone",
      "- Start every script with `// @exec: {\"max_output_tokens\": 6000}`.\n\n# Answer"
    ).foreach(kept => assert(instructions.contains(kept), s"lost: $kept\n$instructions"))
    Vector("PR", "rg", "SKILL.md", "plugin", "commentary` channel", "Visualizations", "{{").foreach(dropped =>
      assert(!instructions.contains(dropped), s"carries '$dropped'")
    )
    assert(instructions.length < 1600, instructions.length.toString)
    val unlimited = tree(
      generation(
        claudeMod = AgentGeneration.Mod.On,
        codexBase = AgentGeneration.CodexBase.Lean,
        tokens = AgentGeneration.Tokens(0)
      ),
      AgentRuntime.Codex
    )
    assert(!file(unlimited, "codex/home/base-instructions.md").contains("@exec"), "no output limit: no budget line")
    val builtin = tree(settings, AgentRuntime.Codex)
    assert(!file(builtin, "codex/home/config.toml").contains("model_instructions_file"))
    assert(!builtin.contains("codex/home/base-instructions.md"))

  test("agents.providers.codex.base-instructions: lean unless it says builtin, in any case and spacing"):
    assertEquals(
      AgentGeneration.CodexBase.configured(AgentGeneration.Instructions(" Builtin ")),
      AgentGeneration.CodexBase.Full
    )
    assertEquals(
      AgentGeneration.CodexBase.configured(AgentGeneration.Instructions("lean")),
      AgentGeneration.CodexBase.Lean
    )

  test("TOML strings hold any text"):
    assertEquals(RuntimeTrees.tomlString("a \"b\" \\ c\nd\te\u0001"), "\"a \\\"b\\\" \\\\ c\\nd\\te\\u0001\"")

  test("opencode: deny everything, allow the role's tools; the MCP header reads the run token"):
    val files = tree(settings, AgentRuntime.Opencode)
    val skeptic = file(files, "opencode/config/agents/article-skeptic.md")
    assert(skeptic.contains("  \"*\": deny\n  \"histmersion_get_source\": allow"), skeptic.take(400))
    assert(skeptic.contains("mode: primary"))
    val config = file(files, "opencode/config/opencode.json")
    assert(config.contains("Bearer {env:HISTMERSION_RUN_TOKEN}") && config.contains("\"*\": \"deny\""), config)
    assert(file(files, "opencode/config/skills/histmersion-query/SKILL.md").contains("histmersion_"))

  test("the whole tree generates under a server's runtimes dir; a placeholder naming no tool fails it"):
    val clock = Clock.fixed(Instant.parse("2026-12-18T00:00:00Z"), ZoneOffset.UTC)
    val written = Files
      .temporary(Location.AgentHomes) { out ?=>
        val homes: Root = out.path(Key.Root)
        val generated = BundledTrees(
          Live.fixed(settings),
          homes,
          offered,
          clock,
          CanonicalFiles.bundledReader(offered, AgentRole.values.toVector)
        ).generate(AgentRuntime.generated, None)
        (
          generated.map(_.written.runtimes),
          out.plain(Key("codex/home/article-skeptic.config.toml")),
          out.plain(Key("opencode/config/agents/enrich-classify.md"))
        )
      }
      .fold(problems => fail(problems.toString), identity)
    assertEquals(written, (Right(AgentRuntime.generated), true, true))
    val unknown = RuntimeTrees.generated(canonical, settings, AgentRuntime.generated, Set(ToolName("get_source")))
    assert(
      unknown.left.exists(_.toVector.exists {
        case Definition.Refused(_, Definition.Flaw.ToolUnknown(_)) => true
        case _                                                     => false
      }),
      unknown.toString
    )

  test("runtime generation reads current prompt overrides and leaves its prior tree intact on a malformed edit"):
    val clock = Clock.fixed(Instant.parse("2026-12-18T00:00:00Z"), ZoneOffset.UTC)
    val checked = Files.temporary(Location.AgentHomes) { out ?=>
      val _ = out.folder(Key("definitions")).fold(problems => fail(problems.toString), identity)
      val local = Files
        .existing(Location.AgentHomes, out.path(Key("definitions")))
        .fold(problems => fail(problems.toString), identity)
      val bundled = Files
        .bundled(Location.Install, getClass.getClassLoader, CanonicalFiles.bundle)
        .fold(problems => fail(problems.toString), identity)
      val probe = Key("probe.md")
      val original = bundled.read(probe).fold(problems => fail(problems.toString), identity).text
      val _ = local
        .write(probe, Content.utf8(original + "\nGenerated local instructions.\n"))
        .fold(problems => fail(problems.toString), identity)
      val source = CanonicalFiles
        .source(
          Live.fixed(Canonical.Directory.lift.carried(local.path(Key.Root))),
          offered,
          AgentRole.values.toVector
        )
        .fold(problems => fail(problems.toString), identity)
      val homes = out.path(Key("generated"))
      val generator = BundledTrees(Live.fixed(settings), homes, offered, clock, source)
      val _ = generator
        .generate(Vector(AgentRuntime.Opencode), None)
        .fold(problems => fail(problems.toString), identity)
      val rendered = Files.existing(Location.AgentHomes, homes).fold(problems => fail(problems.toString), identity)
      val key = Key("opencode/config/agents/probe.md")
      val written = rendered.read(key).fold(problems => fail(problems.toString), identity).text
      assert(written.contains("Generated local instructions."))
      val _ = local
        .write(probe, Content.utf8("No definition header.\n"))
        .fold(problems => fail(problems.toString), identity)
      assert(generator.generate(Vector(AgentRuntime.Opencode), None).isLeft)
      assertEquals(rendered.read(key).map(_.text), Right(written))
    }
    assertEquals(checked, Right(()))

  test("the interactive review agents are the hand-written definitions, byte for byte"):
    val skeptic = interactive("article-skeptic")
    assert(skeptic.startsWith("---\nname: article-skeptic\ndescription: A specialist adversary"), skeptic.take(120))
    assert(skeptic.contains("\nmodel: claude-opus-5-5\ntools: Bash, Read\n---\n"), skeptic.take(600))
