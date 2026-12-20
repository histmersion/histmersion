package com.histmersion
package util.database.stored

import domain.kernel.creator.Creator
import util.database.{Instance, TestDatabase}
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

final class StoredCreatorColumnSuite extends FunSuite:
  test("the database creator omits absent outer fields and retains the complete nested agent"):
    val creators = Vector[Creator](
      Creator.Unknown(None),
      Creator.Unknown(Some(Creator.Job("412"))),
      Creator.Manual(Creator.Part.Unrecorded),
      Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)),
      Creator.Unattributed(Creator.Surface.Rest),
      Creator.Automated(
        plugin = Creator.Part.Known(Creator.Plugin("engine")),
        workflow = Creator.Part.Known(Creator.Workflow("managers")),
        agent = Creator.Part.Known(Creator.Agent.Code),
        surface = Creator.Part.Known(Creator.Surface.Internal)
      ),
      Creator.Automated(
        plugin = Creator.Part.Known(Creator.Plugin("engine")),
        workflow = Creator.Part.Unrecorded,
        agent = Creator.Part.Known(Creator.Agent.RunModels(None)),
        surface = Creator.Part.Unrecorded
      )
    )
    TestDatabase.scratch("stored_creator_column", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, Instance.Holder("stored-creator-column")) { database =>
        creators.foreach { creator =>
          val documents = database.transactor
            .read(
              sql"SELECT ${StoredCreator.column(creator)}::text".query[String].rows
            )
            .fold(problems => fail(problems.toString), identity)
          assertEquals(documents.size, 1)
          documents.foreach { document =>
            val fields = readFromString[Json](document).asObject.getOrElse(fail("no stored creator object"))
            assert(
              fields.fields.forall { (_, value) =>
                value match
                  case Json.Null => false
                  case _         => true
              },
              document
            )
            fields("agent").foreach { value =>
              val agent = value.asObject.getOrElse(fail("no stored agent object"))
              assertEquals(agent.keys.toSet, Set("kind", "definition", "provider", "model"))
              assertEquals(agent("definition"), Some(Json.Null))
              assertEquals(agent("provider"), Some(Json.Null))
              assertEquals(agent("model"), Some(Json.Null))
            }
            assertEquals(StoredCreator.read(document), Some(creator))
          }
        }
        val compact = database.transactor
          .read(
            sql"SELECT ${StoredCreator.column(Creator.Unattributed(Creator.Surface.Rest))}::text".query[String].rows
          )
          .fold(problems => fail(problems.toString), identity)
        assertEquals(compact, Vector("""{"kind": "unattributed", "surface": "rest"}"""))
      }
    }
