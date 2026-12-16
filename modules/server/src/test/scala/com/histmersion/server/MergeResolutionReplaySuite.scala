package com.histmersion
package server

import api.data.exchange.Merge
import config.settings.Layers
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{MergeControllers, PostgresSessionRepository, Session, YamlResolution}
import util.data.maintenance.Permit
import util.database.{Instance, SharedMemory, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

final class MergeResolutionReplaySuite extends FunSuite:
  private enum Twin:
    case Memory, Postgres
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def fixture(twin: Twin)(work: Session.Service => Unit): Unit =
    val permit = Permit()
    twin match
      case Twin.Memory =>
        val memory = SharedMemory()
        work(Session.Service.InMemory(memory.cell(Map.empty), TestComposition.clock, permit))
      case Twin.Postgres =>
        TestDatabase.scratch("merge-resolution-replay") { settings =>
          TestDatabase.opened(settings, Instance.Holder("merge-resolution-replay")) { database =>
            val _ = accepted(database.migrate())
            work(Session.Service(database.transactor, PostgresSessionRepository(), TestComposition.clock, permit))
          }
        }

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: the frozen session and resolution-file answers execute through the public boundary"):
      fixture(twin) { sessions =>
        val layers = Layers
          .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
          .fold(error => fail(error.toString), identity)
        val defaults = TestComposition.bundles(layers.resolved, TestComposition.backups)
        val controllers = MergeControllers(
          defaults.service,
          defaults.planning.service,
          sessions,
          YamlResolution(),
          defaults.planning.settings,
          ServerAnswers()
        )
        val requests = DataReplay.requests("DataOracleSuite")
        val digest = readFromString[Merge.Plan.Request](String(requests(14).input.toArray, UTF_8)).bundle
        val input = DataOracle.json(String(requests(15).input.toArray, UTF_8))
        val selection = readFromString[Merge.Resolution](
          writeToString(Json.obj("resolve" -> DataOracle.field(input, "resolve"), "policy" -> Json.obj()))
        )
        val saved = accepted(
          controllers.put(digest, Merge.Session.Change(None, selection))(using Granted.SettingsWrite(Principal.Local))
        )
        assertEquals(accepted(controllers.session(digest)(using Granted.SettingsRead(Principal.Local))), saved)
        val normal = OracleAnswer(
          Map(
            digest.toString -> "BUNDLE-WHOLE",
            "S-c75221f7" -> "S-issue:zzalpha2001_storm",
            "A-8cf0a777" -> "A-issue:zz_storm"
          )
        )
        val expectedSession = DataOracle.json(String(DataReplay.expected(requests(15)).body.toArray, UTF_8))
        val complete =
          DomainPlanOracle.optionals(actual = DataOracle.json(writeToString(saved)), expected = expectedSession)
        val sessionBlock = "# the session\n" + normal.of(200, writeToString(complete)).drop(4) + "\n"
        assertEquals(
          DataOracle.replaySection(answer = "data/merge.txt", heading = "# the session", actual = sessionBlock),
          Right(sessionBlock)
        )

        val document = String(requests(17).input.toArray, UTF_8)
        val text = readFromString[Merge.Resolution.Text](writeToString(Json.fromString(document)))
        val parsed = accepted(controllers.parse(text)(using Granted.SettingsRead(Principal.Local)))
        val expected = DataOracle.json(String(DataReplay.expected(requests(17)).body.toArray, UTF_8))
        val readback = DomainPlanOracle.optionals(actual = DataOracle.json(writeToString(parsed)), expected = expected)
        val resolutionBlock = "# the resolution file and how it reads back\n" +
          normal.tool(document).replaceAll("— plan [0-9a-f]{8}", "— plan PLAN") + "\n" + normal.tool(
            writeToString(readback)
          ) + "\n"
        assertEquals(
          DataOracle.replaySection(
            answer = "data/merge.txt",
            heading = "# the resolution file and how it reads back",
            actual = resolutionBlock
          ),
          Right(resolutionBlock)
        )
      }
  }
