package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Deletion, Rename, Source, SourceService}
import domain.media.assets.{Asset, AssetService, IdentityService, Name}
import domain.media.links.{AssetLink, AssetLinkService}
import kernel.boundary.json.Uuid
import server.views.PictureReferable
import util.identity.{Record, Referable, Reference}
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.concurrent.atomic.AtomicBoolean

import scala.caps.SharedCapability

abstract class AssetLinkServiceContract extends FunSuite:
  import AssetLinkServiceContract.*

  protected def withWorld[A](use: World => A): A

  private def admitted[A](work: World => (Granted.LibraryWrite, Granted.MediaWrite) ?=> A): A = withWorld { world =>
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    val _ = loaded(world.sources.put(Citekey("former2001_tell"), AssetServiceContract.written, creator))
    val _ = loaded(
      world.sources.rename(citekey = Citekey("former2001_tell"), to = AssetServiceContract.key, creator = creator)
    )
    val _ = loaded(
      world.assets.addFigures(
        source,
        Vector(AssetServiceContract.figure(Name("a.png"), 1), AssetServiceContract.figure(Name("b.png"), 2)),
        creator
      )
    )
    work(world)
  }

  private def loaded[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  test("links require a figure, preserve all five target kinds and have a stable numeric order"):
    admitted { world =>
      assertEquals(
        world.links
          .create(input(AssetLink.Kind.Place).modify(_.name).setTo(Name("absent.png")), creator)
          .left
          .map(_.toVector),
        Left(Vector(Asset.Problem.MissingFigure(source, Name("absent.png"))))
      )
      val made = AssetLink.Kind.values.toVector.map(kind => loaded(world.links.create(input(kind), creator)))
      assertEquals(
        made.map(_.number),
        Vector(
          AssetLink.Number(1L),
          AssetLink.Number(2L),
          AssetLink.Number(3L),
          AssetLink.Number(4L),
          AssetLink.Number(5L)
        )
      )
      assertEquals(loaded(world.links.list(AssetLink.Query.all)), made)
      made.foreach { link =>
        assertEquals(link.prepared.provenance.creator, creator)
        assertEquals(link.prepared.provenance.created, Some(link.prepared.provenance.updated))
        assertEquals(
          loaded(
            world.links.list(
              AssetLink.Query(
                None,
                None,
                Some(link.prepared.input.target.kind.word),
                Some(link.prepared.input.target.key)
              )
            )
          ),
          Vector(link)
        )
      }
    }

  test("filters trim blank fields, use the figure name and canonicalize aliases"):
    admitted { world =>
      val made = loaded(world.links.create(input(AssetLink.Kind.Place), creator))
      assertEquals(
        loaded(world.links.list(AssetLink.Query(Some(Asset.Source("  ")), Some(Name(" a.png ")), None, None))),
        Vector(made)
      )
      assertEquals(
        loaded(
          world.links.list(AssetLink.Query(Some(former), None, Some(AssetLink.Kind.Word("place")), Some(oldPlace)))
        ),
        Vector(made)
      )
      assertEquals(
        loaded(world.links.list(AssetLink.Query(Some(Asset.Source("missing2001_x")), None, None, None))),
        Vector.empty
      )
      assertEquals(
        loaded(world.links.list(AssetLink.Query(None, None, Some(AssetLink.Kind.Word("unknown")), None))),
        Vector.empty
      )
      val aliased = input(AssetLink.Kind.Place).modify(_.source).setTo(former).modify(_.target.key).setTo(oldPlace)
      assertEquals(loaded(world.links.create(aliased, Creator.Unknown(None))), made)
      assertEquals(loaded(world.links.list(AssetLink.Query.all)), Vector(made))
    }

  test("identical creates retain identity and provenance; deletion succeeds once and never reuses a number"):
    admitted { world =>
      val made = loaded(world.links.create(input(AssetLink.Kind.Finding), creator))
      assertEquals(loaded(world.links.create(input(AssetLink.Kind.Finding), Creator.Unknown(None))), made)
      assertEquals(loaded(world.links.delete(made.number, creator)), AssetLink.Deleted.Removed)
      assertEquals(loaded(world.links.delete(made.number, creator)), AssetLink.Deleted.Absent)
      val retired: Id[Record] = Id.lift[Record].carried(made.prepared.uid)
      assert(loaded(world.identities.known(Set(retired))).fates.tombstones.contains(retired))
      val after = loaded(world.links.create(input(AssetLink.Kind.Finding), creator))
      assertEquals(after.number, AssetLink.Number(2L))
      assert(after.prepared.uid != made.prepared.uid)
    }

  test("conversion reconciles semantic links atomically and a refusal retains links and figures"):
    admitted { world =>
      val a = loaded(world.links.create(input(AssetLink.Kind.Place), creator))
      val b = loaded(world.links.create(input(AssetLink.Kind.Event).modify(_.name).setTo(Name("b.png")), creator))
      val before = loaded(world.assets.figures(source))
      world.refusing.set(true)
      assert(
        world.assets.replaceFigures(source, Vector(AssetServiceContract.figure(Name("a2.png"), 1)), creator).isLeft
      )
      assertEquals(loaded(world.assets.figures(source)), before)
      assertEquals(loaded(world.links.list(AssetLink.Query.all)), Vector(a, b))
      world.refusing.set(false)
      val _ =
        loaded(world.assets.replaceFigures(source, Vector(AssetServiceContract.figure(Name("a2.png"), 1)), creator))
      val after = loaded(world.links.list(AssetLink.Query.all))
      assertEquals(after.map(_.number), Vector(a.number))
      assertEquals(after.map(_.prepared.input.name), Vector(Name("a2.png")))
      assertEquals(after.map(_.prepared.uid), Vector(a.prepared.uid))
      assertEquals(after.map(_.prepared.provenance.creator), Vector(creator))
      val _ = loaded(world.assets.replaceFigures(source, Vector.empty, creator))
      assertEquals(loaded(world.links.list(AssetLink.Query.all)), Vector.empty)
    }

  test("source and finding referrers rename owned figures and incoming links without changing identity"):
    admitted { world =>
      val owned = loaded(world.links.create(input(AssetLink.Kind.Place), creator))
      val sourceLink = loaded(
        world.links
          .create(input(AssetLink.Kind.Source).modify(_.target.key).setTo(AssetLink.Key.lift.carried(source)), creator)
      )
      val findingLink = loaded(
        world.links
          .create(input(AssetLink.Kind.Finding).modify(_.target.key).setTo(AssetLink.Key("zqfig2001_tell#0")), creator)
      )
      val before = loaded(world.assets.figures(source))
      val done = loaded(
        world.sources.rename(citekey = AssetServiceContract.key, to = Citekey("moved2001_tell"), creator = creator)
      )
      assertEquals(
        done.referred.columns.map(_.table),
        Vector(
          Source.Referrer.Table("asset_links.target_id (finding)"),
          Source.Referrer.Table("asset_links.target_id (source)")
        )
      )
      assertEquals(done.referred.columns.map(_.rows), Vector(Rename.Count(1), Rename.Count(1)))
      val after = loaded(world.links.list(AssetLink.Query(Some(source), None, None, None)))
      assertEquals(after.map(_.number), Vector(owned.number, sourceLink.number, findingLink.number))
      assertEquals(after.map(_.prepared.input.source).distinct, Vector(Asset.Source("moved2001_tell")))
      assertEquals(
        after.map(_.prepared.input.target.key),
        Vector(place, AssetLink.Key("moved2001_tell"), AssetLink.Key("moved2001_tell#0"))
      )
      assertEquals(after.map(_.prepared.uid), Vector(owned, sourceLink, findingLink).map(_.prepared.uid))
      assertEquals(loaded(world.assets.figures(source)).map(_.uid), before.map(_.uid))
      assertEquals(
        loaded(
          world.links.list(
            AssetLink.Query(None, None, Some(AssetLink.Kind.Source.word), Some(AssetLink.Key.lift.carried(former)))
          )
        ).map(_.number),
        Vector(sourceLink.number)
      )
      assertEquals(
        loaded(
          world.links.list(
            AssetLink.Query(None, None, Some(AssetLink.Kind.Finding.word), Some(AssetLink.Key("former2001_tell#0")))
          )
        ).map(_.number),
        Vector(findingLink.number)
      )
    }

  test("source deletion reports owned and incoming links and retains unrelated targets"):
    admitted { world =>
      val other = Asset.Source("other2001_tell")
      val _ = loaded(world.sources.put(Citekey("other2001_tell"), AssetServiceContract.written, creator))
      val _ = loaded(world.assets.addFigures(other, Vector(AssetServiceContract.figure(Name("a.png"), 3)), creator))
      val owned = loaded(world.links.create(input(AssetLink.Kind.Place), creator))
      val incoming = input(AssetLink.Kind.Source)
        .modify(_.source)
        .setTo(other)
        .modify(_.target.key)
        .setTo(AssetLink.Key.lift.carried(source))
      val _ = loaded(world.links.create(incoming, creator))
      val _ = loaded(
        world.links.create(
          incoming.modify(_.target).setTo(AssetLink.Target(AssetLink.Kind.Finding, AssetLink.Key("zqfig2001_tell#0"))),
          creator
        )
      )
      val retained = loaded(
        world.links.create(
          incoming
            .modify(_.target)
            .setTo(AssetLink.Target(AssetLink.Kind.Finding, AssetLink.Key("zqfig2001_tell_extra#0"))),
          creator
        )
      )
      val before = loaded(world.links.list(AssetLink.Query.all))
      val plan =
        loaded(world.sources.delete(citekey = AssetServiceContract.key, mode = Deletion.Mode.DryRun, creator = creator))
      assertEquals(
        plan.report.counts
          .filter(count =>
            Set(Deletion.Part.Assets, Deletion.Part.AssetLinks, Deletion.Part.AssetLinksTo).contains(count.part)
          )
          .map(_.part),
        Vector(Deletion.Part.Assets, Deletion.Part.AssetLinks, Deletion.Part.AssetLinksTo)
      )
      assertEquals(loaded(world.links.list(AssetLink.Query.all)), before)
      val _ =
        loaded(world.sources.delete(citekey = AssetServiceContract.key, mode = Deletion.Mode.Apply, creator = creator))
      assertEquals(loaded(world.links.list(AssetLink.Query.all)), Vector(retained))
      assertEquals(loaded(world.assets.figures(other)).size, 1)
      assert(world.assets.show(loaded(world.assets.figures(other)).head.uid).isRight)
      assert(!loaded(world.links.list(AssetLink.Query.all)).exists(_.number == owned.number))
    }

  test("a later referrer refusal rolls back renamed and deleted media alongside the source"):
    admitted { world =>
      val _ = loaded(
        world.links
          .create(input(AssetLink.Kind.Source).modify(_.target.key).setTo(AssetLink.Key.lift.carried(source)), creator)
      )
      val before = loaded(world.links.list(AssetLink.Query.all))
      val figures = loaded(world.assets.figures(source))
      val stored = loaded(world.sources.get(AssetServiceContract.key))
      world.refusing.set(true)
      assert(
        world.sources
          .rename(citekey = AssetServiceContract.key, to = Citekey("refused2001_tell"), creator = creator)
          .isLeft
      )
      assertEquals(loaded(world.links.list(AssetLink.Query.all)), before)
      assertEquals(loaded(world.assets.figures(source)), figures)
      assertEquals(loaded(world.sources.get(AssetServiceContract.key)), stored)
      assert(
        world.sources.delete(citekey = AssetServiceContract.key, mode = Deletion.Mode.Apply, creator = creator).isLeft
      )
      assertEquals(loaded(world.links.list(AssetLink.Query.all)), before)
      assertEquals(loaded(world.assets.figures(source)), figures)
      assertEquals(loaded(world.sources.get(AssetServiceContract.key)), stored)
    }

  test("competing identical creates publish one identity and competing deletes remove it once"):
    admitted { world =>
      val race = Race(world.links, world.sources, summon[Granted.MediaWrite], summon[Granted.LibraryWrite])
      val asked = input(AssetLink.Kind.Place)
      val by = creator
      val made = Scope
        .supervisedWith(race) {
          val first = Scope.fork(race.links.create(asked, by)(using race.media))
          val second = Scope.fork(race.links.create(asked, by)(using race.media))
          Vector(first.join(), second.join())
        }
        .map(loaded)
      assertEquals(made.map(_.number).distinct, Vector(AssetLink.Number(1L)))
      assertEquals(made.map(_.prepared.uid).distinct.size, 1)
      val number = made.head.number
      val deleted = Scope
        .supervisedWith(race) {
          val first = Scope.fork(race.links.delete(number, by)(using race.media))
          val second = Scope.fork(race.links.delete(number, by)(using race.media))
          Vector(first.join(), second.join())
        }
        .map(loaded)
      assertEquals(deleted.count(_ == AssetLink.Deleted.Removed), 1)
      assertEquals(deleted.count(_ == AssetLink.Deleted.Absent), 1)
      assertEquals(loaded(world.links.list(AssetLink.Query.all)), Vector.empty)
    }

  test("a create racing a source rename follows the source's stable identity"):
    admitted { world =>
      val race = Race(world.links, world.sources, summon[Granted.MediaWrite], summon[Granted.LibraryWrite])
      val asked = input(AssetLink.Kind.Place)
      val from = AssetServiceContract.key
      val to = Citekey("race2001_tell")
      val by = creator
      val (created, renamed) = Scope.supervisedWith(race) {
        val created = Scope.fork(race.links.create(asked, by)(using race.media))
        val renamed = Scope.fork(race.sources.rename(citekey = from, to = to, creator = by)(using race.library))
        (created.join(), renamed.join())
      }
      val made = loaded(created)
      val _ = loaded(renamed)
      val stored = loaded(world.links.list(AssetLink.Query.all))
      assertEquals(stored.map(_.number), Vector(made.number))
      assertEquals(stored.map(_.prepared.uid), Vector(made.prepared.uid))
      assertEquals(stored.map(_.prepared.input.source), Vector(Asset.Source("race2001_tell")))
    }

  test("picture bookmarks retain identity and caption through a figure rename and report a removed picture"):
    admitted { world =>
      val original = loaded(world.assets.detail(source, Name("a.png")))
      val referable = PictureReferable(world.identities)
      val key = Reference.Key.lift.carried(Uuid.written(original.uid))
      val reference = loaded(referable.resolve(Reference.Kind.Picture, key)).getOrElse(fail("no picture identity"))
      assertEquals(loaded(referable.describe(Set(reference)))(reference).title, None)
      val _ = loaded(
        world.assets
          .patch(source, Name("a.png"), AssetServiceContract.patch(original, start = None, end = None), creator)
      )
      val _ = loaded(
        world.assets.replaceFigures(source, Vector(AssetServiceContract.figure(Name("renamed.png"), 1)), creator)
      )
      val renamed = loaded(referable.describe(Set(reference)))(reference)
      assertEquals(renamed.key, key)
      assertEquals(renamed.state, Referable.State.Live)
      assertEquals(renamed.title, Some(Reference.Label("A plan")))
      assertEquals(loaded(world.assets.detail(source, Name("renamed.png"))).uid, original.uid)
      val _ = loaded(world.assets.replaceFigures(source, Vector.empty, creator))
      val removed = loaded(referable.describe(Set(reference)))(reference)
      assertEquals(removed.title, None)
      removed.state match
        case Referable.State.Deleted(_)                                                        => ()
        case Referable.State.Live | Referable.State.Renamed(_) | Referable.State.MergedInto(_) =>
          fail("a removed picture has no removal state")
      assertEquals(loaded(referable.resolve(Reference.Kind.Picture, key)), None)
    }

  test("a refused source deletion retains picture identities and a successful cascade records their removal"):
    admitted { world =>
      val figures = loaded(world.assets.figures(source))
      val asked = figures.map(asset => Id.lift[Record].carried(asset.uid)).toSet
      val before = loaded(world.identities.known(asked))
      world.refusing.set(true)
      assert(
        world.sources.delete(citekey = AssetServiceContract.key, mode = Deletion.Mode.Apply, creator = creator).isLeft
      )
      assertEquals(loaded(world.identities.known(asked)), before)
      world.refusing.set(false)
      val _ =
        loaded(world.sources.delete(citekey = AssetServiceContract.key, mode = Deletion.Mode.Apply, creator = creator))
      val after = loaded(world.identities.known(asked))
      assertEquals(after.pictures, Vector.empty)
      assertEquals(after.fates.tombstones.keySet, asked)
    }

object AssetLinkServiceContract:
  final class Race(
      val links: AssetLinkService,
      val sources: SourceService,
      val media: Granted.MediaWrite,
      val library: Granted.LibraryWrite
  ) extends SharedCapability
  final class Refusing(flag: AtomicBoolean) extends Source.Referrer.Held:
    def saved: Source.Referrer.Saved = Unchanged()
    private def checked(source: Asset.Source): Either[Problems, Unit] =
      Either.cond(!flag.get(), (), NonEmptyVector.one(Asset.Problem.MissingSource(source)))
    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] =
      checked(Asset.Source.lift.carried(rename.from)).map(_ => Source.Referrer.Renamed.none)
    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] = Right(Deletion.Report.none)
    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] = checked(
      Asset.Source.lift.carried(source.citekey)
    )
    def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
      Source.Referrer.unrecorded

  final private class Unchanged extends Source.Referrer.Saved:
    def restore(): Unit = ()
  final case class World(
      sources: SourceService,
      assets: AssetService,
      links: AssetLinkService,
      identities: IdentityService,
      refusing: AtomicBoolean
  )

  def source: Asset.Source = AssetServiceContract.source
  def former: Asset.Source = Asset.Source("former2001_tell")
  def oldPlace: AssetLink.Key = AssetLink.Key("former_place")
  def place: AssetLink.Key = AssetLink.Key("missing_place")
  def creator: Creator = AssetServiceContract.creator
  def input(kind: AssetLink.Kind): AssetLink.Input = AssetLink.Input(
    source = source,
    name = Name("a.png"),
    relation = AssetLink.Relation.Depicts,
    target = AssetLink.Target(kind, place),
    region = Some(AssetLink.Region("0,0,1,1")),
    notes = Some(AssetLink.Notes("Synthetic link"))
  )
