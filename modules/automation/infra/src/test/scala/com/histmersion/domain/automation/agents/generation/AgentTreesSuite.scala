package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, AgentTool, ToolName}
import kernel.Newtype
import util.storage.{Content, Files, Key, Location, Root}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class AgentTreesSuite extends FunSuite:
  import AgentTreesSuite.*

  test(
    "agent-trees.txt: on master's inputs only the manifests naming the plugin author and the hashes listing them differ"
  ):
    val written = generatedLines(canonical(masterDevelopmentSkill))
    assertEquals(written.size, answer.size)
    val changed = written.zip(answer).collect { case (next, frozen) if next != frozen => label(frozen) }
    assertEquals(changed, authorManifests :+ "manifest.json")
    assertEquals(written.zip(answer).map((next, _) => label(next)), answer.map(label))

  test("agent-trees.txt: next's histmersion-dev skill changes only the definitions hash and the files it reaches"):
    val written = generatedLines(canonical(checkoutSkill))
    assertEquals(written.size, answer.size)
    val changed = written.zip(answer).collect { case (next, frozen) if next != frozen => label(frozen) }
    assertEquals(changed, movedToolchain)

  test("the bundled definitions read as the checkout's, and generate the same tree"):
    val bundled = CanonicalFiles
      .bundled(offered, AgentRole.values.toVector)
      .fold(problems => fail(problems.toString), identity)
    val checkout = canonical(None)
    assertEquals(bundled.definitions, checkout.definitions)
    assertEquals(bundled.skills, checkout.skills)
    assertEquals(bundled.fragments.sortBy(_.name.text), checkout.fragments.sortBy(_.name.text))
    assertEquals(bundled.fingerprint, checkout.fingerprint)
    assertEquals(
      generated(bundled, AgentRuntime.generated),
      generated(checkout, AgentRuntime.generated)
    )

  test("the configured plugin author names the plugin manifests' author and the marketplace's owner"):
    val tree = generated(canonical(checkoutSkill), AgentRuntime.generated)
    val manifests = tree.files.filter(file => authorManifests.contains(file.path.text))
    assertEquals(manifests.map(_.path.text).sorted, authorManifests)
    manifests.foreach(file => assert(file.text.written.contains("\"name\": \"Histmersion\""), file.path.text))

  test("each definition's tools.histmersion and model-role equal its typed AgentDefinition"):
    val written = canonical(checkoutSkill).definitions
    assertEquals(
      written.map(definition => (definition.name, definition.role, definition.tools)),
      AgentDefinition.bundled.map(definition => (definition.name, definition.role, definition.tools))
    )

  test("a second generation writes nothing and removes nothing"):
    val tree = generated(canonical(checkoutSkill), AgentRuntime.generated)
    val (first, second) = Files
      .temporary(Location.AgentHomes) { out ?=>
        (TreeWriter.write(out, tree, clock), TreeWriter.write(out, tree, clock))
      }
      .fold(problems => fail(problems.toString), identity)
    assertEquals(first.map(_.written), Right(AgentTree.Count.of(tree.files.size)))
    assertEquals(
      second.map(result => (result.written, result.removed)),
      Right((AgentTree.Count.of(0), AgentTree.Count.of(0)))
    )

  test("a file the generator stopped producing is removed; files it never wrote and other runtimes stay"):
    val full = generated(canonical(checkoutSkill), AgentRuntime.generated)
    val dropped = AgentTree.Path.of("codex/home/probe.config.toml")
    val smaller = AgentTree(full.definitions, Vector(AgentRuntime.Codex), full.files.filterNot(_.path == dropped))
    val outcome = Files
      .temporary(Location.AgentHomes) { out ?=>
        for
          _ <- TreeWriter.write(out, full, clock)
          _ <- out.write(Key("codex/home/auth.json"), Content.utf8("{}"))
          pruned <- TreeWriter.write(out, smaller, clock)
        yield (
          pruned.removed,
          out.exists(Key("codex/home/probe.config.toml")),
          out.exists(Key("codex/home/auth.json")),
          out.exists(Key("opencode/config/agents/probe.md")),
          out.exists(Key("claude-code/login"))
        )
      }
      .fold(problems => fail(problems.toString), identity)
    assertEquals(outcome, Right((AgentTree.Count.of(1), false, true, true, true)))

  test("plugin/ and the marketplace are the repository tree generated from agents/ and skills/, file for file"):
    val tree = RuntimeTrees
      .repository(canonical(None), settings, canonical(None).known(offered).toSet)
      .fold(problems => fail(problems.toString), identity)
    val produced = tree.files.map(file => file.path.text -> file.text.written)
    val stale = produced.collect {
      case (path, text) if checkedIn(path) != Some(text) => path
    }
    assertEquals(stale, Vector.empty)
    val listed =
      Vector(Key("plugin/agents"), Key("plugin/skills")).flatMap(walked).map(key => Entry.lift.carried(key).text)
    assertEquals(
      listed.filterNot(produced.map(_._1).toSet),
      Vector.empty,
      "files in plugin/ the generator does not write"
    )

  test("a path outside the tree is refused before anything is written"):
    val escaping = Vector("../escape.md", "/etc/escape.md", "codex/../../escape.md").map(path =>
      AgentTree.File(AgentTree.Path.of(path), AgentTree.Text.of("x"))
    )
    val tree = AgentTree(
      Canonical.Hash.of(""),
      Vector(AgentRuntime.Codex),
      escaping :+ AgentTree.File(AgentTree.Path.of("ok.md"), AgentTree.Text.of("x"))
    )
    val outcome = Files
      .temporary(Location.AgentHomes) { out ?=>
        (TreeWriter.write(out, tree, clock).left.map(_.toVector), out.exists(Key("ok.md")))
      }
      .fold(problems => fail(problems.toString), identity)
    assertEquals(outcome, (Left(escaping.map(file => AgentTree.Refused.Unconfined(file.path))), false))

