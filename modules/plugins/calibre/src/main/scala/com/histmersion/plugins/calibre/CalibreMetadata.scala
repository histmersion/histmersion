package com.histmersion
package plugins.calibre

import plugin.api.{Plugin, SourceCollection}

import java.util.Locale

object CalibreMetadata:
  private def empty = Set("", "unknown", "unknown author", "untitled", "n/a", "?", "none")
  private def names =
    Set("title", "authors", "publisher", "pubdate", "languages", "identifiers", "tags", "comments", "series")

  private def blank(text: String): Boolean = empty(text.trim.toLowerCase(Locale.ROOT))

  def valid(metadata: SourceCollection.Metadata): Either[Plugin.Failure, Unit] =
    if metadata.title.forall(title => blank(title.plain)) then Left(Calibre.invalid("title"))
    else if authors(metadata).isEmpty || authors(metadata).forall(blank) then Left(Calibre.invalid("authors"))
    else Right(())

  def fields(fields: Vector[SourceCollection.Field]): Either[Plugin.Failure, Unit] =
    if fields.isEmpty || fields.exists(field => !names(field.name.plain)) then Left(Calibre.invalid("fields"))
    else if fields.exists(field => field.name == SourceCollection.Name("title") && blank(field.value.plain)) then
      Left(Calibre.invalid("title"))
    else if fields.exists(field =>
        field.name == SourceCollection.Name("authors") && field.value.plain.split("&", -1).exists(blank)
      )
    then Left(Calibre.invalid("authors"))
    else Right(())

  def add(metadata: SourceCollection.Metadata): Vector[String] =
    Vector(
      "--title",
      metadata.title.fold("")(_.plain.trim),
      "--authors",
      authors(metadata).mkString(" & "),
      "--duplicates"
    ) ++
      metadata.identifiers
        .get(SourceCollection.Name("doi"))
        .toVector
        .flatMap(doi => Vector("--identifier", s"doi:${doi.plain}")) ++
      metadata.identifiers.get(SourceCollection.Name("isbn")).toVector.flatMap(isbn => Vector("--isbn", isbn.plain)) ++
      Option
        .when(metadata.tags.nonEmpty)(Vector("--tags", metadata.tags.map(_.plain).distinct.mkString(",")))
        .toVector
        .flatten

  def extra(metadata: SourceCollection.Metadata): Vector[SourceCollection.Field] =
    Vector(
      metadata.publisher.map(value => field(name = "publisher", value = value.plain)),
      metadata.published.map(value => field(name = "pubdate", value = value.plain)),
      metadata.description.map(value => field(name = "comments", value = value.plain))
    ).flatten

  def changes(
      current: SourceCollection.Metadata,
      proposed: SourceCollection.Metadata
  ): Vector[SourceCollection.Change] =
    def change(name: String, before: String, after: String): Option[SourceCollection.Change] =
      Option.when(before != after)(
        SourceCollection.Change(
          SourceCollection.Name.of(name),
          before = SourceCollection.Value.of(before),
          after = SourceCollection.Value.of(after)
        )
      )
    def fill(name: String, before: Option[String], after: Option[String]): Option[SourceCollection.Change] =
      after
        .filter(value => !blank(value))
        .filter(_ => before.forall(value => blank(value) || value.trim == "-"))
        .flatMap(value => change(name = name, before = before.fold("")(identity), after = value))
    val identifiers = current.identifiers ++ proposed.identifiers.filter { (name, value) =>
      value.plain.trim.nonEmpty && !value.plain.contains(',') && (
        (name == SourceCollection
          .Name("doi") && !current.identifiers.get(name).exists(_.plain.trim.equalsIgnoreCase(value.plain.trim))) ||
          (name == SourceCollection.Name("isbn") && current.identifiers.get(name).forall(_.plain.trim.isEmpty))
      )
    }
    Vector(
      change(
        name = "title",
        before = current.title.fold("")(_.plain.trim),
        after = proposed.title.fold("")(_.plain.trim)
      ),
      change(
        name = "authors",
        before = current.authors.map(_.plain).mkString(" & "),
        after = authors(proposed).mkString(" & ")
      ),
      proposed.published
        .filter(value => !current.published.exists(_.plain.take(4) == value.plain.take(4)))
        .flatMap(value => change(name = "pubdate", before = current.published.fold("")(_.plain), after = value.plain)),
      change(name = "identifiers", before = identifiersText(current.identifiers), after = identifiersText(identifiers)),
      Option
        .when(
          proposed.tags.nonEmpty && proposed.tags
            .map(_.plain)
            .distinct
            .sorted != current.tags.map(_.plain).distinct.sorted
        )(
          change(
            name = "tags",
            before = current.tags.map(_.plain).mkString(","),
            after = proposed.tags.map(_.plain).distinct.mkString(",")
          )
        )
        .flatten,
      fill("publisher", before = current.publisher.map(_.plain), after = proposed.publisher.map(_.plain)),
      fill("comments", before = current.description.map(_.plain), after = proposed.description.map(_.plain))
    ).flatten

  private def field(name: String, value: String): SourceCollection.Field =
    SourceCollection.Field(SourceCollection.Name.of(name), SourceCollection.Value.of(value))

  private def identifiersText(identifiers: Map[SourceCollection.Name, SourceCollection.Value]): String =
    identifiers.toVector.sortBy(_._1.plain).map((name, value) => s"${name.plain}:${value.plain}").mkString(",")

  private def authors(metadata: SourceCollection.Metadata): Vector[String] =
    metadata.authors
      .map { author =>
        val unbracketed = author.plain.replaceAll("\\([^)]*\\)|\\[[^]]*\\]", " ")
        val bare = cleanAuthor(unbracketed)
        val parts = bare.split(',').map(_.trim).filter(_.nonEmpty).toVector
        val name = parts match
          case Vector(last, first) => s"$first $last"
          case Vector(last, first, suffix)
              if Set("jr", "jr.", "sr", "sr.", "ii", "iii", "iv")(suffix.toLowerCase(Locale.ROOT)) =>
            s"$first $last $suffix"
          case _ => bare
        name.replaceAll("\\s+", " ").trim
      }
      .filter(_.nonEmpty)
      .distinct

  private def cleanAuthor(text: String): String =
    val cleaned = text.trim
      .replaceAll(
        "(?i)[,;\\s]+(?:ed\\.|eds\\.?|editors?|edited\\s+by|trans\\.|transl\\.|translators?|translated\\s+by|tr\\.|comp\\.|compilers?|hrsg\\.?|hg\\.|red\\.)\\s*$",
        ""
      )
      .replaceAll(
        "(?i)[,\\s]+(?:(?:b|d|fl|ca|c)\\.\\s*)?\\d{3,4}\\??(?:\\s*[-–]\\s*\\d{0,4}\\??)?\\.?\\s*$",
        ""
      )
      .trim
      .stripSuffix(",")
      .stripSuffix(";")
      .trim
    if cleaned == text then cleaned else cleanAuthor(cleaned)
