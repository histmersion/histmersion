package com.histmersion
package domain.automation.stored

import domain.automation.managers.Manager
import domain.automation.subjects.{Approval, Proposal}
import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.nio.charset.StandardCharsets

final class StoredManagerShapesSuite extends FunSuite:
  private def lines(name: String): Vector[String] =
    val stream = Option(getClass.getResourceAsStream(s"/stored-shapes/$name.jsonl")).getOrElse(fail(name))
    try String(stream.readAllBytes(), StandardCharsets.UTF_8).linesIterator.filter(_.nonEmpty).toVector
    finally stream.close()

  private def pairs(name: String): Vector[(String, String)] =
    val full = lines(name)
    val dropped = lines(s"$name-dropnulls")
    assertEquals(full.size, dropped.size, name)
    assert(full.nonEmpty, name)
    full.zip(dropped)

  private def read[A](found: Either[Problems, A], line: String): A =
    found.fold(p => fail(s"${p.toString}: $line"), identity)

  private val configs = (Schema.Table("agent_managers"), Schema.Column("config"))

  private def unreadable(table: Schema.Table, column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table, column))

  test("every stored manager config decodes, its null-dropped twin reads the same, and it re-encodes canonically"):
    pairs("agent-managers-config").foreach { (full, dropped) =>
      val config = read(ConfigDocument.read(full, configs(0), configs(1)), full)
      assertEquals(read(ConfigDocument.read(dropped, configs(0), configs(1)), dropped), config)
      assertEquals(ConfigDocument.written(config), dropped)
      assertEquals(read(ConfigDocument.read(ConfigDocument.written(config), configs(0), configs(1)), full), config)
    }

  test("every stored item hold decodes, its null-dropped twin reads the same, and it re-encodes canonically"):
    pairs("manager-items-hold").foreach { (full, dropped) =>
      val hold = read(HoldDocument.read(full), full)
      assertEquals(read(HoldDocument.read(dropped), dropped), hold)
      assertEquals(HoldDocument.written(hold), dropped)
    }

  test("every stored hint effect decodes, its null-dropped twin reads the same, and it re-encodes stably"):
    pairs("manager-hints-effect").foreach { (full, dropped) =>
      val effect = read(HintEffectDocument.read(full), full)
      assertEquals(read(HintEffectDocument.read(dropped), dropped), effect)
      val written = HintEffectDocument.written(effect)
      assertEquals(read(HintEffectDocument.read(written), written), effect)
      assertEquals(HintEffectDocument.written(read(HintEffectDocument.read(written), written)), written)
    }

  test("every stored item state is one object whose null members are dropped canonically, keys kept in order"):
    pairs("manager-items-state").foreach { (full, dropped) =>
      val state = read(ItemStateDocument.read(full), full)
      assertEquals(read(ItemStateDocument.read(dropped), dropped), state)
      assertEquals(ItemStateDocument.written(state), dropped)
      assertEquals(read(ItemStateDocument.read(ItemStateDocument.written(state)), full), state)
    }

  test("every key of a stored item state is claimed by exactly one item kind's codec"):
    val claims = Map(
      "review" -> Set(
        Manager.Item.StateKey("history"),
        Manager.Item.StateKey("before"),
        Manager.Item.StateKey("reopened"),
        Manager.Item.StateKey("pairsBefore"),
        Manager.Item.StateKey("filterHits")
      ),
      "compile" -> Set(Manager.Item.StateKey("spec")),
      "watch" -> Set(Manager.Item.StateKey("oa"))
    )
    lines("manager-items-state").foreach { line =>
      val keys = read(ItemStateDocument.keys(read(ItemStateDocument.read(line), line)), line)
      assert(keys.nonEmpty, line)
      keys.foreach(key => assertEquals(claims.count((_, claimed) => claimed.contains(key)), 1, s"$key in $line"))
    }
    val extra = read(ItemStateDocument.read("""{"history":[],"surprise":1}"""), "surprise")
    assertEquals(
      read(ItemStateDocument.keys(extra), "surprise").filterNot(key => claims.values.exists(_.contains(key))),
      Vector(Manager.Item.StateKey("surprise"))
    )

  test("every stored hint-effect approval proposal decodes through the approvals' codec"):
    lines("approvals-proposal-hint").foreach { line =>
      assert(
        AdditionalProposal.read(Approval.Kind("hint-effect"), line).exists {
          case Proposal.Hint(_)                                                  => true
          case Proposal.Filter(_) | Proposal.Articles(_) | Proposal.Published(_) => false
        },
        line
      )
    }

  test("a malformed stored value is a named stored-data problem, never a default"):
    Vector("""{"maxRuns":"x"}""", """{"surprise":1}""", "[]", "", "null").foreach { document =>
      assertEquals(ConfigDocument.read(document, configs(0), configs(1)), Left(unreadable(configs(0), configs(1))))
    }
    Vector("""{"until":1}""", """{"focus":"x","extra":true}""", "[]").foreach { document =>
      assertEquals(HoldDocument.read(document), Left(unreadable(Schema.Table("manager_items"), Schema.Column("hold"))))
    }
    Vector("""{"targets":[]}""", """{"action":"x","config":{"maxRuns":true}}""").foreach { document =>
      assertEquals(
        HintEffectDocument.read(document),
        Left(unreadable(Schema.Table("manager_hints"), Schema.Column("effect")))
      )
    }
    Vector("[]", "\"x\"", "1", "{", "").foreach { document =>
      assertEquals(
        ItemStateDocument.read(document),
        Left(unreadable(Schema.Table("manager_items"), Schema.Column("state")))
      )
    }

  test("the empty config and the empty state are written as empty objects"):
    assertEquals(ConfigDocument.written(Manager.Config.empty), "{}")
    assertEquals(ItemStateDocument.written(Manager.Item.State.empty), "{}")
