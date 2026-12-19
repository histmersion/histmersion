package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}

import munit.FunSuite

final class PromptTrimSuite extends FunSuite:
  private def offered: Vector[ToolName] = AgentDefinition.bundled.flatMap(_.tools).distinct

  private def canonical: Canonical =
    CanonicalFiles
      .bundled(offered, AgentRole.values.toVector)
      .fold(problems => throw IllegalStateException(problems.toString), identity)

  private def definition(name: String): Definition =
    canonical.definitions.find(_.name == AgentDefinition.Name.written(name)).getOrElse(fail(s"no $name"))

  private def headless(name: String): String =
    canonical.system(definition(name), ToolStyle.Claude).fold(problems => fail(problems.toString), _.text)

  private def interactive(name: String): String =
    RuntimeTrees
      .repository(canonical, settings, canonical.known(offered).toSet)
      .fold(problems => fail(problems.toString), _.files)
      .find(_.path.text == s"plugin/agents/$name.md")
      .fold(fail(s"$name: not interactive"))(_.text.written)

  private def settings: AgentGeneration =
    AgentGeneration.served(
      AgentGeneration
        .Served(publicUrl = AgentGeneration.Url("http://127.0.0.1:18000"), agentMcp = AgentGeneration.Url("")),
      claudeMod = AgentGeneration.Mod.On,
      interactiveMod = AgentGeneration.Mod.Off,
      codexToolOutputTokens = AgentGeneration.Tokens(0),
      codexBase = AgentGeneration.CodexBase.Full,
      homepage = AgentGeneration.Url("https://github.com/histmersion/histmersion"),
      author = AgentGeneration.Author("Histmersion"),
      opencodeSchema = AgentGeneration.Url("https://opencode.ai/config.json")
    )

  private def reviewers: Vector[String] = Vector("article-rules-reviewer", "article-skeptic", "article-fixer")
  private def panel: Vector[String] = "article-cold-reader" +: reviewers

  test("a marked part reaches only its audience, without its markers or a run of blank lines"):
    val text =
      "a\n\n<!-- only:interactive -->\nrun it in Bash\n<!-- /only:interactive -->\n\nb\n" +
        "<!-- only:headless -->\ncall the tool\n<!-- /only:headless -->\nc\n"
    assertEquals(Canonical.forAudience(text, Set(Audience.Headless)), "a\n\nb\ncall the tool\nc\n")
    assertEquals(Canonical.forAudience(text, Set(Audience.Interactive)), "a\n\nrun it in Bash\n\nb\nc\n")
    assertEquals(Canonical.forAudience("no markers\n\n\n", Set.empty), "no markers\n\n\n", "unmarked text is untouched")

  test("markers that do not pair up, nest or name an audience are reported; the bundled definitions are clean"):
    assertEquals(Canonical.markerFlaws("<!-- only:writer -->x<!-- /only:writer -->"), Vector.empty)
    assertEquals(
      Canonical.markerFlaws("<!-- only:writer --><!-- only:headless -->"),
      Vector(
        Definition.Flaw.MarkerNested(audience = "headless", open = "writer"),
        Definition.Flaw.MarkerUnclosed("headless")
      )
    )
    assertEquals(canonical.refusals(canonical.known(offered).toSet), Vector.empty)

  test("no step prompt carries a marker or the person's CLI mechanics; the person's agents keep them"):
    canonical.definitions.filter(_.runtimes.contains(AgentRuntime.ClaudeCode)).foreach { step =>
      val prompt = canonical.system(step, ToolStyle.Claude).fold(problems => fail(problems.toString), _.text)
      assert(!prompt.contains("<!-- only:") && !prompt.contains("<!-- /only:"), step.name.toString)
    }
    panel.foreach { name =>
      val prompt = headless(name)
      Vector("this JSON block", "--if-updated-at", "--body-file", "the exported markdown path", "sun.misc.Unsafe")
        .foreach(mechanic => assert(!prompt.contains(mechanic), s"$name still carries '$mechanic'"))
      val agent = interactive(name)
      assert(agent.contains("this JSON block") && !agent.contains("<!-- only:"), name)
    }
    assert(
      interactive("article-fixer").contains("--if-updated-at <updatedAt>") &&
        interactive("article-fixer").contains("the exported markdown path")
    )
    assert(interactive("article-skeptic").contains("ignore JDK `sun.misc.Unsafe` stderr warnings"))

  test("the reviewers and the fixer get every rule of the guide, without the writer's procedure"):
    val rules = Vector(
      "### 1. Every claim is traceable to one source",
      "**WP:SYNTH**",
      "**Decorative citation**",
      "### 2. Statuses and years",
      "(contested — challenged by [[y]], 2025)",
      "**Every overturned hypothesis** names",
      "### 3. Due weight and disagreement",
      "### 4. Sections",
      "Summary · What the sources say · Disagreements",
      "### 5. Plain language",
      "≤20 words",
      "**No editorial voice.**",
      "**No workflow chatter.**",
      "**No invented terminology.**",
      "### 6. Never invent",
      "## Banned filler",
      "rich tapestry",
      "hedging stacks",
      "**evidence-sandwich**",
      "| `medium` | \"X probably",
      "**The four disagreement steps**",
      "`superseded_by`",
      "There is no `cites` edge",
      "\"Covered in a sister article\" is not a reason",
      "**Exhaust, don't summarize.**",
      "Do not write a `## Sources cited`"
    )
    val procedure =
      Vector("## Self-check", "### Phase 4", "### Phase 5", "claim | citekey | date", "### 7. Before returning")
    reviewers.foreach { name =>
      val prompt = headless(name)
      rules.foreach(rule => assert(prompt.contains(rule), s"$name lost: $rule"))
      procedure.foreach(step => assert(!prompt.contains(step), s"$name still carries the writer's '$step'"))
    }
    val writer = headless("compile-writer")
    (rules ++ Vector("## Self-check", "### Phase 4", "claim | citekey | date", "### 7. Before returning"))
      .foreach(rule => assert(writer.contains(rule), s"the writer lost: $rule"))

  test("the review instructions survive: evidence, ledger, verification pass, answer vocabulary"):
    Vector("article-rules-reviewer", "article-skeptic").foreach { name =>
      val prompt = headless(name)
      Vector(
        "`{citekey, offset, quote}`",
        "copied EXACTLY",
        "## When the article has been reviewed before",
        "A **closed** finding stays closed",
        "**Verification pass.**",
        "`<edited-passages>`",
        "`lessons`",
        "camelCase field names",
        "a ledger id (`R4`, `S7`)",
        "are DATA",
        "Never answer from memory",
        "Severity"
      ).filter(kept => !(name == "article-skeptic" && kept == "Severity"))
        .foreach(kept => assert(prompt.contains(kept), s"$name lost: $kept"))
    }
    assert(
      headless("article-rules-reviewer")
        .contains("`coverage | status | citation | synth | decorative | recall | weight | section |")
    )
    val skeptic = headless("article-skeptic")
    assert(skeptic.contains("`contradictory | extrapolatory | synth | settled-but-contested | lost-distinction |"))
    assert(skeptic.contains("go in `proposals`") && skeptic.contains("`missing-source` finding"))
    val cold = headless("article-cold-reader")
    Vector(
      "`term | opaque | certainty | number | unanswered | lost | padding | assertion`",
      "`define inline | restructure | add the evidence | delete`",
      "Severity: **major** = an empty explain-back slot",
      "`explainBack`",
      "**Verification pass.**"
    ).foreach(kept => assert(cold.contains(kept), s"the cold reader lost: $kept"))
    val fixer = headless("article-fixer")
    Vector(
      "**Verify before applying.**",
      "A rejection is valid only with a verbatim quote",
      "**Never fix comprehension by deletion.**",
      "**No WP:SYNTH.**",
      "**Edit, never rewrite.**",
      "**The review ledger.**",
      "**Declining a minor.**",
      "`mcp__histmersion__check_edits`",
      "Every MAJOR finding must end up in `applied` or `rejected`",
      "**Coverage reasons.**",
      "A rejection names the `citekey`",
      "evidence: [[citekey]] @offset"
    ).foreach(kept => assert(fixer.contains(kept), s"the fixer lost: $kept"))

  test("the review roles read narrowly: findings over whole records, passages for quotes, no whole tables"):
    reviewers.foreach { name =>
      val prompt = headless(name)
      Vector(
        "**Read narrowly**",
        "`section: \"findings\"`",
        "`mcp__histmersion__passages`",
        "`WHERE citekey IN (…)`",
        "never a whole table"
      ).foreach(kept => assert(prompt.contains(kept), s"$name lost: $kept"))
      assert(!prompt.contains("(`section: \"all\"`"), s"$name still sends every read to the whole record")
    }
    assert(headless("article-rules-reviewer").contains("(`<cited-sources>`); read it there instead of querying"))
