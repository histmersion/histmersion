package com.histmersion
package server

import domain.kernel.database.Transactor
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite
import sttp.client4.{basicRequest, SyncBackend}
import sttp.model.{Method, Uri}

import scala.concurrent.duration.FiniteDuration

final class ArticleEventLeadsSuite extends FunSuite:
  override val munitTimeout: FiniteDuration = FiniteDuration(3, "min")

  private val creator = """{"kind":"automated","agent":{"kind":"code"}}"""

  private def seed(transactor: Transactor): Unit =
    val inserted = transactor.write {
      Right(
        Vector(
          sql"""INSERT INTO events (id, label, kind, not_before, not_after, historicity, scale, geom, catalogue, names, creator)
                VALUES ('zl_eruption', 'Zl eruption', 'eruption', -1624, -1596, 'attested', 'local',
                        ST_SetSRID(ST_Point(25.4, 36.4), 4326), 'gvp', '{Ash of Zlera}', $creator::jsonb),
                       ('zl_quake', 'Great Zl quake', 'earthquake', -1610, -1600, 'attested', 'local',
                        ST_SetSRID(ST_Point(25.45, 36.4), 4326), 'noaa', '{}', $creator::jsonb),
                       ('zl_small', 'Zl puff', 'eruption', -1610, -1600, 'attested', 'local',
                        ST_SetSRID(ST_Point(25.42, 36.4), 4326), 'gvp', '{}', $creator::jsonb),
                       ('zl_far', 'Zl distant blast', 'eruption', -1610, -1600, 'attested', 'local',
                        ST_SetSRID(ST_Point(140.0, -5.0), 4326), 'gvp', '{}', $creator::jsonb)""".update.written,
          sql"""INSERT INTO event_catalogue (provider, provider_id, event_id, label, kind, vei, magnitude, record) VALUES
                ('gvp', 'zl1', 'zl_eruption', 'Zl eruption', 'eruption', 7, NULL, '{}'::jsonb),
                ('noaa', 'zl2', 'zl_quake', 'Great Zl quake', 'earthquake', NULL, 7.5, '{}'::jsonb),
                ('gvp', 'zl3', 'zl_small', 'Zl puff', 'eruption', 2, NULL, '{}'::jsonb),
                ('gvp', 'zl4', 'zl_far', 'Zl distant blast', 'eruption', 7, NULL, '{}'::jsonb)""".update.written
        ).sum
      )
    }
    assertEquals(inserted, Right(8))

  private def withServer(use: ((Method, String, String) => (Int, String)) -> Unit): Unit =
    TestDatabase.scratch("article_event_leads") { settings =>
      TestDatabase.opened(settings, Instance.Holder("article-event-leads")) { (database: Database) =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database.transactor)
        val events = EventComponents.postgres(
          database.transactor,
          TestComposition.clock,
          LibraryEventSources.postgres(database.transactor)
        )(TestComposition.bundledEvents)
        LibraryOracleServer.served(database, LibraryOracleServer.Places.InMemory, events = Some(events)) {
          (client: SyncBackend, port: Int) =>
            use((method, path, body) =>
              val answer = basicRequest
                .method(method, Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .body(body)
                .send(client)
              (answer.code.code, answer.body.merge)
            )
        }
      }
    }

  private def leads(coverage: String): Vector[(String, Long)] =
    val json = readFromString[Json](coverage)
    json.asObject
      .flatMap(_("eventLeads"))
      .flatMap(_.asArray)
      .getOrElse(fail(s"no eventLeads in $coverage"))
      .map { lead =>
        val fields = lead.asObject.getOrElse(fail("a lead is no object"))
        (
          fields("eventId").flatMap(_.asString).getOrElse(fail("no eventId")),
          fields("findingsNear").flatMap(_.asNumber).flatMap(_.toLong).getOrElse(fail("no findingsNear"))
        )
      }

  private val source =
    """{"title":"Ash on Zlera","tags":["zl-tag"],"edges":[],"findings":[""" +
      """{"claim":"ash fell on the town","lon":25.5,"lat":36.4,"periodStart":-1610,"periodEnd":-1600},""" +
      """{"claim":"the harbour silted","lon":25.6,"lat":36.5,"periodStart":-1605,"periodEnd":-1600},""" +
      """{"claim":"an undated layer","lon":25.5,"lat":36.4}]}"""

  private def article(body: String): String =
    s"""{"title":"Zlera ash","kind":"concept","body":"$body","filter":{"tags":["zl-tag"],"from":-1700,"to":-1500}}"""

  test("an article's coverage leads to the large catalogue events near its sources' findings that its body leaves out"):
    withServer { send =>
      val (putSource, sourceAnswer) = send(Method.PUT, "/api/sources/zlsrc2001_ash", source)
      assertEquals(putSource, 200, sourceAnswer)
      val (putArticle, articleAnswer) =
        send(Method.PUT, "/api/articles/zl_ash", article("Ash fell on the town [[zlsrc2001_ash]]."))
      assertEquals(putArticle, 200, articleAnswer)
      val (read, coverage) = send(Method.GET, "/api/articles/zl_ash/coverage", "")
      assertEquals(read, 200, coverage)
      assertEquals(leads(coverage), Vector("zl_eruption" -> 2L, "zl_quake" -> 2L))
      assert(coverage.contains("VEI 7"), coverage)
      val (got, shown) = send(Method.GET, "/api/articles/zl_ash", "")
      assertEquals(got, 200, shown)
      val nested = readFromString[Json](shown).asObject.flatMap(_("coverage")).getOrElse(fail(s"no coverage in $shown"))
      assertEquals(leads(writeToString(nested)), leads(coverage))
      val later = """{"filter":{"tags":["zl-tag"],"from":-1000,"to":-900}}"""
      val (patched, patchAnswer) = send(Method.PATCH, "/api/articles/zl_ash", later)
      assertEquals(patched, 200, patchAnswer)
      assertEquals(leads(send(Method.GET, "/api/articles/zl_ash/coverage", "")._2), Vector.empty)
    }

  test("an event the article's body names, by label or another name, is no lead"):
    withServer { send =>
      assertEquals(send(Method.PUT, "/api/sources/zlsrc2001_ash", source)._1, 200)
      val named = article("The GREAT ZL QUAKE shook the town [[zlsrc2001_ash]], and the ash of zlera fell.")
      assertEquals(send(Method.PUT, "/api/articles/zl_ash", named)._1, 200)
      val (read, coverage) = send(Method.GET, "/api/articles/zl_ash/coverage", "")
      assertEquals(read, 200, coverage)
      assertEquals(leads(coverage), Vector.empty)
      val unnamed = article("The town shook [[zlsrc2001_ash]], and the ash of zlera fell.")
      assertEquals(send(Method.PUT, "/api/articles/zl_ash", unnamed)._1, 200)
      assertEquals(leads(send(Method.GET, "/api/articles/zl_ash/coverage", "")._2), Vector("zl_quake" -> 2L))
    }
