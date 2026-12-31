package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.media.assets.{Asset, DisplayedPicture, MediaRole}
import domain.media.imports.{
  CollectionImport,
  ImportCheck,
  ImportTarget,
  LicencePolicy,
  MediaImporter,
  MediaRecord,
  MediaStore
}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class CollectionImportSuite extends FunSuite:
  import CollectionImport.*
  import MediaStoreContract.{first, part, picture, provider, second}

  private val credit = Attribution.Credit.from("Museum").getOrElse(fail("credit"))
  private val rights = Attribution.cc0(None, credit, Licence.Url("https://creativecommons.org/publicdomain/zero/1.0/"))
  private val record = MediaRecord(
    picture.key,
    MediaRecord.Title("Picture"),
    picture.page,
    image = None,
    thumbnail = None,
    original = None,
    Right(rights),
    Vector.empty,
    None,
    Vector.empty,
    None
  )
  private val context = Context(Map.empty, Map.empty, Map.empty)
  private val importer =
    MediaImporter(MediaImporter.Rule.Own, LicencePolicy.of(Licence.AllowList("cc0")), MediaImporter.Limit(3), None)
  private val image = Statement(
    MediaImporter.Use(first, record, MediaRole.Image, None),
    Some(DisplayedPicture.Property("P18")),
    Some(DisplayedPicture.Item("Q1")),
    DisplayedPicture.Rank(2)
  )
  private val map =
    image.modify(_.use.role).setTo(MediaRole.Map).modify(_.property).setTo(Some(DisplayedPicture.Property("P242")))
  private val found =
    Found(Vector(image, map), Vector(MediaStore.Check(first, Some(ImportCheck.Qid("Q1")))), Vector.empty)

  private def admitted[A](use: MediaStoreContract.Fixture => Granted.MediaWrite ?=> A): A =
    InMemoryMediaStoreSuite.fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      use(world)
    }

  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  final private class Feed(answer: Found, completed: Map[Asset.Key, MediaRecord]) extends Collection:
    private val downloaded: AtomicReference[Vector[Asset.Key]] = AtomicReference(Vector.empty)
    private val completedKeys: AtomicReference[Vector[Asset.Key]] = AtomicReference(Vector.empty)
    def downloads: Vector[Asset.Key] = downloaded.get()
    def completions: Vector[Asset.Key] = completedKeys.get()
    def search(targets: Vector[ImportTarget]): Either[Problems, Found] = Right(answer)
    def complete(records: Vector[MediaRecord]): Either[Problems, Completed] =
      val _ = completedKeys.updateAndGet(_ ++ records.map(_.key))
      Right(Completed(completed, Vector.empty))
    def download(record: MediaRecord): Either[Problems, Downloaded] =
      val _ = downloaded.updateAndGet(_ :+ record.key)
      Right(Downloaded(picture.figure, None))

  test("dry runs search and judge without completion, downloads or writes"):
    admitted { world =>
      val feed = Feed(found, Map(record.key -> record))
      val report = loaded(
        CollectionImport(importer, feed, world.store, provider = provider, checkProvider = provider)
          .run(Vector.empty, context, DryRun.Preview, ImportTarget.Refresh.Reuse, Creator.unrecorded)
      )
      assertEquals(report.plan.kept.map(_.use.role), Vector(MediaRole.Image, MediaRole.Map))
      assertEquals(report.written, None)
      assertEquals(feed.downloads, Vector.empty)
      assertEquals(feed.completions, Vector.empty)
      assertEquals(world.imports.checks(provider), Right(Vector.empty))
    }

  test("an Own picture with multiple roles downloads once and preserves each statement once"):
    admitted { world =>
      val feed = Feed(found, Map(record.key -> record))
      val work = CollectionImport(importer, feed, world.store, provider = provider, checkProvider = provider)
      val report = loaded(work.run(Vector.empty, context, DryRun.Apply, ImportTarget.Refresh.Reuse, Creator.unrecorded))
      assertEquals(report.written.map(_.saved.size), Some(1))
      assertEquals(report.written.map(_.linked.size), Some(2))
      val links = loaded(world.displays.displayed(first, None))
      assertEquals(links.map(_.role).toSet, Set(MediaRole.Image, MediaRole.Map))
      assertEquals(links.map(_.rank), Vector.fill(2)(DisplayedPicture.Rank(2)))
      assertEquals(
        links.flatMap(_.property).toSet,
        Set(DisplayedPicture.Property("P18"), DisplayedPicture.Property("P242"))
      )
      assertEquals(feed.downloads, Vector(record.key))
      val _ = loaded(work.run(Vector.empty, context, DryRun.Apply, ImportTarget.Refresh.Reuse, Creator.unrecorded))
      assertEquals(feed.downloads, Vector(record.key))
      assertEquals(feed.completions, Vector(record.key))
      assertEquals(
        loaded(world.imports.checks(provider)).map(_.found),
        Vector(ImportCheck.Count.of(Vector(record.key)))
      )
    }

  test("completed rights are rejudged before download and refusal records an empty answered checkpoint"):
    admitted { world =>
      val completed = record.modify(_.withheld).setTo(Some(MediaRecord.Withheld("human remains")))
      val feed = Feed(found, Map(record.key -> completed))
      val report = loaded(
        CollectionImport(importer, feed, world.store, provider = provider, checkProvider = provider)
          .run(Vector.empty, context, DryRun.Apply, ImportTarget.Refresh.Reuse, Creator.unrecorded)
      )
      assertEquals(feed.downloads, Vector.empty)
      assertEquals(report.failed.size, 2)
      assertEquals(world.store.known(provider, Vector(record.key)), Right(Map.empty))
      assertEquals(loaded(world.imports.checks(provider)).map(_.found), Vector(ImportCheck.Count.of(Vector.empty)))
    }

  test("a revoked stored picture remains available for review with its previous rights"):
    admitted { world =>
      val saved = loaded(world.store.commit(part, Creator.unrecorded)).saved.head.asset
      val withheld = found
        .modify(_.statements)
        .using(_.map(_.modify(_.use.record.withheld).setTo(Some(MediaRecord.Withheld("withdrawn")))))
      val feed = Feed(withheld, Map.empty)
      val report = loaded(
        CollectionImport(importer, feed, world.store, provider = provider, checkProvider = provider)
          .run(Vector.empty, context, DryRun.Apply, ImportTarget.Refresh.Refresh, Creator.unrecorded)
      )
      assertEquals(report.revoked.size, 1)
      assertEquals(loaded(world.store.known(provider, Vector(record.key)))(record.key).rights, saved.rights)
      assertEquals(feed.downloads, Vector.empty)
      assertEquals(loaded(world.displays.displayed(second, None)).size, 1)
    }

  test("a completion changing its key is rejected and unanswered targets remain eligible"):
    admitted { world =>
      val changed = record.modify(_.key).setTo(Asset.Key("changed"))
      val unanswered = found.modify(_.answered).setTo(Vector.empty)
      val feed = Feed(unanswered, Map(record.key -> changed))
      val report = loaded(
        CollectionImport(importer, feed, world.store, provider = provider, checkProvider = provider)
          .run(Vector.empty, context, DryRun.Apply, ImportTarget.Refresh.Reuse, Creator.unrecorded)
      )
      assert(report.failed.forall {
        case Failure.Rejected(key, MediaImporter.Rejection.ChangedKey(previous)) =>
          key == record.key && previous == record.key
        case Failure.Operation(_, _) | Failure.Collection(_, _) | Failure.Rejected(_, _) | Failure.Uncompleted(_) =>
          false
      })
      assertEquals(feed.downloads, Vector.empty)
      assertEquals(world.imports.checks(provider), Right(Vector.empty))
    }
