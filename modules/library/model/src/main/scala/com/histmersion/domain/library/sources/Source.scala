package com.histmersion
package domain.library.sources

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.rights.Licence as KernelLicence
import domain.kernel.time.{Period, Year}
import domain.library.{Citekey, LibraryState}
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.media.MediaState
import domain.media.assets.{Asset, AssetService, Name as AssetName}
import domain.media.covers.{CoverCandidates, CoverChoice}
import domain.media.figures.FigureService
import domain.media.links.{AssetLink, LinkAliases as SemanticAliases}
import kernel.Newtype
import util.data.diagnostics.Figure
import util.data.exchange.{Bundle, BundlePlan, Fingerprint, MatchWeights, MergeSettings, MinHash, PlanQuestions}
import util.data.maintenance.Maintenance
import util.identity.{Origin, Readable as Unreads, Record, Referable as References, Reference}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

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
):
  def folded(right: Source, citekey: Citekey, decisions: Map[Source.Field, Source.Choice]): Source =
    import Source.{Choice, Field}
    def pick[A](field: Field, automatic: => A, left: => A, offered: => A): A = decisions.get(field) match
      case Some(Choice.Right) => offered
      case Some(Choice.Left)  => left
      case _                  => automatic
    def prose(
        field: Field,
        left: Option[Fingerprint.Text],
        offered: Option[Fingerprint.Text]
    ): Option[Fingerprint.Text] =
      (left.flatMap(Fingerprint.Text.present), offered.flatMap(Fingerprint.Text.present)) match
        case (Some(a), Some(b)) if a != b =>
          decisions.get(field) match
            case Some(Choice.Right)  => Some(b)
            case Some(Choice.Concat) => Some(Fingerprint.Text.concatenated(left = a, right = b))
            case _                   => Some(a)
        case (a, b) => a.orElse(b)
    val span = (period, right.period) match
      case (Some(a), Some(b)) if a != b =>
        decisions.get(Field.Period) match
          case Some(Choice.Right) => Some(b)
          case Some(Choice.Hull)  =>
            Some(
              Period
                .from(
                  start = if a.start.follows(b.start) then b.start else a.start,
                  end = if a.end.follows(b.end) then a.end else b.end
                )
                .fold(problems => throw IllegalStateException(problems.toString), identity)
            )
          case _ => Some(a)
      case (a, b) => a.orElse(b)
    val standing =
      if status == right.status || right.status == Source.Status.Unassessed then status
      else if status == Source.Status.Unassessed then right.status
      else pick(Field.Status, automatic = status, left = status, offered = right.status)
    val publication = (
      venue.map(Fingerprint.Text.lift.carried(_)).flatMap(Fingerprint.Text.present),
      right.venue.map(Fingerprint.Text.lift.carried(_)).flatMap(Fingerprint.Text.present)
    ) match
      case (Some(a), Some(b)) if Fingerprint.of(a) == Fingerprint.of(b) =>
        Some(Fingerprint.Text.richer(left = a, right = b))
      case (a, b) => a.orElse(b)
    this
      .modify(_.citekey)
      .setTo(citekey)
      .modify(_.title)
      .setTo(
        pick(
          Field.Title,
          automatic = Source.Title.lift.carried(
            Fingerprint.Text.richer(
              left = Fingerprint.Text.lift.carried(title),
              right = Fingerprint.Text.lift.carried(right.title)
            )
          ),
          left = title,
          offered = right.title
        )
      )
      .modify(_.authors)
      .setTo(
        pick(
          Field.Authors,
          automatic = Fingerprint.Text
            .authors(
              left = authors.map(Fingerprint.Text.lift.carried(_)),
              right = right.authors.map(Fingerprint.Text.lift.carried(_))
            )
            .map(Source.Author.lift.carried(_)),
          left = authors,
          offered = right.authors
        )
      )
      .modify(_.doi)
      .setTo(
        pick(
          Field.Doi,
          automatic = doi.orElse(right.doi),
          left = doi.orElse(right.doi),
          offered = right.doi.orElse(doi)
        )
      )
      .modify(_.year)
      .setTo(
        pick(
          Field.Year,
          automatic = year.orElse(right.year),
          left = year.orElse(right.year),
          offered = right.year.orElse(year)
        )
      )
      .modify(_.venue)
      .setTo(publication.map(Source.Venue.lift.carried(_)))
      .modify(_.status)
      .setTo(standing)
      .modify(_.topics)
      .setTo(
        Fingerprint.Text
          .names(
            left = topics.map(Fingerprint.Text.lift.carried(_)),
            right = right.topics.map(Fingerprint.Text.lift.carried(_))
          )
          .map(Source.Topic.lift.carried(_))
      )
      .modify(_.regions)
      .setTo(
        Fingerprint.Text
          .names(
            left = regions.map(Fingerprint.Text.lift.carried(_)),
            right = right.regions.map(Fingerprint.Text.lift.carried(_))
          )
          .map(Source.Region.lift.carried(_))
      )
      .modify(_.tags)
      .setTo(
        Fingerprint.Text
          .tags(
            left = tags.map(Fingerprint.Text.lift.carried(_)),
            right = right.tags.map(Fingerprint.Text.lift.carried(_))
          )
          .map(Source.Tag.lift.carried(_))
      )
      .modify(_.period)
      .setTo(span)
      .modify(_.summary)
      .setTo(
        prose(
          Field.Summary,
          left = summary.map(Fingerprint.Text.lift.carried(_)),
          offered = right.summary.map(Fingerprint.Text.lift.carried(_))
        ).map(Source.Summary.lift.carried(_))
      )
      .modify(_.notes)
      .setTo(
        prose(
          Field.Notes,
          left = notes.map(Fingerprint.Text.lift.carried(_)),
          offered = right.notes.map(Fingerprint.Text.lift.carried(_))
        ).map(Source.Notes.lift.carried(_))
      )
      .modify(_.provenance)
      .setTo(provenance.orElse(right.provenance))
      .modify(_.sha256)
      .setTo(if decisions.get(Field.Body).contains(Choice.Right) then right.sha256.orElse(sha256)
      else sha256.orElse(right.sha256))
      .modify(_.citedBy)
      .setTo((citedBy.toVector ++ right.citedBy).maxOption)
      .modify(_.influential)
      .setTo((influential.toVector ++ right.influential).maxOption)
      .modify(_.added)
      .setTo(if summon[Ordering[Source.Added]].lt(right.added, added) then right.added else added)

  def differing(right: Source): Set[Source.Field] =
    import Source.Field
    def prose(left: Option[Fingerprint.Text], offered: Option[Fingerprint.Text]): Boolean =
      left.flatMap(Fingerprint.Text.present).zip(offered.flatMap(Fingerprint.Text.present)).exists(_ != _)
    val sameDoi = doi.flatMap(_.normalized).exists(key => right.doi.flatMap(_.normalized).contains(key))
    Vector(
      Option.when(doi.flatMap(_.normalized).zip(right.doi.flatMap(_.normalized)).exists(_ != _))(Field.Doi),
      Option
        .when(year.zip(right.year).exists((a, b) => a != b && !(sameDoi && a.elapsedSince(b).abs == 1L)))(Field.Year),
      Option.when(
        status != right.status && status != Source.Status.Unassessed && right.status != Source.Status.Unassessed
      )(Field.Status),
      Option.when(
        prose(
          left = summary.map(Fingerprint.Text.lift.carried(_)),
          offered = right.summary.map(Fingerprint.Text.lift.carried(_))
        )
      )(Field.Summary),
      Option.when(
        prose(
          left = notes.map(Fingerprint.Text.lift.carried(_)),
          offered = right.notes.map(Fingerprint.Text.lift.carried(_))
        )
      )(Field.Notes),
      Option.when(period.zip(right.period).exists(_ != _))(Field.Period)
    ).flatten.toSet

  def evidence(
      right: Source,
      isbns: Vector[Source.Isbn],
      offeredIsbns: Vector[Source.Isbn],
      aliases: Set[Citekey],
      offeredAliases: Set[Citekey]
  ): Source.Evidence =
    val keys = Set(
      Option
        .when(doi.flatMap(_.normalized).exists(key => right.doi.flatMap(_.normalized).contains(key)))(Source.Key.Doi),
      Option.when(
        sha256
          .flatMap(Source.Sha256.normalized)
          .exists(key => right.sha256.flatMap(Source.Sha256.normalized).contains(key))
      )(Source.Key.Original),
      Option.when(
        isbns.flatMap(Source.Isbn.isbn13).toSet.intersect(offeredIsbns.flatMap(Source.Isbn.isbn13).toSet).nonEmpty
      )(Source.Key.Isbn)
    ).flatten
    val titleKey = Fingerprint.of(Fingerprint.Text.lift.carried(title))
    val offeredTitleKey = Fingerprint.of(Fingerprint.Text.lift.carried(right.title))
    Source.Evidence(
      keys,
      Set(
        Option.when(titleKey.nonEmpty && titleKey == offeredTitleKey)(Source.Clue.TitleFingerprint),
        Option.when(
          (aliases.intersect(offeredAliases + right.citekey) ++ offeredAliases.intersect(aliases + citekey)).nonEmpty
        )(Source.Clue.Alias)
      ).flatten
    )

