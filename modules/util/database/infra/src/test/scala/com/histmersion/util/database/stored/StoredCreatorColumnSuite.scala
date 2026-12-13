package com.histmersion
package util.database.stored

import domain.kernel.creator.Creator
import util.database.{Instance, TestDatabase}
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import munit.FunSuite

final class StoredCreatorColumnSuite extends FunSuite:
  test("the database creator representation omits null fields and keeps every recorded fact"):
    val creators = Vector[Creator](
      Creator.Unknown(None),
      Creator.Unknown(Some(Creator.Job("412"))),
      Creator.Manual(Creator.Part.Unrecorded),
      Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)),
      Creator.Unattributed(Creator.Surface.Rest),
      Creator.Automated(
        plugin = Creator.Part.Known(Creator.Plugin("engine")),
        workflow = Creator.Part.Unrecorded,
        agent = Creator.Part.Known(Creator.Agent.RunModels(None)),
        surface = Creator.Part.Unrecorded
      )
    )
    TestDatabase.scratch("stored_creator_column") { settings =>
      TestDatabase.opened(settings, Instance.Holder("stored-creator-column")) { database =>
        creators.foreach { creator =>
          val documents = database.transactor
            .read(
              sql"SELECT ${StoredCreator.column(creator)}::text".query[String].rows
            )
            .fold(problems => fail(problems.toString), identity)
          assertEquals(documents.size, 1)
          documents.foreach { document =>
            assert(!document.contains(": null"), document)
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
