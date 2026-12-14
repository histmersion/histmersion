package com.histmersion
package domain.library.sources

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.{Period, Year}
import domain.library.{Citekey, LibraryState}
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.media.MediaState
import domain.media.assets.{Asset, AssetService}
import domain.media.links.{AssetLink, LinkAliases as SemanticAliases}
import kernel.Newtype
import util.data.maintenance.Maintenance
import util.identity.{Origin, Readable as Unreads, Record, Referable as References, Reference}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant, LocalDate, ZoneOffset}
import java.time.temporal.ChronoUnit
import java.util.Locale

import scala.annotation.tailrec

final case class Source(
    citekey: Citekey,
    uid: Id[Record],
    title: Source.Title,
    authors: Vector[Source.Author],
    doi: Option[Source.Doi],
    year: Option[Year],
    venue: Option[Source.Venue],
    status: Source.Status,
    topics: Vector[Source.Topic],
    regions: Vector[Source.Region],
    tags: Vector[Source.Tag],
    period: Option[Period],
    citedBy: Option[Source.Count],
    influential: Option[Source.Count],
    summary: Option[Source.Summary],
    notes: Option[Source.Notes],
    provenance: Option[Source.Provenance],
    calibre: Option[Source.CalibreId],
    sha256: Option[Source.Sha256],
    licence: Option[Source.Licence],
    added: Source.Added,
    updated: Source.Time,
    creator: Creator,
    origin: Id[Origin]
)

