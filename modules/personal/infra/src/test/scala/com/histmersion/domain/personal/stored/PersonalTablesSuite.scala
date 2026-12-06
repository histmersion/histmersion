package com.histmersion.domain.personal.stored

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.personal.{Bookmark, Note, Personal, ReadMark, Target}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{Instance, Sql, TestDatabase}
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.identity.{Origin, Reference}
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class PersonalTablesSuite extends FunSuite:
  private val origin = Id.v7[Origin](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 2L))
  private val kept = Id.v7[Bookmark](Instant.parse("2026-12-04T10:00:01Z"), Id.Random(high = 3L, low = 4L))
  private val pinned = Id.v7[Bookmark](Instant.parse("2026-12-04T10:00:02Z"), Id.Random(high = 5L, low = 6L))
  private val halved = Id.v7[Bookmark](Instant.parse("2026-12-04T10:00:03Z"), Id.Random(high = 7L, low = 8L))
  private val stranger = Id.v7[Bookmark](Instant.parse("2026-12-04T10:00:04Z"), Id.Random(high = 9L, low = 10L))
  private val noted = Id.v7[Note](Instant.parse("2026-12-04T10:00:05Z"), Id.Random(high = 11L, low = 12L))
  private val untidy = Id.v7[Note](Instant.parse("2026-12-04T10:00:07Z"), Id.Random(high = 15L, low = 16L))
  private val marked = Id.v7[ReadMark](Instant.parse("2026-12-04T10:00:06Z"), Id.Random(high = 13L, low = 14L))
  private val at = Personal.Time.of(Clock.fixed(Instant.parse("2026-12-04T10:15:30Z"), ZoneOffset.UTC))
  private val manual = """{"kind": "manual", "surface": "web"}"""
  private val robot = """{"kind": "robot"}"""

  test("every row of the personal tables is read into the model or counted with its reason"):
    TestDatabase.scratch("personaltables") { settings =>
      TestDatabase.opened(settings, Instance.Holder("personal-tables-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val seeded = database.transactor.write(
          Right(
            Vector(
              sql"""INSERT INTO bookmarks (id, target_kind, target_id, target_label, label, origin, created_at, updated_at,
                                           creator)
                    VALUES ($kept, 'source', 'hittite2003', 'Hittite texts', 'read first', $origin, $at, $at,
                            $manual::jsonb)""".update.written,
              sql"""INSERT INTO bookmarks (id, target_kind, lat, lon, zoom, origin, created_at, updated_at, deleted_at,
                                           creator)
                    VALUES ($pinned, 'point', 39.96, 26.24, 7.5, $origin, $at, $at, $at, $manual::jsonb)""".update.written,
              sql"""INSERT INTO bookmarks (id, target_kind, period_start, origin, created_at, updated_at, creator)
                    VALUES ($halved, 'period', -1200, $origin, $at, $at, $manual::jsonb)""".update.written,
              sql"""INSERT INTO bookmarks (id, target_kind, target_id, origin, created_at, updated_at, creator)
                    VALUES ($stranger, 'event', 'e1', $origin, $at, $at, $robot::jsonb)""".update.written,
              sql"""INSERT INTO notes (id, target_kind, target_id, body, origin, created_at, updated_at, creator)
                    VALUES ($noted, 'article', 'troy', 'compare with Korfmann', $origin, $at, $at, $manual::jsonb)""".update.written,
              sql"""INSERT INTO notes (id, target_kind, target_id, body, origin, created_at, updated_at, creator)
                    VALUES ($untidy, 'article', 'troy', 'ends in a blank ', $origin, $at, $at, $manual::jsonb)""".update.written,
              sql"""INSERT INTO read_marks (id, target_kind, target_id, read_at, origin, created_at, updated_at)
                    VALUES ($marked, 'source', 'hittite2003', $at, $origin, $at, $at)""".update.written
            ).sum
          )
        )
        assertEquals(seeded, Right(7))
        val report = database.transactor.read(PersonalTables().check(Sql.FetchSize(2)))
        assertEquals(
          report,
          Right(
            PersonalTables.Report(
              bookmarks = PersonalTables.Count(
                read = 2L,
                removed = 1L,
                malformed = Map(Malformed.HalfPeriod -> 1L, Malformed.UnreadableCreator -> 1L)
              ),
              notes = PersonalTables.Count(read = 1L, removed = 0L, malformed = Map(Malformed.UntidyBody -> 1L)),
              readMarks = PersonalTables.Count(read = 1L, removed = 0L, malformed = Map.empty)
            )
          )
        )
        val read = database.transactor.read(
          (
            sql"${BookmarkRow.selected} WHERE id = $kept".query[BookmarkRow].rows.map(_.map(_.bookmark)),
            sql"${NoteRow.selected} ORDER BY id".query[NoteRow].rows.map(_.map(_.note)),
            sql"${ReadMarkRow.selected}".query[ReadMarkRow].rows.map(_.map(_.readMark))
          )
        )
        val owner = Personal.Owner.Local
        val web = Creator.Manual(Creator.Part.Known(Creator.Surface.Web))
        assertEquals(
          read,
          (
            Right(
              Vector(
                Right(
                  Bookmark(
                    id = kept,
                    owner = owner,
                    target = Target.Item(Reference.Kind.Source, Target.Key("hittite2003"), None),
                    label = Some(Bookmark.Label("read first")),
                    shown = Some(Target.Label("Hittite texts")),
                    creator = web,
                    origin = origin,
                    created = at,
                    updated = at
                  )
                )
              )
            ),
            Right(
              Vector(
                Right(
                  Note(
                    id = noted,
                    owner = owner,
                    target = Target.Item(Reference.Kind.Article, Target.Key("troy"), None),
                    body = Note.Body("compare with Korfmann"),
                    shown = None,
                    creator = web,
                    origin = origin,
                    created = at,
                    updated = at
                  )
                ),
                Left(Malformed.UntidyBody)
              )
            ),
            Right(
              Vector(
                Right(
                  ReadMark(
                    id = marked,
                    owner = owner,
                    item = Target.Item(Reference.Kind.Source, Target.Key("hittite2003"), None),
                    shown = None,
                    read = Some(at),
                    opened = None,
                    origin = origin,
                    created = at,
                    updated = at
                  )
                )
              )
            )
          )
        )
      }
    }
