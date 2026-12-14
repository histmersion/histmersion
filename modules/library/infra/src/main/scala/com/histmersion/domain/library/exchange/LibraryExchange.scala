package com.histmersion
package domain.library.exchange

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.acquisition.{Assessment, AssessmentService}
import domain.library.citations.Edge
import domain.library.citations.exchange.CitationExchange
import domain.library.citations.stored.KindWord
import domain.library.data.LibraryProtocol
import domain.library.findings.exchange.FindingExchange
import domain.library.sources.{Body, Source}
import domain.library.sources.exchange.SourceExchange
import domain.library.stored.StoredNotices
import domain.library.stored.exchange.{FindingLine, LibraryLine, SourceLine}
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Entry, Kind}
import util.data.registry.Contribution
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import io.github.iltotore.iron.constraint.any.Pure

import java.util.{Locale, UUID}
import java.util.concurrent.atomic.AtomicBoolean

import scala.util.Try

final class LibraryExchange private (
    reader: LibraryExchange.Reader,
    sources: SourceExchange,
    findings: FindingExchange,
    citations: CitationExchange,
    assessments: AssessmentService,
    originals: Files,
    codec: Bundle.Codec,
    pageSize: Bundle.PageSize,
    chunk: Bundle.Chunk
) extends Carried:
  import LibraryExchange.{Limit, Number, Text}

  def owner: Contribution.Owner = LibraryProtocol.contribution.owner
  def entries: Vector[Entry] = LibraryProtocol.contribution.carried

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] =
    entries
      .foldLeft[Either[Problems, Option[Bundle.Time]]](Right(None)) { (done, entry) =>
        done.flatMap { previous =>
          var after = Option.empty[Bundle.Cursor]
          var ended = false
          var latest = previous
          var result: Either[Problems, Unit] = Right(())
          while !ended && result.isRight do
            result = page(entry.name, scope, after, pageSize).map { found =>
              found.rows.foreach { row =>
                val clock = readFromString[LibraryLine.Clock](Text.raw(row.payload))
                latest = (latest.toVector ++ clock.latest).maxOption
              }
              after = found.next
              ended = found.next.isEmpty
            }
          result.map(_ => latest)
        }
      }
      .map(Carried.Metadata(_, None))

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    if entry == Kind.Source.entry then
      for
        cursor <- Text.uid(after)
        captured <- reader.snapshot {
          sources.sources(scope, cursor, size).flatMap { selected =>
            selected.foldLeft[Either[Problems, Vector[(Source, Option[Body.Text], Vector[Source.Isbn])]]](
              Right(Vector.empty)
            ) { (done, source) =>
              for
                found <- done
                scan <- sources.scan(source.citekey)
                isbns <- sources.isbns(source.uid)
              yield found :+ (source, scan, isbns)
            }
          }
        }
        rows <- captured.foldLeft[Either[Problems, Vector[Bundle.Row]]](Right(Vector.empty)) {
          (done: Either[Problems, Vector[Bundle.Row]], value: (Source, Option[Body.Text], Vector[Source.Isbn])) =>
            val (source, body, isbns) = value
            for
              found <- done
              original <- Text.original(source.sha256)
              file <- original.fold[Either[Problems, Option[(Key, Files.Stat)]]](Right(None))(digest =>
                originalFile(digest)
                  .flatMap(_.toRight(NonEmptyVector.one(Bundle.Refused.MissingBlob(digest))))
                  .map(Some(_))
              )
            yield
              val bytes: Option[Vector[Byte]] = body.map(Text.body)
              val bodyDigest = bytes.map(codec.sha256)
              val line = SourceLine.of(
                source,
                body = bodyDigest,
                original = original,
                file.flatMap(value => Text.extension(value._1)),
                isbns
              )
              val blobs = bytes.toVector
                .map(value => Bundle.Blob(codec.sha256(value), Text.size(value.size.toLong))) ++
                original.zip(file).map((digest, value) => Bundle.Blob(digest, Text.size(Number.count(value._2.size))))
              found :+ Bundle.Row(Text.cursor(source.uid), Text.payload(writeToString(line)), blobs)
        }
      yield paged(rows, size)
    else if entry == Kind.Finding.entry then
      for
        cursor <- Text.uid(after)
        rows <- reader.snapshot {
          for
            selected <- findings.findings(scope, cursor, size)
            known <- sources.known(selected.map(_.citekey).toSet)
            rows <- selected.foldLeft[Either[Problems, Vector[Bundle.Row]]](Right(Vector.empty)) { (done, finding) =>
              for
                found <- done
                source <- known
                  .get(finding.citekey)
                  .toRight(NonEmptyVector.one(Source.Problem.Missing(finding.citekey)))
              yield found :+ Bundle.Row(
                Text.cursor(finding.uid),
                Text.payload(writeToString(FindingLine.of(finding, source.uid))),
                Vector.empty
              )
            }
          yield rows
        }
      yield paged(rows, size)
    else if entry == Entry.Name("entities/aliases.ndjson") then
      Text.alias(after).flatMap { cursor =>
        reader.snapshot {
          sources.aliases(scope, cursor, size).map { aliases =>
            paged(
              aliases.map(alias =>
                Bundle.Row(
                  Text.named(alias.value.former),
                  Text.payload(writeToString(LibraryLine.Alias.of(alias))),
                  Vector.empty
                )
              ),
              size
            )
          }
        }
      }
    else if Set(
        Entry.Name("entities/edges.ndjson"),
        Entry.Name("entities/unresolved-edges.ndjson"),
        Entry.Name("entities/assessments.ndjson")
      )(entry)
    then related(entry, scope, after, size)
    else refused(Bundle.Refused.UnexpectedEntry(entry))

  private def related(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    Text.uid(after).flatMap { starting =>
      reader.snapshot {
        var at = starting
        var include = starting.nonEmpty
        var rows = Vector.empty[Bundle.Row]
        var ended = false
        var result: Either[Problems, Unit] = Right(())
        val sourceScope = if entry == Entry.Name("entities/assessments.ndjson") then Bundle.Scope(None) else scope
        while !ended && rows.size <= Limit.count(size) && result.isRight do
          val selected = if include then sources.source(at.get).map(_.toVector)
          else sources.sources(sourceScope, at, Bundle.PageSize(1))
          include = false
          result = selected.flatMap {
            case Vector() => ended = true; Right(())
            case selected =>
              val source = selected.head
              at = Some(source.uid)
              relatedRows(entry, scope, source).map { found =>
                rows ++= found.filter(row => after.forall(Bundle.Cursor.codepoint.lt(_, row.cursor)))
              }
          }
        result.map { _ =>
          val selected = Bundle.PageSize.first(size, rows)
          Bundle.Page(
            selected,
            Option.when(!ended || selected.size < rows.size)(selected.lastOption.map(_.cursor)).flatten
          )
        }
      }
    }

  private def relatedRows(entry: Entry.Name, scope: Bundle.Scope, source: Source)(using
      ReadTx
  ): Either[Problems, Vector[Bundle.Row]] =
    if entry == Entry.Name("entities/assessments.ndjson") then
      assessments
        .carried(source)
        .map(_.toVector.flatMap { recorded =>
          val record = recorded.record
          val line = LibraryLine.Checked(
            source.uid,
            recorded.checked,
            record.retracted == Assessment.Flag.Flagged,
            readFromString[StoredNotices](StoredNotices.written(record.notices, record.updates)),
            record.citedBy,
            record.influential,
            record.verdict.wire
          )
          Bundle.Time.newer(
            Bundle.Row(Text.cursor(source.uid), Text.payload(writeToString(line)), Vector.empty),
            Bundle.Time.lift.carried(recorded.checked),
            scope.since
          )
        })
    else
      citations.wired(source.citekey).flatMap { wired =>
        if entry == Entry.Name("entities/unresolved-edges.ndjson") then
          Right(
            wired.parked
              .map { edge =>
                val line = LibraryLine.Unresolved.of(edge, source.uid)
                Bundle.Row(
                  Text.related(source.uid, target = Text.edge(edge.to), kind = Text.kind(KindWord.of(edge.kind))),
                  Text.payload(writeToString(line)),
                  Vector.empty
                )
              }
              .sortBy(_.cursor)(using Bundle.Cursor.codepoint)
          )
        else
          sources.known(wired.resolved.map(_.to).toSet).flatMap { known =>
            wired.resolved
              .foldLeft[Either[Problems, Vector[Bundle.Row]]](Right(Vector.empty)) { (done, edge) =>
                for
                  found <- done
                  target <- known.get(edge.to).toRight(NonEmptyVector.one(Source.Problem.Missing(edge.to)))
                yield found :+ Bundle.Row(
                  Text.related(source.uid, target = Text.id(target.uid), kind = Text.kind(KindWord.of(edge.kind))),
                  Text.payload(writeToString(LibraryLine.Resolved.of(edge, source = source.uid, target = target.uid))),
                  Vector.empty
                )
              }
              .map(_.sortBy(_.cursor)(using Bundle.Cursor.codepoint))
          }
      }

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    try
      if entry.record.contains(Kind.Source) then
        val row = readFromString[SourceLine](Text.raw(payload))
        row
          .model(line)
          .map(_ =>
            Bundle.References(
              Some(Bundle.Uid.lift.carried(row.uid)),
              Vector.empty,
              row.bodySha256.toVector ++ row.originalSha256
            )
          )
      else if entry.record.contains(Kind.Finding) then
        val row = readFromString[FindingLine](Text.raw(payload))
        row
          .checked(line)
          .map(_ =>
            Bundle.References(
              Some(Bundle.Uid.lift.carried(row.uid)),
              Vector(Bundle.Uid.lift.carried(row.sourceUid)),
              Vector.empty
            )
          )
      else if entry.name == Entry.Name("entities/aliases.ndjson") then
        val row = readFromString[LibraryLine.Alias](Text.raw(payload))
        Right(Bundle.References(None, Vector(Bundle.Uid.lift.carried(row.sourceUid)), Vector.empty))
      else if entry.name == Entry.Name("entities/edges.ndjson") then
        val row = readFromString[LibraryLine.Resolved](Text.raw(payload))
        if row.kind.kind.isEmpty then refused(Bundle.Refused.InvalidRecord(entry.name, line))
        else
          Right(
            Bundle.References(
              None,
              Vector(Bundle.Uid.lift.carried(row.srcUid), Bundle.Uid.lift.carried(row.dstUid)),
              Vector.empty
            )
          )
      else if entry.name == Entry.Name("entities/unresolved-edges.ndjson") then
        val row = readFromString[LibraryLine.Unresolved](Text.raw(payload))
        if row.kind.kind.isEmpty then refused(Bundle.Refused.InvalidRecord(entry.name, line))
        else Right(Bundle.References(None, Vector(Bundle.Uid.lift.carried(row.srcUid)), Vector.empty))
      else if entry.name == Entry.Name("entities/assessments.ndjson") then
        val row = readFromString[LibraryLine.Checked](Text.raw(payload))
        Right(Bundle.References(None, Vector(Bundle.Uid.lift.carried(row.sourceUid)), Vector.empty))
      else refused(Bundle.Refused.UnexpectedEntry(entry.name))
    catch case _: JsonReaderException => refused(Bundle.Refused.InvalidRecord(entry.name, line))

  private def paged(rows: Vector[Bundle.Row], size: Bundle.PageSize): Bundle.Page =
    Bundle.Page(
      rows,
      Option.when(rows.nonEmpty && rows.size == Limit.count(size))(rows.last.cursor)
    )

  private def originalFile(digest: Bundle.Digest): Either[Problems, Option[(Key, Files.Stat)]] =
    originals.list(Key.Root).flatMap { names =>
      names
        .filter(key => originals.plain(key) && Text.matches(digest, key) && Text.extension(key).nonEmpty)
        .sorted
        .headOption match
        case None      => Right(None)
        case Some(key) => originals.stat(key).map(_.map(key -> _))
    }

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    originalFile(blob.sha256).flatMap {
      case Some((key, stat)) if Text.size(Number.count(stat.size)) == blob.bytes =>
        originals.chunks(key, Files.Count.lift.carried(Number.of(Limit.chunk(chunk).toLong))).flatMap { chunks =>
          work(new Bundle.Input:
            def next(): Either[Problems, Option[Vector[Byte]]] =
              chunks.next().map(_.map(_.toBytes.toVector))).map(Some(_))
        }
      case _ =>
        var after = Option.empty[Id[Record]]
        var ended = false
        var found = Option.empty[Vector[Byte]]
        var result: Either[Problems, Unit] = Right(())
        while !ended && found.isEmpty && result.isRight do
          result = reader
            .snapshot {
              sources.sources(Bundle.Scope(None), after, Bundle.PageSize(1)).flatMap { (selected: Vector[Source]) =>
                selected.headOption match
                  case None         => Right(None)
                  case Some(source) =>
                    after = Some(source.uid)
                    sources.scan(source.citekey).map(Some(_))
              }
            }
            .map {
              case None       => ended = true
              case Some(scan) =>
                found = scan
                  .map(Text.body)
                  .filter(bytes => codec.sha256(bytes) == blob.sha256 && Text.size(bytes.size.toLong) == blob.bytes)
            }
        result.flatMap { _ =>
          found match
            case None        => Right(None)
            case Some(bytes) =>
              val read = AtomicBoolean(false)
              work(new Bundle.Input:
                def next(): Either[Problems, Option[Vector[Byte]]] = Right(Option.when(!read.getAndSet(true))(bytes)))
                .map(Some(_))
        }
    }

  private def refused[A](problem: Bundle.Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

object LibraryExchange:
  private trait Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A]

  def apply(
      transactor: Transactor,
      sources: SourceExchange,
      findings: FindingExchange,
      citations: CitationExchange,
      assessments: AssessmentService,
      originals: Files,
      codec: Bundle.Codec,
      pageSize: Bundle.PageSize,
      chunk: Bundle.Chunk
  ): LibraryExchange^ =
    new LibraryExchange(
      Reader.Database(transactor),
      sources,
      findings,
      citations,
      assessments,
      originals,
      codec,
      pageSize,
      chunk
    )

  def inMemory(
      state: SharedState[LibraryState],
      assessments: AssessmentService,
      originals: Files,
      codec: Bundle.Codec,
      pageSize: Bundle.PageSize,
      chunk: Bundle.Chunk
  ): LibraryExchange^ =
    new LibraryExchange(
      Reader.Memory(),
      SourceExchange.InMemory(state),
      FindingExchange.InMemory(state),
      CitationExchange.InMemory(state),
      assessments,
      originals,
      codec,
      pageSize,
      chunk
    )

  private object Reader:
    final class Database(transactor: Transactor) extends Reader:
      def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = transactor.snapshot(work)
    final class Memory extends Reader:
      def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = work(using new ReadTx {})

  private object Text extends Newtype[String, Pure]:
    def raw(payload: Bundle.Payload): String = unwrap(lift.carried(payload))
    def payload(text: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(text))
    def body(text: Body.Text): Vector[Byte] = Content.utf8(unwrap(lift.carried(text))).toBytes.toVector
    def id(uid: Id[Record]): String = uid.toString
    def cursor(uid: Id[Record]): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(id(uid)))
    def named(key: Citekey): Bundle.Cursor = Bundle.Cursor.lift.carried(key)
    def alias(cursor: Option[Bundle.Cursor]): Either[Problems, Option[Citekey]] = cursor match
      case None        => Right(None)
      case Some(value) =>
        Citekey.lift
          .parsed(lift.carried(value))
          .map(Some(_))
          .left
          .map(_ => NonEmptyVector.one(Bundle.Refused.InvalidPage))
    def uid(cursor: Option[Bundle.Cursor]): Either[Problems, Option[Id[Record]]] = cursor match
      case None        => Right(None)
      case Some(value) =>
        Try(UUID.fromString(unwrap(lift.carried(value)).take(36))).toOption
          .map(Id.of[Record])
          .map(Some(_))
          .toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
    def related(uid: Id[Record], target: String, kind: String): Bundle.Cursor =
      Bundle.Cursor.lift.carried(carry(id(uid) + "|" + target + "\u0000" + kind))
    def edge(name: Edge.Name): String = unwrap(lift.carried(name))
    def kind(word: KindWord): String = unwrap(lift.carried(word))
    def original(hash: Option[Source.Sha256]): Either[Problems, Option[Bundle.Digest]] = hash match
      case None        => Right(None)
      case Some(value) =>
        val normalized = unwrap(lift.carried(value)).trim.toLowerCase(Locale.ROOT)
        if normalized.isEmpty then Right(None)
        else
          Bundle.Digest.lift
            .parsed(carry(normalized))
            .map(Some(_))
            .left
            .map(_ => NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Source.entry, Bundle.File.Lines(1))))
    def extension(key: Key): Option[String] = unwrap(lift.carried(key.name)).split('.').lastOption.filter(_.nonEmpty)
    def matches(digest: Bundle.Digest, key: Key): Boolean =
      unwrap(lift.carried(key)).startsWith(unwrap(lift.carried(digest)) + ".")
    def size(bytes: Long): Bundle.Bytes = Bundle.Bytes.lift
      .parsed(Number.of(bytes))
      .fold(refusal => throw IllegalStateException(refusal.toString), identity)

  private object Number extends Newtype[Long, Pure]:
    def of(value: Long): T = carry(value)
    def count(value: Files.Count): Long = unwrap(lift.carried(value))

  private object Limit extends Newtype[Int, Pure]:
    def count(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
    def chunk(value: Bundle.Chunk): Int = unwrap(lift.carried(value))
