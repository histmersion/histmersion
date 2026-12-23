package com.histmersion
package domain.library.collections

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.acquisition.Work
import domain.library.ingest.{Ingest, Upload}
import domain.library.sources.Source
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.text.Normalizer
import java.util.Locale

import scala.caps.SharedCapability
import scala.math.round

object Collection:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    def calibre: Name = Name("calibre")
    def archive: Name = Name("archive-org")
    def provenance(name: Name): Source.Provenance =
      if name == archive then Source.Provenance("archive_org") else Source.Provenance.lift.carried(name)

  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    private[collections] def ordinal(id: Id): Int = unwrap(id).toIntOption.getOrElse(0)
    def numeric(id: Id): Option[Id] =
      Some(unwrap(id).trim).filter(_.matches("[0-9]{1,9}")).map(text => carry(text.toInt.toString))

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def withVolume(key: Citekey, title: Option[Text]): Option[Citekey] =
      val pattern = "(?i)\\b(?:volume\\s*|vol\\.\\s*|vol\\s+)([0-9]+|[ivxlc]+)\\b".r
      val volume = title
        .flatMap(text => pattern.findFirstMatchIn(unwrap(text)))
        .flatMap(found => Option(found.group(1)))
        .flatMap { text =>
          text.toIntOption.orElse {
            val values = Map('i' -> 1, 'v' -> 5, 'x' -> 10, 'l' -> 50, 'c' -> 100)
            val digits = text.toLowerCase(Locale.ROOT).toVector.flatMap(values.get)
            Option.when(digits.nonEmpty)(
              digits
                .zipAll(digits.drop(1), 0, 0)
                .map((current, next) => if current < next then -current else current)
                .sum
            )
          }
        }
        .filter(_ > 0)
      volume.fold(Some(key))(number => Citekey.lift.parsed(carry(s"${unwrap(lift.carried(key))}_v$number")).toOption)

    def published(year: Year): Text = carry(s"${year.rawValue}-01-01")
    extension (text: Text) private[collections] def plain: String = unwrap(text)
    def summary(text: Text): Option[Source.Summary] =
      Some(unwrap(text).replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim.take(500))
        .filter(_.nonEmpty)
        .map(value => Source.Summary.lift.carried(carry(value)))

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[collections] def positive(limit: Limit): Boolean = unwrap(limit) > 0
    def take[A](limit: Option[Limit], items: Vector[A]): Vector[A] = limit.fold(items)(size => items.take(unwrap(size)))

  type Size = Size.T
  object Size extends Newtype[Long, Pure]:
    def count[A](items: Vector[A]): Size = carry(items.size.toLong)

    def megabytes(size: Option[Size]): Megabytes = Megabytes.bytes(size.fold(0L)(unwrap))

    type Megabytes = Megabytes.T
    object Megabytes extends Newtype[Double, Pure]:
      private[Size] def bytes(size: Long): Megabytes = carry(round(size.toDouble / 100000.0) / 10.0)

  enum Capability derives CanEqual:
    case Read, Add, Replace, Update, Set

  enum Access derives CanEqual:
    case Open, LendingOnly

  enum Mode derives CanEqual:
    case Preview, Apply

  final case class Info(
      name: Name,
      title: Text,
      description: Text,
      capabilities: Set[Capability],
      problems: Vector[KernelProblem]
  )

  final case class Query(text: Option[Text], limit: Option[Limit])

  final case class Metadata(
      title: Option[Text],
      authors: Vector[Text],
      published: Option[Text],
      publisher: Option[Text],
      description: Option[Text],
      tags: Vector[Text],
      identifiers: Map[Text, Text]
  ) derives CanEqual:
    def year: Option[Year] = published
      .flatMap(text => text.plain.take(4).toLongOption)
      .filter(_ >= 1000L)
      .flatMap(value => Year.fromLong(value).toOption)
    def proposed: Option[Citekey] =
      Work
        .propose(authors.map(Work.Author.lift.carried(_)), year, title.map(Work.Title.lift.carried(_)))
        .flatMap(key => Text.withVolume(key, title))
    private[collections] def valid: Boolean = title.exists(_.plain.trim.nonEmpty) && authors.exists(author =>
      author.plain.trim.nonEmpty && !author.plain.equalsIgnoreCase("unknown")
    )

  object Metadata:
    def of(source: Source, isbn: Option[Source.Isbn] = None): Metadata = Metadata(
      title = Some(Text.lift.carried(source.title)),
      authors = source.authors.map(Text.lift.carried(_)),
      published = source.year.map(Text.published),
      publisher = source.venue.map(Text.lift.carried(_)),
      description = source.summary.map(Text.lift.carried(_)),
      tags = source.topics.map(Text.lift.carried(_)),
      identifiers = source.doi.map(doi => Text("doi") -> Text.lift.carried(doi)).toMap ++
        isbn.map(value => Text("isbn") -> Text.lift.carried(value)).toMap
    )

  final case class File(name: Text, format: Option[Text], bytes: Option[Size])
  final case class Item(
      id: Id,
      metadata: Metadata,
      formats: Vector[Upload.Extension],
      files: Vector[File],
      access: Access
  )
  final case class Copy(upload: Upload, provenance: Source.Provenance, url: Option[Text])
  final case class Change(name: Text, before: Text, after: Text)
  final case class Proposed(id: Id, metadata: Metadata)
  final case class Updated(id: Id, changes: Either[Problems, Vector[Change]])
  final case class Field(name: Text, value: Text)
  final case class Search(entries: Vector[Item], total: Size)
  final case class Import(
      id: Id,
      citekey: Option[Citekey],
      format: Option[Upload.Extension],
      convert: Mode,
      acquireItem: Option[Ingest.Item] = None
  )

  final case class Audit(checked: Collection.Size, findings: Vector[Audit.Finding])

  object Audit:
    enum Issue derives CanEqual:
      case Missing, Junk, Title, Authors, Year

    final case class Finding(
        id: Collection.Id,
        citekeys: Vector[Citekey],
        issues: Vector[Issue],
        record: Source,
        item: Option[Collection.Item]
    )

    def of(records: Vector[Source], items: Vector[Collection.Item]): Audit =
      val books = items.map(item => item.id -> item).toMap
      val groups = records
        .flatMap(source =>
          source.calibre.map(Collection.Id.lift.carried(_)).flatMap(Collection.Id.numeric).map(_ -> source)
        )
        .groupMap(_._1)(_._2)
        .toVector
        .sortBy(group => Collection.Id.ordinal(group._1))
      val findings = groups.flatMap { (id, sources) =>
        val keys = sources.map(_.citekey).sorted
        books.get(id) match
          case None       => Some(Finding(id, keys, Vector(Issue.Missing), sources.minBy(_.citekey), None))
          case Some(item) =>
            val best = sources
              .map(source => source -> issues(record = Collection.Metadata.of(source), item = item.metadata))
              .minBy((source: Source, issues: Vector[Issue]) => (issues.size, source.citekey))
            Option.when(best._2.nonEmpty)(Finding(id, keys, best._2, best._1, Some(item)))
      }
      Audit(Collection.Size.count(groups), findings)

    def issues(record: Collection.Metadata, item: Collection.Metadata): Vector[Issue] =
      val junk =
        item.title.forall(title => title.plain.trim.isEmpty || title.plain.length > 300) || item.authors.isEmpty ||
          item.authors.exists(author =>
            author.plain.trim.isEmpty || author.plain.toLowerCase(Locale.ROOT).contains("unknown")
          )
      val left = record.title.fold("")(title => normalized(title.plain))
      val right = item.title.fold("")(title => normalized(title.plain))
      val common = record.authors
        .flatMap(author => surname(author.plain))
        .toSet
        .intersect(item.authors.flatMap(author => surname(author.plain)).toSet)
        .exists(_.nonEmpty)
      Vector(
        Option.when(junk)(Issue.Junk),
        Option.when(!junk && (left.isEmpty || right.isEmpty || !(left.startsWith(right) || right.startsWith(left))))(
          Issue.Title
        ),
        Option.when(!junk && !common)(Issue.Authors),
        Option.when(record.year.isDefined && item.year.isDefined && record.year != item.year)(Issue.Year)
      ).flatten

    private def normalized(text: String): String = Normalizer
      .normalize(text, Normalizer.Form.NFD)
      .replaceAll("\\p{M}", "")
      .toLowerCase(Locale.ROOT)
      .replaceAll("[^a-z0-9]+", " ")
      .trim

    private def surname(text: String): Option[String] =
      val bare = text.replaceAll("\\([^)]*\\)", " ").trim
      (if bare.contains(',') then Some(bare.takeWhile(_ != ',')) else bare.split("\\s+").lastOption)
        .map(normalized)
        .filter(_.nonEmpty)

  trait Provider extends SharedCapability:
    def list: Either[Problems, Vector[Info]]
    def info(name: Name): Either[Problems, Info]
    def search(name: Name, query: Query): Either[Problems, Vector[Item]]
    def item(name: Name, id: Id): Either[Problems, Item]
    def original(name: Name, id: Id, format: Option[Upload.Extension]): Either[Problems, Copy]
    def add(name: Name, metadata: Metadata, copy: Copy): Either[Problems, Id]
    def replace(name: Name, id: Id, copy: Copy): Either[Problems, Unit]
    def update(name: Name, id: Id, metadata: Metadata): Either[Problems, Vector[Change]]
    def preview(name: Name, id: Id, metadata: Metadata): Either[Problems, Vector[Change]]
    def updateAll(name: Name, proposed: Vector[Proposed], mode: Mode): Either[Problems, Vector[Updated]]
    def set(name: Name, id: Id, fields: Vector[Field]): Either[Problems, Unit]

  enum Problem extends KernelProblem derives CanEqual:
    case Unregistered(name: Name)
    case Unlinked(citekey: Citekey)
    case Missing(name: Name, id: Id)
    case Linking(name: Name)
    case QueryRequired
    case LimitPositive
    case MetadataRequired(id: Id)
    case Collision(citekey: Citekey, id: Id)
    case LendingOnly(id: Id)
    case NoCitekey(id: Id)
    case HostFile(name: Name)
    case NoAuthors(citekey: Citekey)

    def outcome: Outcome = this match
      case Unregistered(_) | Missing(_, _) => Outcome.NotFound
      case Unlinked(_) | Linking(_) | QueryRequired | LimitPositive | MetadataRequired(_) | NoCitekey(_) | HostFile(_) |
          NoAuthors(_) =>
        Outcome.Usage
      case Collision(_, _) => Outcome.Conflict
      case LendingOnly(_)  => Outcome.Refused