object AgentTreesSuite:
  type Entry = Entry.T
  object Entry extends Newtype[String, Pure]:
    extension (entry: Entry) def text: String = unwrap(entry)
    def of(text: String): Entry = carry(text)

  private def checkedIn(path: String): Option[String] =
    Key.lift.parsed(Entry.of(path)).toOption.flatMap(key => repository.read(key).toOption).map(_.text)

  private def walked(directory: Key): Vector[Key] =
    repository
      .list(directory)
      .toOption
      .toVector
      .flatten
      .flatMap(child => if repository.plain(child) then Vector(child) else walked(child))

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-18T00:00:00Z"), ZoneOffset.UTC)

  private def repository: Files = Files
    .existing(Location.Scratch, Root("../../.."))
    .fold(problems => throw IllegalStateException(problems.toString), identity)

  private def offered: Vector[ToolName] = Vector(
    summon[AgentTool.Named[AgentTool.GetSource]].name,
    summon[AgentTool.Named[AgentTool.Passages]].name,
    summon[AgentTool.Named[AgentTool.Search]].name,
    summon[AgentTool.Named[AgentTool.Facets]].name,
    summon[AgentTool.Named[AgentTool.Neighbors]].name,
    summon[AgentTool.Named[AgentTool.Query]].name,
    summon[AgentTool.Named[AgentTool.GetArticle]].name,
    summon[AgentTool.Named[AgentTool.Followups]].name,
    summon[AgentTool.Named[AgentTool.CheckEdits]].name,
    summon[AgentTool.Named[AgentTool.ArticleCoverage]].name
  )

  private def read(key: Key): String =
    repository.read(key).fold(problems => throw IllegalStateException(problems.toString), _.text)

  private def checkoutSkill: Option[Skill] = None

  private def masterDevelopmentSkill: Option[Skill] =
    DefinitionFormat
      .skill(
        Skill.Name("histmersion-dev"),
        DefinitionFormat.Markdown
          .of(read(Key("modules/server/src/test/resources/oracle/m9/inputs/histmersion-dev-SKILL.md")))
      )
      .toOption

  private def canonical(replaced: Option[Skill]): Canonical =
    val read = CanonicalFiles
      .read(repository, offered, AgentRole.values.toVector)
      .fold(problems => throw IllegalStateException(problems.toString), identity)
    Canonical(
      read.definitions,
      read.fragments,
      read.skills.map(skill => replaced.filter(_.name == skill.name).getOrElse(skill))
    )

  private def settings: AgentGeneration =
    AgentGeneration.served(
      AgentGeneration
        .Served(publicUrl = AgentGeneration.Url("http://localhost:8000"), agentMcp = AgentGeneration.Url("")),
      claudeMod = AgentGeneration.Mod.On,
      interactiveMod = AgentGeneration.Mod.Off,
      codexToolOutputTokens = AgentGeneration.Tokens(6000),
      codexBase = AgentGeneration.CodexBase.Lean,
      homepage = AgentGeneration.Url("https://github.com/histmersion/histmersion"),
      author = AgentGeneration.Author("Histmersion"),
      opencodeSchema = AgentGeneration.Url("https://opencode.ai/config.json")
    )

  private def generated(canonical: Canonical, runtimes: Vector[AgentRuntime]): AgentTree =
    RuntimeTrees
      .generated(canonical, settings, runtimes, canonical.known(offered).toSet)
      .fold(problems => throw IllegalStateException(problems.toString), identity)

  private def answer: Vector[String] =
    read(Key("modules/server/src/test/resources/oracle/m9/frozen/automation/agent-trees.txt")).linesIterator.toVector

  private def label(line: String): String = line.takeWhile(_ != '\t')

  private def authorManifests: Vector[String] =
    Vector(
      "claude-code/.claude-plugin/marketplace.json",
      "claude-code/headless/.claude-plugin/plugin.json",
      "claude-code/histmersion/.claude-plugin/plugin.json"
    )

  private def movedToolchain: Vector[String] =
    Vector(
      "definitions",
      "claude-code/.claude-plugin/marketplace.json",
      "claude-code/headless/.claude-plugin/plugin.json"
    ) ++
      Vector(
        "claude-code/headless/skills/histmersion-dev/SKILL.md",
        "claude-code/histmersion/.claude-plugin/plugin.json",
        "claude-code/histmersion/skills/histmersion-dev/SKILL.md",
        "codex/home/skills/histmersion-dev/SKILL.md",
        "codex/plugin/.codex-plugin/plugin.json",
        "codex/plugin/skills/histmersion-dev/SKILL.md",
        "manifest.json",
        "opencode/config/skills/histmersion-dev/SKILL.md",
        "opencode/interactive/skills/histmersion-dev/SKILL.md"
      )

  private def sha256(text: String): String = Canonical.Hash.of(text).text

  private def walked(out: Files^, directory: Key): Vector[(String, String)] =
    out.list(directory).toOption.toVector.flatten.flatMap { key =>
      val relative = Entry.lift.carried(key).text
      if out.plain(key) then
        val content = out.read(key).fold(problems => throw IllegalStateException(problems.toString), identity)
        if relative == "manifest.json" then
          val text = content.text.replaceAll("\"generatedAt\" *: *\"[^\"]*\"", "\"generatedAt\": \"TS\"")
          Vector(relative -> s"$relative\t${text.length}\t${sha256(text)}")
        else Vector(relative -> s"$relative\t${content.size}\t${sha256(content.text)}")
      else (relative -> s"$relative/") +: walked(out, key)
    }

  private def generatedLines(canonical: Canonical): Vector[String] =
    val tree = generated(canonical, AgentRuntime.generated)
    val known = canonical.known(offered).map(_.text).mkString(",")
    Files
      .temporary(Location.AgentHomes) { out ?=>
        val result =
          TreeWriter.write(out, tree, clock).fold(problems => throw IllegalStateException(problems.toString), identity)
        Vector(
          s"definitions\t${result.definitions.text}",
          s"answer\truntimes=${result.runtimes.map(_.name).mkString(",")} files=${result.files.number} " +
            s"written=${result.written.number} removed=${result.removed.number}",
          s"known tools\t$known"
        ) ++ walked(out, Key.Root).sortBy(_._1).map(_._2)
      }
      .fold(problems => throw IllegalStateException(problems.toString), identity)
