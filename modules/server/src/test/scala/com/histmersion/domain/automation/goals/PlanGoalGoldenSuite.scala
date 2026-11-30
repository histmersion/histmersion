package com.histmersion
package domain.automation.goals

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Paths}
import com.histmersion.domain.CheckpointGolden.Golden
import com.histmersion.domain.PlanAnswer.{PlannedGoal, PlannedWork, Proposed, ProposedWork}
import com.histmersion.domain.automation.Goal
import com.histmersion.domain.library.Doi
import com.histmersion.util.json.RawJson.*

/** The plan-goal run's stored `propose` step: the checked plan a replay reads back, every field and optional value
  * among them.
  */
class PlanGoalGoldenSuite extends munit.FunSuite:

  private val all: List[Golden[?]] = List(
    Golden(
      "plan-proposed.ndjson",
      List(
        Proposed(
          Proposed.Rationale("Splits the tin question by region and reads the two surveys."),
          List(
            PlannedGoal(
              Goal.Slug("tin-anatolia"),
              PlannedGoal.Title("Tin in Anatolia"),
              Some(PlannedGoal.Notes("Where the Kestel mine stands in the debate.")),
              List(PlannedGoal.Tags("tin"), PlannedGoal.Tags("anatolia"))
            ),
            PlannedGoal(Goal.Slug("tin-afghanistan"), PlannedGoal.Title("Tin from Afghanistan"), None, Nil)
          ),
          List(Proposed.Queries("bronze age tin trade"), Proposed.Queries("kestel tin mine")),
          List(
            ProposedWork(Doi("10.1000/tin.1"), PlannedWork.Rationale("The isotope survey of Aegean tin.")),
            ProposedWork(Doi("10.1000/tin.2"), PlannedWork.Rationale(""))
          ),
          List(Proposed.Dropped("sub-goal 'bronze-age' is already a goal"))
        ),
        Proposed(Proposed.Rationale(""), Nil, Nil, Nil, Nil)
      )
    )
  )

  private val update = sys.env.get("HISTMERSION_UPDATE_GOLDEN").contains("1")

  private def file(name: String) =
    Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .map(_.resolve("modules/server/src/test/resources"))
      .find(Files.isDirectory(_))
      .get
      .resolve(s"golden/checkpoints/$name")

  private def encoded[A](g: Golden[A]): List[String] = g.values.map(_.asJson(using g.encoder).noSpaces)

  private def check[A](g: Golden[A]): Unit =
    val path = file(g.file)
    if update then
      Files.createDirectories(path.getParent)
      Files.write(path, encoded(g).mkString("", "\n", "\n").getBytes(UTF_8))
    val stored = Files.readAllLines(path, UTF_8).toArray(Array.empty[String]).toList.filter(_.nonEmpty)
    assert(stored.nonEmpty)
    stored.foreach { line =>
      val again =
        decode(line)(using g.decoder).fold(e => fail(s"${g.file}: $e\n$line"), _.asJson(using g.encoder).noSpaces)
      assertEquals(again, line)
    }
    assertEquals(encoded(g), stored)

  all.foreach(g =>
    test(s"${g.file}: stored lines decode and re-encode byte for byte, the samples encode to them")(check(g))
  )
