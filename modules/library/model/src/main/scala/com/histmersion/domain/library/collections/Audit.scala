package com.histmersion
package domain.library.collections

import domain.library.Citekey
import domain.library.sources.Source

import java.text.Normalizer
import java.util.Locale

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
            .map(source => source -> issues(Collection.Metadata.of(source), item.metadata))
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
