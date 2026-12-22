package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}
import domain.kernel.problem.Problems
import util.database.SharedState
import util.runtime.Live
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

final class CanonicalSourceSuite extends FunSuite:
  private def offered: Vector[ToolName] = AgentDefinition.bundled.flatMap(_.tools).distinct
  private def roles: Vector[AgentRole] = AgentRole.values.toVector
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)
  private def bundled: Files = value(Files.bundled(Location.Install, getClass.getClassLoader, CanonicalFiles.bundle))
  private def probe: Key = Key("probe.md")
  private def definition(canonical: Canonical): Definition =
    canonical.definitions.find(_.name == AgentDefinition.Probe.name).getOrElse(fail("probe definition"))

  test("a partial override is reread from physical storage while absent files retain their bundled definitions"):
    value(Files.temporary(Location.AgentHomes) {
      val files = summon[Files]
      val source = CanonicalFiles.reader(
        Live.fixed(Canonical.Directory.lift.carried(files.path(Key.Root))),
        offered,
        roles
      )
      val initial = value(source.read)
      val original = value(bundled.read(probe)).text
      val _ = value(files.write(probe, Content.utf8(original + "\nFirst local instructions.\n")))
      val first = value(source.read)
      assert(definition(first).body.text.contains("First local instructions."))
      assertEquals(
        first.definitions.filterNot(_.name == AgentDefinition.Probe.name),
        initial.definitions.filterNot(_.name == AgentDefinition.Probe.name)
      )
      val _ = value(files.write(probe, Content.utf8(original + "\nReplacement local instructions.\n")))
      val changed = value(source.read)
      assert(definition(changed).body.text.contains("Replacement local instructions."))
      assert(!definition(changed).body.text.contains("First local instructions."))
      assert(changed.fingerprint != first.fingerprint)
      val _ = value(files.delete(probe))
      assertEquals(value(source.read), initial)
    })

  test("a malformed present override refuses instead of falling back to the bundle"):
    value(Files.temporary(Location.AgentHomes) {
      val files = summon[Files]
      val _ = value(files.write(probe, Content.utf8("No definition header.\n")))
      val source = value(
        CanonicalFiles.source(
          Live.fixed(Canonical.Directory.lift.carried(files.path(Key.Root))),
          offered,
          roles
        )
      )
      assert(source.read.isLeft)
      val _ = value(files.write(probe, value(bundled.read(probe))))
      assert(source.read.isRight)
    })

  test("hot directory changes select current overrides and a missing directory keeps bundled prompts"):
    value(Files.temporary(Location.AgentHomes) {
      val files = summon[Files]
      val selected = SharedState(Canonical.Directory(""))
      val current = new Live[Canonical.Directory]:
        def current: Canonical.Directory = selected.get()
      val source = value(CanonicalFiles.source(current, offered, roles))
      val initial = value(source.read)
      val absent = Canonical.Directory.lift.carried(files.path(Key("absent")))
      val home = Canonical.Directory.lift.carried(files.path(Key.Root))
      val _ = selected.updateAndGet(_ => absent)
      assertEquals(value(source.read), initial)
      val _ = value(files.write(probe, Content.utf8(value(bundled.read(probe)).text + "\nHot local instructions.\n")))
      val _ = selected.updateAndGet(_ => home)
      assert(definition(value(source.read)).body.text.contains("Hot local instructions."))
      val _ = selected.updateAndGet(_ => Canonical.Directory(""))
      assertEquals(value(source.read), initial)
    })

  test("an explicit bundled source is a stable snapshot"):
    val source = value(CanonicalFiles.bundledSource(offered, roles))
    assertEquals(value(source.read), value(CanonicalFiles.bundled(offered, roles)))
