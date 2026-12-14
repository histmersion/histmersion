package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.media.assets.{
  Asset,
  Bytes,
  DisplayedPicture,
  DisplayService,
  MediaRole,
  Mime,
  Name,
  NewFigure,
  PictureService,
  PictureTarget,
  ProviderAsset,
  Rights,
  TargetFacts
}
import domain.media.imports.{ImportCheck, ImportService, MediaStore}
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class MediaStoreContract extends FunSuite:
  import MediaStoreContract.*

  protected def fixture[A](use: MediaStoreContract.Fixture => A): A

  private def admitted[A](use: MediaStoreContract.Fixture => Granted.MediaWrite ?=> A): A = fixture { world =>
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    use(world)
  }

  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  test("a part publishes one picture, every display link and distinct-key checkpoint counts"):
    admitted { world =>
      val written = loaded(world.store.commit(part, Creator.unrecorded))
      assertEquals(written.saved.map(_.change), Vector(Asset.Saved.Change.Inserted))
      assertEquals(written.linked, Vector.fill(2)(DisplayedPicture.Change.Inserted))
      val known = loaded(world.store.known(provider, Vector(picture.key)))
      assertEquals(known.size, 1)
      assertEquals(loaded(world.displays.links(known(picture.key).uid)).map(_.target).toSet, Set(first, second))
      assertEquals(
        loaded(world.imports.checks(provider)).map(_.found),
        Vector.fill(2)(ImportCheck.Count.of(Vector(picture.key)))
      )
      val again = loaded(world.store.commit(part, Creator.unrecorded))
      assertEquals(again.saved, Vector.empty)
      assertEquals(again.linked, Vector.fill(2)(DisplayedPicture.Change.Updated))
      assertEquals(
        loaded(world.store.known(provider, Vector(picture.key))).map((key, asset) => key -> asset.uid),
        known.map((key, asset) => key -> asset.uid)
      )
    }

  test("a missing display target rolls back the newly saved picture and every checkpoint"):
    admitted { world =>
      val missing = PictureTarget.Place(PictureTarget.Id("missing"))
      val refused = part.modify(_.links).using(_ :+ part.links.head.modify(_.target).setTo(missing))
      assert(world.store.commit(refused, Creator.unrecorded).isLeft)
      assertEquals(world.store.known(provider, Vector(picture.key)), Right(Map.empty))
      assertEquals(world.imports.checks(provider), Right(Vector.empty))
      assertEquals(world.displays.displayed(first, None), Right(Vector.empty))
    }

  test("an owning-service refusal rolls back the whole surrounding shared operation"):
    admitted { world =>
      val refusal = NonEmptyVector.one(Asset.Problem.MissingTarget(first))
      val answer = world.transactions.atomically {
        world.store.commit(part, Creator.unrecorded).flatMap { _ =>
          assertEquals(loaded(world.imports.checks(provider)).size, 2)
          Left(refusal)
        }
      }
      assertEquals(answer, Left(refusal))
      assertEquals(world.store.known(provider, Vector(picture.key)), Right(Map.empty))
      assertEquals(world.imports.checks(provider), Right(Vector.empty))
      assertEquals(world.displays.displayed(first, None), Right(Vector.empty))
    }

  test("refresh uses the expected revision and never changes original bytes or identity"):
    admitted { world =>
      val stored = loaded(world.store.commit(part, Creator.unrecorded)).saved.head.asset
      val rights = Rights.empty.modify(_.credit).setTo(Some(domain.kernel.rights.Attribution.Credit("renewed credit")))
      val refresh = part
        .modify(_.pictures)
        .setTo(Vector(MediaStore.Picture.Refresh(picture.key, stored.uid, stored.revision, rights)))
      val updated = loaded(world.store.commit(refresh, Creator.unrecorded)).saved.head.asset
      assertEquals(updated.uid, stored.uid)
      assertEquals(updated.figure, stored.figure)
      assertEquals(updated.rights, rights)
      assert(updated.revision.isAfter(stored.revision))
      assert(world.store.commit(refresh, Creator.unrecorded).isLeft)
      assertEquals(loaded(world.store.known(provider, Vector(picture.key)))(picture.key).revision, updated.revision)
    }

  test("only answered targets receive a checkpoint and an empty answer records zero"):
    admitted { world =>
      val empty = part
        .modify(_.pictures)
        .setTo(Vector.empty)
        .modify(_.links)
        .setTo(Vector.empty)
        .modify(_.answered)
        .setTo(Vector(MediaStore.Check(first, Some(ImportCheck.Qid("Q1")))))
      val _ = loaded(world.store.commit(empty, Creator.unrecorded))
      val checks = loaded(world.imports.checks(provider))
      assertEquals(checks.map(_.target), Vector(first))
      assertEquals(checks.map(_.found), Vector(ImportCheck.Count.of(Vector.empty)))
      assertEquals(checks.map(_.qid), Vector(Some(ImportCheck.Qid("Q1"))))
    }

object MediaStoreContract:
  final case class Fixture(
      store: MediaStore,
      pictures: PictureService,
      displays: DisplayService,
      imports: ImportService,
      transactions: SharedTransactor
  )

  def provider: Asset.Provider = Asset.Provider("commons")
  def first: PictureTarget = PictureTarget.Place(PictureTarget.Id("zz_first"))
  def second: PictureTarget = PictureTarget.Event(PictureTarget.Id("zz_second"))
  def locations: Map[PictureTarget, TargetFacts.Location] = Map(
    first -> TargetFacts.Location(Asset.Period.open, None),
    second -> TargetFacts.Location(Asset.Period.open, None)
  )
  def picture: ProviderAsset = ProviderAsset(
    provider,
    Asset.Key("picture"),
    NewFigure(
      Name("picture.png"),
      Mime("image/png"),
      Bytes.from(Vector(1, 2, 3)),
      Some(NewFigure.Width(30)),
      Some(NewFigure.Height(20))
    ),
    None,
    Rights.empty,
    Asset.Url("https://example.test/picture"),
    None,
    Some(Asset.Kind.Photo)
  )
  def part: MediaStore.Part = MediaStore.Part(
    provider,
    Vector(MediaStore.Picture.Save(picture, first)),
    Vector(first, second).map(target =>
      MediaStore.Link(picture.key, target, MediaRole.Image, None, None, DisplayedPicture.Rank(0), None)
    ),
    Vector(first, second).map(target => MediaStore.Check(target, None))
  )
