package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.LibraryState
import domain.library.sources.{ArticleMentions, Body, Deletion, MediaReferrer, Rename, Source, SourceService}
import domain.media.MediaState
import domain.media.assets.{Asset, AssetService, IdentityService, Name}
import domain.media.links.{AssetLink, AssetLinkService, LinkAliases}
import util.database.SharedState
import util.identity.Ids
import util.nonempty.NonEmptyVector

import java.time.{Clock, Duration}
import java.util.Random
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

class InMemoryAssetLinkServiceSuite extends AssetLinkServiceContract:
  protected def withWorld[A](use: AssetLinkServiceContract.World => A): A =
    probed(Vector.empty, use)

  private def probed[A](extra: Vector[Source.Referrer.Held], use: AssetLinkServiceContract.World => A): A =
    val state = SharedState(LibraryState.empty)
    val refusing = AtomicBoolean(false)
    val library = Source.Media()
    val site = AssetService.Site(
      Clock.offset(TestLibraryDefaults.clock, Duration.ofHours(1)),
      Ids(TestLibraryDefaults.clock, Random(71)),
      TestLibraryDefaults.origin
    )
    val memory = new AssetService.Memory[LibraryState]:
      def media(state: LibraryState): MediaState = library.media(state)
      def updated(state: LibraryState, media: MediaState): LibraryState = library.updated(state, media)
      def current(state: LibraryState, source: Asset.Source): Either[Problems, Asset.Source] =
        library.current(state, source)
      def touched(state: LibraryState, source: Asset.Source, at: Asset.Time): Either[Problems, LibraryState] =
        if refusing.get() then Left(NonEmptyVector.one(Asset.Problem.MissingSource(source)))
        else library.touched(state, source, at)
    val aliases = Source.LinkAliases(
      LinkAliases.Known[LibraryState](
        Map.empty,
        Map(
          AssetLink.Target(AssetLink.Kind.Place, AssetLinkServiceContract.oldPlace) -> AssetLink.Target(
            AssetLink.Kind.Place,
            AssetLinkServiceContract.place
          )
        )
      )
    )
    use(
      AssetLinkServiceContract.World(
        sources = SourceService.InMemory(
          state,
          SourceService.Site(
            clock = TestLibraryDefaults.clock,
            passages = TestLibraryDefaults.passages,
            fullText = Body.Length(60000),
            chunk = Body.Length(4000),
            mentions = ArticleMentions.none,
            ids = Ids(TestLibraryDefaults.clock, Random(67)),
            origin = TestLibraryDefaults.origin
          ),
          Source.Referrer.Holding(
            Vector(MediaReferrer.InMemory(state, TestLibraryDefaults.clock)) ++
              extra ++ Vector(AssetLinkServiceContract.Refusing(refusing))
          )
        ),
        assets = AssetService.InMemory(state, memory, site),
        links = AssetLinkService.InMemory(state, memory, aliases, site),
        identities = IdentityService.InMemory(state, library),
        refusing = refusing
      )
    )

  test("a link created during rename follows its atomic commit and survives a refused rename"):
    Vector(false, true).foreach { refused =>
      val inserting = InMemoryAssetLinkServiceSuite.Inserting()
      probed(
        Vector(inserting),
        world =>
          given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
          given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
          val by = AssetLinkServiceContract.creator
          val key = AssetServiceContract.key
          val to = Citekey("interleaved2001_tell")
          val _ = world.sources.put(key, AssetServiceContract.written, by).fold(p => fail(p.toString), identity)
          val _ = world.assets
            .addFigures(
              AssetLinkServiceContract.source,
              Vector(AssetServiceContract.figure(Name("a.png"), 1)),
              by
            )
            .fold(p => fail(p.toString), identity)
          inserting.arm(world.links, by)
          world.refusing.set(refused)
          val renamed = world.sources.rename(citekey = key, to = to, creator = by)
          assertEquals(renamed.isLeft, refused)
          val made = inserting.inserted
            .getOrElse(fail("the referrer did not create its link"))
            .fold(
              p => fail(p.toString),
              identity
            )
          val stored = world.links.list(AssetLink.Query.all).fold(p => fail(p.toString), identity)
          assertEquals(stored.map(_.prepared.uid), Vector(made.prepared.uid))
          assertEquals(
            stored.map(_.prepared.input.source),
            Vector(Asset.Source.lift.carried(if refused then key else to))
          )
      )
    }

object InMemoryAssetLinkServiceSuite:
  final private class Inserting extends Source.Referrer.Held:
    private val ready = AtomicReference[Option[Inserting.Ready]](None)
    private val result = AtomicReference[Option[Either[Problems, AssetLink]]](None)
    def arm(links: AssetLinkService, creator: Creator): Unit =
      ready.set(Some(Inserting.Ready(links, creator)))
    def inserted: Option[Either[Problems, AssetLink]] = result.get()
    def saved: Source.Referrer.Saved = Inserting.Unchanged
    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] =
      ready.get().foreach { current =>
        given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
        result.set(
          Some(
            current.links.create(AssetLinkServiceContract.input(AssetLink.Kind.Place), current.creator)
          )
        )
      }
      Right(Source.Referrer.Renamed.none)
    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] = Right(Deletion.Report.none)
    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] = Right(())
    def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
      Source.Referrer.unrecorded

  private object Inserting:
    final case class Ready(links: AssetLinkService, creator: Creator)
    object Unchanged extends Source.Referrer.Saved:
      def restore(): Unit = ()