object Source:
  type Title = Title.T
  object Title extends Newtype[String, Pure]:
    extension (title: Title) private[sources] def plain: String = unwrap(title)

  type Author = Author.T
  object Author extends Newtype[String, Pure]

  type Isbn = Isbn.T
  object Isbn extends Newtype[String, Pure]:
    def codepoint: Ordering[Isbn] = Ordering.fromLessThan { (left, right) =>
      val a = unwrap(left).codePoints().iterator()
      val b = unwrap(right).codePoints().iterator()
      var result = 0
      while result == 0 && a.hasNext && b.hasNext do result = Integer.compare(a.nextInt(), b.nextInt())
      if result != 0 then result < 0 else !a.hasNext && b.hasNext
    }

    def isbn13(isbn: Isbn): Option[Isbn] =
      val digits = unwrap(isbn).filter(c => c.isDigit || c == 'X' || c == 'x').toUpperCase(Locale.ROOT)
      if digits.length == 13 && digits.forall(_.isDigit) then
        val checksum = digits.zipWithIndex.map((c, i) => c.asDigit * (if i % 2 == 0 then 1 else 3)).sum
        Option.when(checksum % 10 == 0)(carry(digits))
      else if digits.length == 10 && digits.dropRight(1).forall(_.isDigit) then
        val checksum = digits.zipWithIndex.map((c, i) => (if c == 'X' then 10 else c.asDigit) * (10 - i)).sum
        Option.when(checksum % 11 == 0) {
          val prefix = "978" + digits.dropRight(1)
          val weighted = prefix.zipWithIndex.map((c, i) => c.asDigit * (if i % 2 == 0 then 1 else 3)).sum
          carry(prefix + ((10 - weighted % 10) % 10).toString)
        }
      else None

  type Doi = Doi.T
  object Doi extends Newtype[String, Pure]:
    type Resolver = Resolver.T
    object Resolver extends Newtype[String, Pure]

    extension (doi: Doi)
      def present: Option[Doi] = Option.when(unwrap(doi).trim.nonEmpty)(doi)
      def lowered: Doi = carry(unwrap(doi).trim.toLowerCase(Locale.ROOT))
      def normalized: Option[Doi] =
        val key = unwrap(doi).trim.toLowerCase(Locale.ROOT).replaceFirst("^(https?://(dx\\.)?doi\\.org/|doi:\\s*)", "")
        Option.when(key.nonEmpty)(carry(key))

  type Venue = Venue.T
  object Venue extends Newtype[String, Pure]:
    extension (venue: Venue) def present: Option[Venue] = Option.when(unwrap(venue).trim.nonEmpty)(venue)

  type Topic = Topic.T
  object Topic extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]:
    extension (summary: Summary) def present: Option[Summary] = Option.when(unwrap(summary).trim.nonEmpty)(summary)

  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]:
    extension (notes: Notes)
      def trimmed: Option[Notes] = Some(unwrap(notes).trim).filter(_.nonEmpty).map(carry)

      private[library] def linking(name: Notes): Boolean =
        val text = unwrap(notes)
        text.contains(s"[[${unwrap(name)}]]") || text.contains(s"[[${unwrap(name)}|")

  type Provenance = Provenance.T
  object Provenance extends Newtype[String, Pure]

  type CalibreId = CalibreId.T
  object CalibreId extends Newtype[String, Pure]:
    extension (calibre: CalibreId)
      def numeric: Option[CalibreId] =
        Some(unwrap(calibre).trim).filter(text => text.nonEmpty && text.forall(_.isDigit)).map(carry)

  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]

  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]:
    def named(licence: Licence): Option[Licence] = Some(unwrap(licence).trim).filter(_.nonEmpty).map(carry)

  type Added = Added.T
  object Added extends Newtype[LocalDate, Pure]:
    def of(clock: Clock): Added = carry(LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC))

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def of(clock: Clock): Time = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))
    private[sources] def advanced(stored: Time, offered: Time): Time =
      carry(
        if unwrap(offered).isAfter(unwrap(stored)) then unwrap(offered) else unwrap(stored).plus(1L, ChronoUnit.MICROS)
      )

  enum Status derives CanEqual:
    case Foundational, Current, Contested, Superseded, Debunked, Retracted, Unassessed

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(citekey: Citekey)
    case Renamed(former: Citekey, current: Citekey)

    def outcome: Outcome = this match
      case Missing(_)    => Outcome.NotFound
      case Renamed(_, _) => Outcome.Conflict

  final case class Alias(former: Citekey, current: Citekey)

  final case class Link(name: Citekey, citekey: Citekey, rank: Link.Rank)

  object Link:
    enum Rank derives CanEqual:
      case Exact, Former, Prefix

    def canonical(links: Vector[Link]): Map[Citekey, Citekey] = chosen(links.filterNot(_.rank == Rank.Prefix))

    def chosen(links: Vector[Link]): Map[Citekey, Citekey] =
      links
        .groupBy(_.name)
        .flatMap { (name: Citekey, found: Vector[Link]) =>
          found.map(_.rank.ordinal).minOption.flatMap { best =>
            found.filter(_.rank.ordinal == best).map(_.citekey).distinct match
              case Vector(one) => Some(name -> one)
              case _           => None
          }
        }

  enum Licensed derives CanEqual:
    case Recorded(licence: Licence)
    case Kept(licence: Licence)

  object Licensed:
    def of(source: Source, offered: Licence): Licensed =
      source.licence.flatMap(Licence.named).fold(Recorded(offered))(Kept(_))

  final case class Read(citekeys: Set[Citekey], uids: Set[Id[Record]])

  final case class Known(sources: Vector[Source], renamed: Map[Citekey, Citekey])

  final class Readable(sources: SourceService) extends Unreads:
    def kinds: Set[Reference.Kind] = Set(Reference.Kind.Source)

    def unread(
        kind: Reference.Kind,
        read: Set[Reference],
        page: Paging
    ): Either[Problems, Paging.Paged[Unreads.Unread]] =
      val marked = Read(
        citekeys = read.flatMap(reference => Citekey.lift.parsed(reference.key).toOption),
        uids = read.flatMap(_.uid)
      )
      sources.unread(marked, page).map(paged => Paging.Paged(paged.items.map(Readable.unread), paged.total))

  object Readable:
    def unread(source: Source): Unreads.Unread =
      Unreads.Unread(
        reference = Referable.reference(source),
        title = Reference.Label.lift.carried(source.title),
        authors = source.authors.map(Unreads.Author.lift.carried(_)),
        year = source.year,
        status = Some(status(source.status)),
        period = source.period
      )

    def status(status: Status): Unreads.Status = status match
      case Status.Foundational => Unreads.Status("foundational")
      case Status.Current      => Unreads.Status("current")
      case Status.Contested    => Unreads.Status("contested")
      case Status.Superseded   => Unreads.Status("superseded")
      case Status.Debunked     => Unreads.Status("debunked")
      case Status.Retracted    => Unreads.Status("retracted")
      case Status.Unassessed   => Unreads.Status("unassessed")

  final class Referable(sources: SourceService) extends References.Owner:
    def kind: Reference.Kind = Reference.Kind.Source

    def known(keys: Set[Reference.Key], uids: Set[Id[Record]]): Either[Problems, References.Known] =
      sources
        .known(keys.flatMap(key => Citekey.lift.parsed(key).toOption), uids)
        .map(found =>
          References.Known(
            live = found.sources
              .map(source =>
                Referable.key(source.citekey) -> References.Kept(
                  uid = Some(source.uid),
                  title = Reference.Label.lift.carried(source.title)
                )
              )
              .toMap,
            aliases = found.renamed.map((former, current) => Referable.key(former) -> Referable.key(current))
          )
        )

  object Referable:
    def key(citekey: Citekey): Reference.Key = Reference.Key.lift.carried(citekey)

    def reference(source: Source): Reference = Reference(Reference.Kind.Source, key(source.citekey), Some(source.uid))

  final class LinkAliases(lower: SemanticAliases.Memory[LibraryState]) extends SemanticAliases.Memory[LibraryState]:
    def source(state: LibraryState, source: Asset.Source): Either[Problems, Asset.Source] =
      val current = Citekey.lift.parsed(source).toOption.flatMap(state.renamed.get)
      Right(current.fold(source)(Asset.Source.lift.carried(_)))

    def target(state: LibraryState, target: AssetLink.Target): Either[Problems, AssetLink.Target] = target.kind match
      case AssetLink.Kind.Source =>
        source(state, Asset.Source.lift.carried(target.key)).map(key =>
          target.modify(_.key).setTo(AssetLink.Key.lift.carried(key))
        )
      case AssetLink.Kind.Finding =>
        val finding: Finding.Id = Finding.Id.lift.carried(target.key)
        val current = Finding.Id
          .source(finding)
          .flatMap(key => state.renamed.get(key).flatMap(to => finding.renamed(from = key, to = to)))
        Right(current.fold(target)(key => target.modify(_.key).setTo(AssetLink.Key.lift.carried(key))))
      case AssetLink.Kind.Place | AssetLink.Kind.Event | AssetLink.Kind.Article => lower.target(state, target)

  final class Media extends AssetService.Memory[LibraryState]:
    def media(state: LibraryState): MediaState = state.media

    def updated(state: LibraryState, media: MediaState): LibraryState = state.modify(_.media).setTo(media)

    def current(state: LibraryState, source: Asset.Source): Either[Problems, Asset.Source] =
      Citekey.lift
        .parsed(source)
        .left
        .map(_ => NonEmptyVector.one(Asset.Problem.MissingSource(source)))
        .flatMap(key => located(state, source, key))

    override def admitted(state: LibraryState, source: Asset.Source): Either[Problems, Asset.Source] =
      Citekey.lift
        .parsed(source)
        .left
        .map(_ => NonEmptyVector.one(Asset.Problem.InvalidSource(source)))
        .flatMap(key => located(state, source, key))

    private def located(state: LibraryState, source: Asset.Source, key: Citekey): Either[Problems, Asset.Source] =
      val current = state.renamed.getOrElse(key, key)
      state.sources
        .get(current)
        .toRight(NonEmptyVector.one(Asset.Problem.MissingSource(source)))
        .map(stored => Asset.Source.lift.carried(stored.citekey))

    def touched(state: LibraryState, source: Asset.Source, at: Asset.Time): Either[Problems, LibraryState] =
      for
        key <- Citekey.lift.parsed(source).left.map(_ => NonEmptyVector.one(Asset.Problem.MissingSource(source)))
        stored <- state.sources.get(key).toRight(NonEmptyVector.one(Asset.Problem.MissingSource(source)))
      yield state
        .modify(_.sources)
        .using(
          _.updated(
            key,
            stored.modify(_.updated).setTo(Time.advanced(stored = stored.updated, offered = Time.lift.carried(at)))
          )
        )

  trait Repository:
    def guarded(using ReadTx): Either[Problems, Maintenance.Rows]
    def bodySizes(after: Option[Maintenance.After])(using ReadTx): Either[Problems, Vector[Sized]]
    def isbn(uid: Id[Record])(using ReadTx): Either[Problems, Option[Isbn]]
    def holders(sha256: Sha256)(using ReadTx): Either[Problems, Vector[Citekey]]
    def holdingDois(dois: Vector[Doi])(using ReadTx): Either[Problems, Vector[(Doi, Citekey)]]
    def unread(read: Read, page: Paging)(using ReadTx): Either[Problems, Paging.Paged[Source]]
    def known(citekeys: Set[Citekey], uids: Set[Id[Record]])(using ReadTx): Either[Problems, Known]
    def find(citekey: Citekey)(using ReadTx): Either[Problems, Option[Source]]
    def renamed(former: Citekey)(using ReadTx): Either[Problems, Option[Citekey]]
    def body(citekey: Citekey)(using ReadTx): Either[Problems, Body]
    def scan(citekey: Citekey)(using ReadTx): Either[Problems, Option[Body.Text]]
    def citekeys(using ReadTx): Either[Problems, Vector[Citekey]]
    def noting(slug: ArticleMentions.Slug)(using ReadTx): Either[Problems, Vector[ArticleMentions.Noting]]
    def aliases(using ReadTx): Either[Problems, Vector[Alias]]
    def linked(names: Set[Citekey])(using ReadTx): Either[Problems, Vector[Link]]
    def formers(citekey: Citekey)(using ReadTx): Either[Problems, Set[Citekey]]
    def wired(citekey: Citekey)(using ReadTx): Either[Problems, Edge.Wired]
    def rewire(citekey: Citekey, wired: Edge.Wired, stamp: Time)(using WriteTx): Either[Problems, Unit]
    def promote(citekey: Citekey, at: Time)(using WriteTx): Either[Problems, Unit]
    def parked(using ReadTx): Either[Problems, Vector[Edge.Unresolved]]
    def resolve(moved: Vector[Edge.Moved], at: Time)(using WriteTx): Either[Problems, Unit]
    def insert(source: Source)(using WriteTx): Either[Problems, Source]
    def rewrite(source: Source, stored: Time)(using WriteTx): Either[Problems, Source]
    def license(citekey: Citekey, licence: Licence, at: Time, stored: Time)(using WriteTx): Either[Problems, Unit]
    def rescan(citekey: Citekey, scan: Option[Body.Text], body: Body)(using WriteTx): Either[Problems, Unit]
    def findings(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Finding]]
    def refind(citekey: Citekey, findings: Vector[Finding])(using WriteTx): Either[Problems, Unit]
    def collision(citekey: Citekey)(using ReadTx): Either[Problems, Option[Finding.Id]]
    def unalias(name: Citekey, current: Citekey, at: Time)(using WriteTx): Either[Problems, Unit]
    def rekey(rename: Rename, at: Time)(using WriteTx): Either[Problems, Rename.Count]
    def waiting(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Edge.Name]]
    def promoteAs(name: Edge.Name, citekey: Citekey, at: Time)(using WriteTx): Either[Problems, Rename.Count]
    def mentioning(needle: Rename.Needle)(using ReadTx): Either[Problems, Vector[Mentioning]]
    def retext(retext: Rename.Retext, at: Time)(using WriteTx): Either[Problems, Unit]
    def alias(rename: Rename, at: Time)(using WriteTx): Either[Problems, Unit]
    def counted(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Deletion.Count]]
    def citing(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Edge]]
    def remove(citekey: Citekey, citing: Vector[Edge], creator: Creator, at: Time)(using
        WriteTx
    ): Either[Problems, Unit]

  final case class Mentioning(citekey: Citekey, summary: Option[Summary], notes: Option[Notes])
  final case class Sized(citekey: Citekey, chars: Body.Chars)

  trait Referrer:
    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Referrer.Renamed]
    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report]
    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit]

  object Referrer:
    type Table = Table.T
    object Table extends Newtype[String, Pure]

    type Owner = Owner.T
    object Owner extends Newtype[String, Pure]

    final case class Column(table: Table, rows: Rename.Count)

    final case class Text(owner: Owner, links: Rename.Count)

    final case class Renamed(columns: Vector[Column], texts: Vector[Text]):
      def links: Rename.Count = Rename.Count.total(texts.map(_.links))

    object Renamed:
      def none: Renamed = Renamed(columns = Vector.empty, texts = Vector.empty)

    final class Registry(all: Vector[Referrer]):
      def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using WriteTx): Either[Problems, Renamed] =
        @tailrec def loop(
            rest: List[Referrer],
            columns: Vector[Column],
            texts: Vector[Text]
        ): Either[Problems, Renamed] =
          rest match
            case Nil            => Right(Renamed(columns = columns, texts = texts))
            case first :: other =>
              first.renamed(rename, shorts, creator) match
                case Left(problems) => Left(problems)
                case Right(found)   => loop(other, columns ++ found.columns, texts ++ found.texts)
        loop(all.toList, Vector.empty, Vector.empty)

      def report(own: Deletion.Report, source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
          ReadTx
      ): Either[Problems, Deletion.Report] =
        @tailrec def loop(rest: List[Referrer], kept: Deletion.Report): Either[Problems, Deletion.Report] =
          rest match
            case Nil            => Right(kept)
            case first :: other =>
              first.report(source, keys, shorts) match
                case Left(problems) => Left(problems)
                case Right(found)   => loop(other, kept.and(found))
        loop(all.toList, own)

      def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
        @tailrec def loop(rest: List[Referrer]): Either[Problems, Unit] =
          rest match
            case Nil            => Right(())
            case first :: other =>
              first.deleting(source, keys) match
                case Left(problems) => Left(problems)
                case Right(())      => loop(other)
        loop(all.toList)

    object Registry:
      def none: Registry = Registry(Vector.empty)

    enum Update:
      case Rekeyed(state: LibraryState, rename: Rename)
      case Removed(state: LibraryState, source: Source, keys: Vector[Citekey])

      def current: LibraryState = this match
        case Rekeyed(state, _)    => state
        case Removed(state, _, _) => state

    trait Held extends Referrer:
      def saved: Saved
      def updated(update: Update): LibraryState = update.current

    trait Saved:
      def restore(): Unit

    final class Holding(all: Vector[Held]):
      private def registry: Registry = Registry(all)

      def rekeyed(state: LibraryState, rename: Rename): LibraryState =
        @tailrec def loop(rest: List[Held], current: LibraryState): LibraryState = rest match
          case Nil          => current
          case head :: tail => loop(tail, head.updated(Update.Rekeyed(current, rename)))
        loop(all.toList, state)

      def removed(state: LibraryState, source: Source, keys: Vector[Citekey]): LibraryState =
        @tailrec def loop(rest: List[Held], current: LibraryState): LibraryState = rest match
          case Nil          => current
          case head :: tail => loop(tail, head.updated(Update.Removed(current, source, keys)))
        loop(all.toList, state)

      def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator): Either[Problems, Renamed] =
        val kept = all.map(_.saved)
        given WriteTx = new WriteTx {}
        restoredOn(kept, registry.renamed(rename, shorts, creator))

      def report(own: Deletion.Report, source: Source, keys: Vector[Citekey], shorts: Set[Citekey]): Either[
        Problems,
        Deletion.Report
      ] =
        given ReadTx = new WriteTx {}
        registry.report(own, source, keys, shorts)

      def deleting(source: Source, keys: Vector[Citekey]): Either[Problems, Unit] =
        val kept = all.map(_.saved)
        given WriteTx = new WriteTx {}
        restoredOn(kept, registry.deleting(source, keys))

      private def restoredOn[A](kept: Vector[Saved], done: Either[Problems, A]): Either[Problems, A] =
        done.left.map { problems =>
          kept.foreach(_.restore())
          problems
        }

    object Holding:
      def none: Holding = Holding(Vector.empty)
