package com.histmersion
package plugins.calibre

import plugin.api.Json
import plugin.api.Text
import plugin.api.{Files, Plugin as Spi, Processes, Registry, Settings, SourceCollection, SourceFetcher}

import java.util.Locale

import scala.language.experimental.captureChecking

object Calibre:
  type Library = Library.T
  object Library extends Spi.Value[String]:
    def read(path: Settings.Text): Either[Spi.Failure, Library] =
      val text = path.plain.stripSuffix("/")
      Either.cond(
        text.startsWith("/") && text.nonEmpty && !text.contains('\u0000') &&
          !text.split('/').exists(part => part == "." || part == ".."),
        of(text),
        invalid("library-path")
      )

    extension (library: Library)
      def absolute(path: Files.Path): Processes.Argument = Processes.Argument.of(s"${library.plain}/${path.plain}")

      def relative(path: Book.Path): Either[Spi.Failure, Files.Path] =
        val text = path.plain
        val relative = if text.startsWith(s"${library.plain}/") then text.drop(library.plain.length + 1) else text
        Either.cond(
          relative.nonEmpty && !relative.startsWith("/") && !relative.contains('\\') &&
            !relative.contains('\u0000') && !relative
              .split("/", -1)
              .exists(part => part.isEmpty || part == "." || part == ".."),
          Files.Path.of(relative),
          invalid("path")
        )

  final case class Book(item: SourceCollection.Item, files: Vector[Book.Path], cover: Option[Book.Path])

  object Book:
    type Path = Path.T
    object Path extends Spi.Value[String]

  enum Encoding:
    case Machine, Sqlite

  def root: Files.Root = Files.Root("library-path")

  def invalid(field: String): Spi.Failure = Spi.Failure.Invalid(Spi.Failure.Field.of(field))

  def garbled: Spi.Failure = Spi.Failure.Broken(Spi.Failure.Breakage.Garbled)

  def refused: Spi.Failure = Spi.Failure.Refused(Spi.Failure.Reason("Calibre is busy or refused the command"))

  def number(id: SourceCollection.Id): Either[Spi.Failure, SourceCollection.Id] =
    val text = id.plain.trim
    Either.cond(text.matches("[0-9]{1,9}"), (), invalid("id")).map(_ => SourceCollection.Id.of(text.toInt.toString))

  def extension(path: Book.Path): SourceFetcher.File.Extension =
    SourceFetcher.File.Extension.of(path.plain.split('.').lastOption.getOrElse(path.plain).toLowerCase(Locale.ROOT))

  def supported(file: SourceFetcher.File): Either[Spi.Failure, SourceFetcher.File.Extension] =
    val extension = SourceFetcher.File.Extension.of(file.extension.plain.toLowerCase(Locale.ROOT))
    Either.cond(
      Set(SourceFetcher.File.Extension("pdf"), SourceFetcher.File.Extension("epub"))(extension),
      extension,
      invalid("format")
    )

  def output(ran: Processes.Ran): Either[Spi.Failure, Processes.Ran.Output] =
    Either.cond(ran.exit.plain == 0, ran.output, refused)

  def added(output: Processes.Ran.Output): Either[Spi.Failure, SourceCollection.Id] =
    "Added book ids?:\\s*([0-9]+)".r
      .findFirstMatchIn(Text.utf8(output.plain))
      .flatMap(found => Option(found.group(1)))
      .toRight(garbled)
      .flatMap(text => number(SourceCollection.Id.of(text)))

  def books(output: Processes.Ran.Output, encoding: Encoding): Either[Spi.Failure, Vector[Book]] =
    if Text.utf8(output.plain).trim.isEmpty then Right(Vector.empty)
    else
      val document = Json.parse(output.plain).toOption
      document.flatMap(_.asArray).toRight(garbled).flatMap { rows =>
        rows.foldLeft[Either[Spi.Failure, Vector[Book]]](Right(Vector.empty)) { (result, row) =>
          for
            previous <- result
            book <- decoded(row, encoding)
          yield previous :+ book
        }
      }

  private def decoded(row: Json, encoding: Encoding): Either[Spi.Failure, Book] =
    for
      fields <- row.asObject.toRight(garbled)
      rawId <- fields("id").flatMap(_.asInt).toRight(garbled)
      id <- number(SourceCollection.Id.of(rawId.toString))
    yield
      def text(name: String): Option[String] = fields(name).flatMap(_.asString).map(_.trim).filter(_.nonEmpty)
      val files = strings(fields, name = "formats", encoding, separator = "\\|").map(Book.Path.of)
      val cover = text("cover").map(Book.Path.of)
      val identifiers = encoding match
        case Encoding.Machine =>
          fields("identifiers")
            .flatMap(_.asObject)
            .toVector
            .flatMap(_.fields)
            .flatMap { (name, value) =>
              value.asString.map(text => SourceCollection.Name.of(name) -> SourceCollection.Value.of(text))
            }
            .toMap
        case Encoding.Sqlite =>
          text("identifiers").toVector
            .flatMap(_.split(','))
            .flatMap { entry =>
              entry.split(":", 2).toVector match
                case Vector(name, value) => Some(SourceCollection.Name.of(name) -> SourceCollection.Value.of(value))
                case _                   => None
            }
            .toMap
      Book(
        SourceCollection.Item(
          id,
          SourceCollection.Metadata(
            text("title").map(SourceFetcher.Work.Title.of),
            text("authors").toVector.flatMap(_.split("\\s*&\\s*")).filter(_.nonEmpty).map(SourceFetcher.Work.Author.of),
            published = text("pubdate").map(SourceCollection.Value.of),
            publisher = text("publisher").map(SourceCollection.Value.of),
            description = text("comments").map(SourceCollection.Description.of),
            tags = strings(fields, name = "tags", encoding, separator = ",").map(SourceCollection.Value.of),
            identifiers = identifiers
          ),
          files.map(extension).distinct,
          SourceCollection.HasCover.of(cover.nonEmpty)
        ),
        files,
        cover
      )

  private def strings(fields: Json.Fields, name: String, encoding: Encoding, separator: String): Vector[String] =
    encoding match
      case Encoding.Machine => fields(name).flatMap(_.asArray).toVector.flatten.flatMap(_.asString)
      case Encoding.Sqlite  => fields(name).flatMap(_.asString).toVector.flatMap(_.split(separator)).filter(_.nonEmpty)

  final case class Limits(all: SourceCollection.Limit, search: SourceCollection.Limit):
    def limit(query: SourceCollection.Query): SourceCollection.Limit =
      query.limit.getOrElse(if query.text.isDefined then search else all)

  def sql(
      query: SourceCollection.Query,
      id: Option[SourceCollection.Id],
      limit: SourceCollection.Limit
  ): Processes.Argument =
    val quoted = "'%" + query.text.fold("")(_.plain).replace("'", "''") + "%'"
    val condition = id.fold(s"(b.title LIKE $quoted OR b.author_sort LIKE $quoted)")(value => s"b.id = ${value.plain}")
    Processes.Argument.of(
      s"""SELECT b.id, b.title, b.pubdate,
         |(SELECT group_concat(a.name, ' & ') FROM authors a JOIN books_authors_link l ON l.author=a.id WHERE l.book=b.id) AS authors,
         |(SELECT p.name FROM publishers p JOIN books_publishers_link l ON l.publisher=p.id WHERE l.book=b.id) AS publisher,
         |(SELECT group_concat(t.name, ',') FROM tags t JOIN books_tags_link l ON l.tag=t.id WHERE l.book=b.id) AS tags,
         |(SELECT text FROM comments WHERE book=b.id) AS comments,
         |(SELECT group_concat(i.type || ':' || i.val, ',') FROM identifiers i WHERE i.book=b.id) AS identifiers,
         |(SELECT group_concat(b.path || '/' || d.name || '.' || lower(d.format), '|') FROM data d WHERE d.book=b.id) AS formats,
         |CASE WHEN b.has_cover THEN b.path || '/cover.jpg' END AS cover
         |FROM books b WHERE $condition ORDER BY b.id DESC LIMIT ${limit.plain}""".stripMargin.replace('\n', ' ')
    )

  final class Collection(library: Library, writable: Boolean, limits: Limits, files: Files^, processes: Processes^)
      extends SourceCollection:
    def options: SourceCollection.Options = SourceCollection.Options(
      SourceCollection.Title("Calibre"),
      SourceCollection.Description("The local Calibre library; sqlite3 is a read-only fallback"),
      if writable then SourceCollection.Capability.values.toSet else Set(SourceCollection.Capability.Read)
    )

    def reach: Either[Spi.Failure, Unit] = files.readable(Calibre.root, Files.Path("metadata.db"))

    def search(query: SourceCollection.Query): Either[Spi.Failure, Vector[SourceCollection.Item]] =
      read(query, None).map(_.map(_.item))

    def item(id: SourceCollection.Id): Either[Spi.Failure, Option[SourceCollection.Item]] =
      book(id).map(_.map(_.item))

    def original(
        id: SourceCollection.Id,
        format: Option[SourceFetcher.File.Extension]
    ): Either[Spi.Failure, SourceFetcher.File] =
      for
        found <- book(id).flatMap(_.toRight(Spi.Failure.NotFound))
        preferred = format.toVector.map(extension =>
          SourceFetcher.File.Extension.of(extension.plain.toLowerCase(Locale.ROOT))
        ) ++ Vector(SourceFetcher.File.Extension("pdf"), SourceFetcher.File.Extension("epub"))
        path <- preferred.iterator
          .flatMap(extension => found.files.find(Calibre.extension(_) == extension))
          .nextOption()
          .toRight(Spi.Failure.NotFound)
        file <- fetched(path)
      yield file

    def cover(id: SourceCollection.Id): Either[Spi.Failure, Option[SourceFetcher.File]] =
      book(id).flatMap {
        case None        => Right(None)
        case Some(found) =>
          found.cover match
            case None       => Right(None)
            case Some(path) =>
              fetched(path) match
                case Left(Spi.Failure.NotFound) => Right(None)
                case answer                     => answer.map(Some(_))
      }

    def add(metadata: SourceCollection.Metadata, file: SourceFetcher.File): Either[Spi.Failure, SourceCollection.Id] =
      for
        _ <- CalibreMetadata.valid(metadata)
        _ <- writeReady
        id <- staged(file) { path =>
          command(Vector("add", path.plain) ++ arguments ++ CalibreMetadata.add(metadata)).flatMap(Calibre.added)
        }
        _ <- written(id, CalibreMetadata.extra(metadata))
      yield id

    def replace(id: SourceCollection.Id, file: SourceFetcher.File): Either[Spi.Failure, Unit] =
      for
        number <- Calibre.number(id)
        _ <- writeReady
        _ <- existing(number)
        _ <- staged(file)(path =>
          command(Vector("add_format") ++ arguments ++ Vector(number.plain, path.plain)).map(_ => ())
        )
      yield ()

    def update(
        id: SourceCollection.Id,
        metadata: SourceCollection.Metadata
    ): Either[Spi.Failure, Vector[SourceCollection.Change]] =
      for
        number <- Calibre.number(id)
        _ <- CalibreMetadata.valid(metadata)
        _ <- writeReady
        current <- existing(number)
        changes = CalibreMetadata.changes(current = current.item.metadata, proposed = metadata)
        _ <- written(number, changes.map(change => SourceCollection.Field(change.name, change.after)))
      yield changes

    override def preview(
        id: SourceCollection.Id,
        metadata: SourceCollection.Metadata
    ): Either[Spi.Failure, Vector[SourceCollection.Change]] =
      for
        number <- Calibre.number(id)
        _ <- CalibreMetadata.valid(metadata)
        current <- existing(number)
      yield CalibreMetadata.changes(current = current.item.metadata, proposed = metadata)

    override def updateAll(
        proposed: Vector[SourceCollection.Proposed],
        mode: SourceCollection.Mode
    ): Either[Spi.Failure, Vector[SourceCollection.Updated]] =
      val query = SourceCollection.Query(None, None)
      val snapshot = if mode == SourceCollection.Mode.Preview then read(query, None)
      else
        for
          _ <- Either.cond(writable, (), Spi.Failure.Refused(Spi.Failure.Reason("write-back")))
          _ <- reach
          books <- machine(query, None)
        yield books
      snapshot.map { books =>
        val indexed = books.map(book => book.item.id -> book).toMap
        proposed.map { entry =>
          val result = for
            number <- Calibre.number(entry.id)
            _ <- CalibreMetadata.valid(entry.metadata)
            current <- indexed.get(number).toRight(Spi.Failure.NotFound)
            changes = CalibreMetadata.changes(current = current.item.metadata, proposed = entry.metadata)
            _ <-
              if mode == SourceCollection.Mode.Apply then
                written(number, changes.map(change => SourceCollection.Field(change.name, change.after)))
              else Right(())
          yield changes
          SourceCollection.Updated(entry.id, result)
        }
      }

    def set(id: SourceCollection.Id, fields: Vector[SourceCollection.Field]): Either[Spi.Failure, Unit] =
      for
        number <- Calibre.number(id)
        _ <- CalibreMetadata.fields(fields)
        _ <- writeReady
        _ <- existing(number)
        _ <- written(number, fields)
      yield ()

    private def book(id: SourceCollection.Id): Either[Spi.Failure, Option[Calibre.Book]] =
      Calibre.number(id) match
        case Left(_)       => Right(None)
        case Right(number) =>
          read(SourceCollection.Query(None, Some(SourceCollection.Limit(1))), Some(number))
            .map(_.find(_.item.id == number))

    private def existing(id: SourceCollection.Id): Either[Spi.Failure, Calibre.Book] =
      book(id).flatMap(_.toRight(Spi.Failure.NotFound))

    private def read(
        query: SourceCollection.Query,
        id: Option[SourceCollection.Id]
    ): Either[Spi.Failure, Vector[Calibre.Book]] =
      for
        _ <- Either.cond(!query.limit.exists(_.plain <= 0), (), Calibre.invalid("limit"))
        _ <- reach
        found <- machine(query, id) match
          case Right(found)                                             => Right(found)
          case Left(Spi.Failure.Broken(Spi.Failure.Breakage.Ungranted)) =>
            Left(Spi.Failure.Broken(Spi.Failure.Breakage.Ungranted))
          case Left(_) =>
            processes
              .run(
                Processes.Tool("sqlite3"),
                Vector(
                  Processes.Argument("-readonly"),
                  Processes.Argument("-json"),
                  library.absolute(Files.Path("metadata.db")),
                  Calibre.sql(query, id, limits.limit(query))
                )
              )
              .flatMap(Calibre.output)
              .flatMap(Calibre.books(_, Calibre.Encoding.Sqlite))
      yield found

    private def machine(
        query: SourceCollection.Query,
        id: Option[SourceCollection.Id]
    ): Either[Spi.Failure, Vector[Calibre.Book]] =
      val text = id.map(number => s"id:${number.plain}").orElse(query.text.map(_.plain))
      val limit = limits.limit(query).plain
      command(
        Vector("list") ++ arguments ++ Vector(
          "--for-machine",
          "--fields",
          "id,title,authors,pubdate,publisher,tags,comments,identifiers,formats,cover",
          "--limit",
          limit.toString
        ) ++ text.toVector.flatMap(value => Vector("--search", value))
      ).flatMap(Calibre.books(_, Calibre.Encoding.Machine))

    private def fetched(path: Calibre.Book.Path): Either[Spi.Failure, SourceFetcher.File] =
      for
        relative <- library.relative(path)
        bytes <- files.read(Calibre.root, relative)
      yield SourceFetcher.File(
        SourceFetcher.File.Source("calibre"),
        None,
        SourceFetcher.File.Bytes.of(bytes.plain),
        Calibre.extension(path),
        None
      )

    private def writeReady: Either[Spi.Failure, Unit] =
      Either
        .cond(writable, (), Spi.Failure.Refused(Spi.Failure.Reason("write-back")))
        .flatMap(_ => reach)
        .flatMap(_ =>
          machine(SourceCollection.Query(None, Some(SourceCollection.Limit(1))), None).map((_: Vector[Book]) => ())
        )

    private def staged[A](
        file: SourceFetcher.File
    )(use: Files.Staged => Either[Spi.Failure, A]): Either[Spi.Failure, A] =
      Calibre
        .supported(file)
        .flatMap(extension =>
          files
            .staged(Calibre.root, Files.Path.of(s"input.${extension.plain}"), Files.Content.of(file.bytes.plain))(use)
        )

    private def written(id: SourceCollection.Id, fields: Vector[SourceCollection.Field]): Either[Spi.Failure, Unit] =
      if fields.isEmpty then Right(())
      else
        command(
          Vector("set_metadata") ++ arguments ++ Vector(id.plain) ++ fields.flatMap(field =>
            Vector("--field", s"${field.name.plain}:${field.value.plain}")
          )
        ).map(_ => ())

    private def command(arguments: Vector[String]): Either[Spi.Failure, Processes.Ran.Output] =
      processes.run(Processes.Tool("calibredb"), arguments.map(Processes.Argument.of)).flatMap(Calibre.output)

    private def arguments: Vector[String] = Vector("--with-library", library.plain)

  final class Plugin extends Spi:
    def info: Spi.Info = Spi.Info(Spi.Info.Id("calibre"), Spi.Info.Version("0.1.0"), Spi.Spi.current)

    def register(settings: Settings, context: Spi.Context): Either[Spi.Failure, Unit] =
      for
        library <- settings.text(Settings.Key("library-path"))
        all <- settings.number(Settings.Key("all-limit")).flatMap(_.toRight(invalid("all-limit")))
        search <- settings.number(Settings.Key("search-limit")).flatMap(_.toRight(invalid("search-limit")))
        _ <- Either.cond(
          all.plain > 0 && all.plain.isValidInt && search.plain > 0 && search.plain.isValidInt,
          (),
          invalid("limit")
        )
        writable <- settings.flag(Settings.Key("write-back"))
        _ <- library match
          case None       => Right(())
          case Some(path) =>
            for
              directory <- Calibre.Library.read(path)
              _ <- context.sourceCollections.add(
                Registry.Id("calibre"),
                Collection(
                  directory,
                  writable.exists(_.plain),
                  Limits(
                    all = SourceCollection.Limit.of(all.plain.toInt),
                    search = SourceCollection.Limit.of(search.plain.toInt)
                  ),
                  context.files,
                  context.processes
                )
              )
            yield ()
      yield ()