object Source:
  enum Key derives CanEqual:
    case Doi, Original, Isbn

  enum Clue derives CanEqual:
    case TitleFingerprint, Alias

  final case class Evidence(strong: Set[Key], clues: Set[Clue])

  enum Field derives CanEqual:
    case Title, Authors, Doi, Year, Status, Summary, Notes, Period, Body

  enum Choice derives CanEqual:
    case Left, Right, Concat, Hull

  type Title = Title.T
  object Title extends Newtype[String, Pure]:
    extension (title: Title) private[sources] def plain: String = unwrap(title)

    def renameSuggestion(title: Title, citekey: Citekey, taken: Set[Citekey]): Option[Citekey] =
      val key = Citekey.rawOf(citekey)
      val suffix = key.dropWhile(_ != '_').drop(1)
      val text = Fingerprint.Text.lift.carried(title)
      val significant = Fingerprint.Text.significant(text)
      val words = Fingerprint.Text
        .tokens(text)
        .filter(significant)
        .map(word => unwrap(lift.carried(word)).filter(character => character.isLetterOrDigit && character < 128))
        .filter(word => word.nonEmpty && !suffix.contains(word))
      words.headOption
        .flatMap(word => Citekey.from(key + word))
        .filterNot(taken)
        .orElse(
          ('b' to 'z').iterator
            .flatMap(letter => Citekey.from(key + letter.toString))
            .find(candidate => !taken(candidate))
        )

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

  type Oclc = Oclc.T
  object Oclc extends Newtype[String, Pure]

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
  object Sha256 extends Newtype[String, Pure]:
    def normalized(hash: Sha256): Option[Sha256] =
      val value = unwrap(hash).trim.toLowerCase(Locale.ROOT)
      Option.when(value.nonEmpty)(carry(value))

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

  final class Media
      extends AssetService.Memory[LibraryState],
        FigureService.Memory[LibraryState],
        CoverCandidates.Memory[LibraryState]:
    def keys(state: LibraryState): Vector[CoverCandidates.Keys] =
      state.sources.values.toVector.map(source =>
        (
          Asset.Source.lift.carried(source.citekey),
          AssetName
            .ordered(state.isbns.getOrElse(source.uid, Vector.empty).map(AssetName.lift.carried(_)))
            .headOption
            .map(CoverChoice.Isbn.lift.carried(_)),
          AssetName
            .ordered(state.oclcs.getOrElse(source.uid, Vector.empty).map(AssetName.lift.carried(_)))
            .headOption
            .map(CoverChoice.Oclc.lift.carried(_)),
          source.calibre.map(CoverCandidates.Calibre.lift.carried(_))
        ).transformInto[CoverCandidates.Keys]
      )

    def licences(state: LibraryState): Vector[FigureService.SourceLicence] =
      state.sources.values.toVector
        .sortBy(_.citekey)
        .flatMap(source =>
          source.licence.map(licence =>
            (
              Asset.Source.lift.carried(source.citekey),
              KernelLicence.Statement.lift.carried(licence)
            ).transformInto[FigureService.SourceLicence]
          )
        )

    def media(state: LibraryState): MediaState = state.media

    def updated(state: LibraryState, media: MediaState): LibraryState =
      state.modify(_.media).setTo(media.after(state.media))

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
    def figures(using ReadTx): Either[Problems, Figures]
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
    def carried(source: Source, expected: Option[Time], isbns: Vector[Isbn])(using WriteTx): Either[Problems, Unit]
    def carriedFinding(finding: Finding)(using WriteTx): Either[Problems, Unit]
    def removeFinding(uid: Id[Record])(using WriteTx): Either[Problems, Unit]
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
  final case class Figures(sources: Figure.Count, findings: Figure.Count) derives CanEqual

  trait Referrer:
    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Referrer.Renamed]
    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report]
    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit]
    def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]]

  object Referrer:
    def unrecorded: Either[Problems, Option[Deletion.LogEntry]] = Right(None)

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

      def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
        @tailrec def loop(rest: List[Referrer]): Either[Problems, Option[Deletion.LogEntry]] =
          rest match
            case Nil            => Right(None)
            case first :: other =>
              first.recorded(deletion) match
                case Left(problems)     => Left(problems)
                case Right(Some(entry)) => Right(Some(entry))
                case Right(None)        => loop(other)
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

      def recorded(deletion: Deletion): Either[Problems, Option[Deletion.LogEntry]] =
        val kept = all.map(_.saved)
        given WriteTx = new WriteTx {}
        restoredOn(kept, registry.recorded(deletion))

      private def restoredOn[A](kept: Vector[Saved], done: Either[Problems, A]): Either[Problems, A] =
        done.left.map { problems =>
          kept.foreach(_.restore())
          problems
        }

    object Holding:
      def none: Holding = Holding(Vector.empty)

  final case class Matcher(settings: MergeSettings, sketches: Map[Bundle.Digest, MinHash]):
    import Matcher.*

    def evidence(right: Candidate, left: Candidate): Compared =
      val w = settings.weights
      val r = right.value
      val l = left.value
      val known = l.evidence(
        r,
        isbns = left.isbns,
        offeredIsbns = right.isbns,
        aliases = left.aliases,
        offeredAliases = right.aliases
      )
      val fullRight = Fingerprint.Text.lift.carried(r.title)
      val fullLeft = Fingerprint.Text.lift.carried(l.title)
      val titleRight = Fingerprint.of(fullRight)
      val titleLeft = Fingerprint.of(fullLeft)
      val mainRight = Fingerprint.of(Fingerprint.Text.mainTitle(fullRight))
      val mainLeft = Fingerprint.of(Fingerprint.Text.mainTitle(fullLeft))
      val jaro = Fingerprint.Text.jaroWinkler(left = fullLeft, right = fullRight)
      val overlap = Fingerprint.Text.jaccard(
        left = Fingerprint.Text.tokens(fullLeft).toSet,
        right = Fingerprint.Text.tokens(fullRight).toSet
      )
      val similarity = summon[Ordering[Fingerprint.Similarity]]
      val weightOrder = summon[Ordering[MatchWeights.Weight]]
      val title =
        if titleRight.nonEmpty && titleRight == titleLeft then Part(Reason.TitleSame, w.titleFingerprint)
        else if mainRight.nonEmpty && (mainRight == mainLeft || mainRight == titleLeft || titleRight == mainLeft) then
          Part(Reason.MainTitleSame, w.titleMain)
        else if similarity.gteq(jaro, w.titleSimilarAtLeast) then Part(Reason.TitlesSimilar(jaro), w.titleSimilar)
        else if similarity.gteq(overlap, w.titleTokensAtLeast) then
          Part(Reason.TitleWordsOverlap(overlap), w.titleTokens)
        else Part(Reason.TitlesDiffer, w.titleDiffers)
      val authors = Fingerprint.Text.authorsAgreement(
        left = l.authors.map(Fingerprint.Text.lift.carried(_)),
        right = r.authors.map(Fingerprint.Text.lift.carried(_))
      )
      val authorPart = authors match
        case Fingerprint.AuthorAgreement.Same        => Some(Part(Reason.AuthorsSame, w.authorsSame))
        case Fingerprint.AuthorAgreement.FirstAuthor => Some(Part(Reason.FirstAuthorSame, w.authorsFirst))
        case Fingerprint.AuthorAgreement.Overlap     => Some(Part(Reason.AuthorsOverlap, w.authorsOverlap))
        case Fingerprint.AuthorAgreement.Disjoint    => Some(Part(Reason.NoAuthorInCommon, w.authorsDisjoint))
        case Fingerprint.AuthorAgreement.Unknown     => None
      val years = r.year.zip(l.year)
      val gap = years.map((one, other) => (one.signed - other.signed).abs)
      val yearPart = years.map { (one, other) =>
        if one == other then Part(Reason.YearSame, w.yearEqual)
        else if (one.signed - other.signed).abs == 1L then Part(Reason.YearsOneApart, w.yearNear)
        else if Text.reprint(one = right, other = left) then
          Part(Reason.YearsReprint(right = one, left = other), w.yearReprint)
        else Part(Reason.YearsApart(right = one, left = other), w.yearFar)
      }
      val venue = r.venue
        .flatMap(value => Fingerprint.of(Fingerprint.Text.lift.carried(value)))
        .zip(l.venue.flatMap(value => Fingerprint.of(Fingerprint.Text.lift.carried(value))))
        .map((one, other) =>
          if one == other then Part(Reason.VenueSame, w.venueEqual) else Part(Reason.VenuesDiffer, w.venueDiffers)
        )
      val body = right.body.zip(left.body).flatMap { (one, other) =>
        if one == other then Some(Part(Reason.BodySame, w.bodySame))
        else
          sketches.get(one).zip(sketches.get(other)).map((a, b) => a.similarity(b)).flatMap { value =>
            if similarity.gteq(value, w.bodySameAtLeast) then Some(Part(Reason.BodiesAlike(value), w.bodySame))
            else if similarity.gteq(value, w.bodyEditionAtLeast) then
              Some(Part(Reason.BodiesPartlyAlike(value), w.bodyEdition))
            else if similarity.lt(value, w.bodyDiffersBelow) then Some(Part(Reason.BodiesDiffer(value), w.bodyDiffers))
            else None
          }
      }
      val shared = (right.aliases.intersect(left.aliases + l.citekey) ++ left.aliases.intersect(
        right.aliases + r.citekey
      )).toVector.sorted
      val alias = shared.headOption.map(label => Part(Reason.OldCitekey(label), w.alias))
      val doiConflict = r.doi.flatMap(_.normalized).zip(l.doi.flatMap(_.normalized)).exists(_ != _)
      Compared(
        known.strong.toVector.sortBy(_.ordinal),
        concerns = Set(
          Option.when(doiConflict)(Concern.Doi),
          Option.when(gap.exists(_ > 1L))(Concern.Year),
          Option.when(weightOrder.lt(title.weight, MatchWeights.Weight(0d)))(Concern.Title)
        ).flatten,
        authors = authors,
        parts = Vector(Some(title), authorPart, yearPart, venue, body, alias).flatten
      )

    def assigned(
        right: Vector[Candidate],
        left: Vector[Candidate],
        editions: Option[PlanQuestions.Editions]
    ): Matching =
      val indexed = left.flatMap(candidate => Blocking.of(candidate).map(_ -> candidate)).groupMap(_._1)(_._2)
      val weights = summon[Ordering[MatchWeights.Weight]]
      val scored = right
        .flatMap { offered =>
          Blocking
            .of(offered)
            .toVector
            .flatMap(key => indexed.getOrElse(key, Vector.empty))
            .distinctBy(_.value.uid)
            .flatMap { local =>
              val compared = evidence(right = offered, left = local)
              val strong = compared.strong.nonEmpty
              val concerns = compared.concerns.filter(_ != Concern.Title)
              val flags = if strong then Set.empty[Concern]
              else concerns.filter(concern => concern != Concern.Year || editions.isEmpty)
              val tier =
                if strong then Some(Tier.Strong)
                else if compared.concerns(Concern.Year) && editions.contains(PlanQuestions.Editions.Separate) ||
                  weights.lteq(compared.score, settings.newAtMost)
                then None
                else if weights.gteq(compared.score, settings.autoMerge) && flags.isEmpty then Some(Tier.Automatic)
                else Some(Tier.Question)
              tier.map(value => Scored(right = offered, left = local, compared, value, flags))
            }
        }
        .sortWith { (one, other) =>
          if one.tier != other.tier then one.tier.ordinal < other.tier.ordinal
          else if one.compared.score != other.compared.score then weights.gt(one.compared.score, other.compared.score)
          else if one.right.value.uid != other.right.value.uid then one.right.value.uid.precedes(other.right.value.uid)
          else one.left.value.uid.precedes(other.left.value.uid)
        }
      @tailrec def take(
          rest: List[Scored],
          found: Vector[Scored],
          rights: Set[Id[Record]],
          lefts: Set[Id[Record]]
      ): Vector[Scored] = rest match
        case Nil                                                                        => found
        case head :: tail if rights(head.right.value.uid) || lefts(head.left.value.uid) =>
          take(tail, found, rights = rights, lefts = lefts)
        case head :: tail =>
          take(tail, found :+ head, rights = rights + head.right.value.uid, lefts = lefts + head.left.value.uid)
      val selected = take(scored.toList, Vector.empty, rights = Set.empty, lefts = Set.empty)
      val pairs = selected.map(pair =>
        Pair(
          right = pair.right,
          left = pair.left,
          compared = pair.compared,
          tier = pair.tier,
          flags = pair.flags,
          alsoLike = scored
            .filter(other =>
              other.right.value.uid == pair.right.value.uid &&
                other.left.value.uid != pair.left.value.uid
            )
            .map(other => Alternative(other.left, other.compared.score))
        )
      )
      val matched = pairs.map(_.right.value.uid).toSet
      Matching(pairs, right.filterNot(candidate => matched(candidate.value.uid)))

  object Matcher:
    def sketchesWanted(right: Vector[Candidate], left: Vector[Candidate]): Set[Bundle.Digest] =
      val indexed = left.flatMap(candidate => Blocking.of(candidate).map(_ -> candidate)).groupMap(_._1)(_._2)
      right.flatMap { offered =>
        Blocking
          .of(offered)
          .toVector
          .flatMap(key => indexed.getOrElse(key, Vector.empty))
          .distinctBy(_.value.uid)
          .flatMap(local =>
            offered.body
              .zip(local.body)
              .filter((one, other) => one != other)
              .toVector
              .flatMap((one, other) => Vector(one, other))
          )
      }.toSet

    final case class Candidate(
        value: Source,
        line: BundlePlan.Line,
        aliases: Set[Citekey],
        isbns: Vector[Isbn],
        body: Option[Bundle.Digest]
    )
    enum Concern derives CanEqual:
      case Doi, Year, Title
    enum Tier derives CanEqual:
      case Strong, Automatic, Question
    enum Reason derives CanEqual:
      case TitleSame, MainTitleSame, TitlesDiffer, AuthorsSame, FirstAuthorSame, AuthorsOverlap, NoAuthorInCommon,
        YearSame, YearsOneApart, VenueSame, VenuesDiffer, BodySame
      case TitlesSimilar(value: Fingerprint.Similarity)
      case TitleWordsOverlap(value: Fingerprint.Similarity)
      case YearsReprint(right: Year, left: Year)
      case YearsApart(right: Year, left: Year)
      case BodiesAlike(value: Fingerprint.Similarity)
      case BodiesPartlyAlike(value: Fingerprint.Similarity)
      case BodiesDiffer(value: Fingerprint.Similarity)
      case OldCitekey(label: Citekey)
    final case class Part(reason: Reason, weight: MatchWeights.Weight)
    final case class Compared(
        strong: Vector[Key],
        concerns: Set[Concern],
        authors: Fingerprint.AuthorAgreement,
        parts: Vector[Part]
    ):
      def score: MatchWeights.Weight = MatchWeights.Weight.total(parts.map(_.weight))
    final case class Alternative(candidate: Candidate, score: MatchWeights.Weight)
    final case class Pair(
        right: Candidate,
        left: Candidate,
        compared: Compared,
        tier: Tier,
        flags: Set[Concern],
        alsoLike: Vector[Alternative]
    )
    final case class Matching(pairs: Vector[Pair], unmatched: Vector[Candidate])
    final private case class Scored(
        right: Candidate,
        left: Candidate,
        compared: Compared,
        tier: Tier,
        flags: Set[Concern]
    )

    private type Blocking = Blocking.T
    private object Blocking extends Newtype[String, Pure]:
      def of(candidate: Candidate): Set[Blocking] =
        val source = candidate.value
        val title = unwrap(lift.carried(Fingerprint.Text.titleKey(Fingerprint.Text.lift.carried(source.title))))
        val labels = candidate.aliases + source.citekey
        val stems = labels
          .map(key => unwrap(lift.carried(key)).takeWhile(character => !character.isDigit).filter(_.isLetter))
          .filter(_.length >= 3)
          .map("c:" + _)
        val authors = source.authors.headOption.toSet
          .flatMap(author => Fingerprint.Text.surnameKeys(Fingerprint.Text.lift.carried(author)))
          .map(word => "a:" + unwrap(lift.carried(word)))
        val doi = source.doi.flatMap(_.normalized).map(value => "d:" + unwrap(lift.carried(value)))
        val hash = source.sha256.flatMap(Source.Sha256.normalized).map(value => "h:" + unwrap(lift.carried(value)))
        val isbns = candidate.isbns.flatMap(Source.Isbn.isbn13).map(value => "i:" + unwrap(lift.carried(value)))
        (Option.when(title.nonEmpty)("t:" + title).toSet ++ authors ++ stems ++
          labels.map(value => "k:" + unwrap(lift.carried(value))) ++ doi ++ hash ++ isbns).map(carry)

    private object Text extends Newtype[String, Pure]:
      private[Matcher] def reprint(one: Candidate, other: Candidate): Boolean =
        val year = "(1[0-9]{3}|20[0-9]{2})".r
        def years(candidate: Candidate): Set[Long] = (candidate.aliases + candidate.value.citekey).flatMap(label =>
          year.findAllIn(unwrap(lift.carried(label))).map(_.toLong)
        )
        def says(candidate: Candidate): Boolean =
          val source = candidate.value
          val title = unwrap(lift.carried(source.title))
          val text = Fingerprint.Text.lift.carried(
            carry(
              (Vector(title) ++ source.venue.map(value => unwrap(lift.carried(value))) ++
                source.notes.map(value => unwrap(lift.carried(value)))).mkString(" ")
            )
          )
          val folded = unwrap(lift.carried(Fingerprint.Text.folded(text)))
          Vector("reprint", "edition", "transl", "neuauflage", "nachdruck", "facsimile").exists(folded.contains)
        other.value.year.exists(value => years(one)(value.rawValue)) || one.value.year.exists(value =>
          years(other)(value.rawValue)
        ) || says(one) || says(other)
