package com.histmersion
package domain.library.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryPlan, LibraryState}
import domain.library.acquisition.{Assessment, AssessmentService}
import domain.library.citations.Edge
import domain.library.citations.exchange.CitationExchange
import domain.library.citations.stored.KindWord
import domain.library.data.LibraryProtocol
import domain.library.findings.Finding
import domain.library.findings.exchange.FindingExchange
import domain.library.sources.{Body, Source}
import domain.library.sources.exchange.SourceExchange
import domain.library.stored.StoredNotices
import domain.library.stored.exchange.{FindingLine, LibraryLine, SourceLine}
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Carried,
  Diff3,
  Entry,
  Kind,
  MergePlanner,
  MinHash,
  PlanMerge,
  PlanQuestions,
  PlanRelabels,
  PlanRules,
  PlanRun
}
import util.data.registry.Contribution
import util.database.SharedState
import util.database.stored.StoredCreator
import util.identity.Record
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.{Instant, ZoneOffset}
import java.time.format.DateTimeFormatter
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
    chunk: Bundle.Chunk,
    bodyLength: Body.Length
) extends Carried.Planned:
  import LibraryExchange.{Limit, Number, Text}

  def owner: Contribution.Owner = LibraryProtocol.contribution.owner
  def entries: Vector[Entry] = LibraryProtocol.contribution.carried

  override def texts(request: MergePlanner.Request): Either[Problems, Set[Bundle.Digest]] =
    LibraryExchange.read[SourceLine](request, Kind.Source.entry, codec).map(_.flatMap(_.bodySha256).toSet)

  def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] = reader.snapshot {
    val scope = Bundle.Scope(None)
    var at = Option.empty[Id[Record]]
    var captured = Vector.empty[LibraryExchange.Captured.Scanned]
    var ended = false
    val digests = sources.scanned
    var status: Either[Problems, Unit] = digests.map(_ => ())
    while !ended && status.isRight do
      status = sources.sources(scope, at, pageSize).flatMap { selected =>
        selected
          .foldLeft[Either[Problems, Unit]](Right(())) { (done, source) =>
            for
              _ <- done
              scanned <- digests
              isbns <- sources.isbns(source.uid)
              wired <- citations.wired(source.citekey)
            yield captured :+= LibraryExchange.Captured.Scanned(source, scanned.get(source.citekey), isbns, wired)
          }
          .map { _ =>
            at = selected.lastOption.map(_.uid)
            ended = selected.size < Limit.count(pageSize)
          }
      }
    var found = Vector.empty[Finding]
    at = None
    ended = false
    while !ended && status.isRight do
      status = findings.findings(scope, at, pageSize).map { selected =>
        found ++= selected
        at = selected.lastOption.map(_.uid)
        ended = selected.size < Limit.count(pageSize)
      }
    var old = Vector.empty[SourceExchange.Alias]
    var after = Option.empty[Citekey]
    ended = false
    while !ended && status.isRight do
      status = sources.aliases(scope, after, pageSize).map { selected =>
        old ++= selected
        after = selected.lastOption.map(_.value.former)
        ended = selected.size < Limit.count(pageSize)
      }
    status.map(_ => LibraryExchange.Captured(captured, found, old))
  }

  def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun] =
    detached match
      case captured: LibraryExchange.Captured =>
        val hashed = captured.sources.map(row => row -> row.digest)
        val texts = new LibraryExchange.Bodies:
          def of(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]] =
            val wanted = hashed.collect { case (row, Some(digest)) if digests(digest) => row.value.citekey -> digest }
            if wanted.isEmpty then Right(Map.empty)
            else
              reader.snapshot(sources.scans(wanted.map(_._1).toSet)).flatMap { found =>
                wanted.foldLeft[Either[Problems, Map[Bundle.Digest, Diff3.Text]]](Right(Map.empty)) { (done, pair) =>
                  done.flatMap(kept =>
                    found
                      .get(pair._1)
                      .filter(body => codec.sha256(Text.body(body)) == pair._2)
                      .toRight(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
                      .map(body => kept + (pair._2 -> Diff3.Text.lift.carried(body)))
                  )
                }
              }
        val existing =
          hashed.foldLeft[Either[Problems, Vector[SourceLine]]](Right(Vector.empty)) { (done, scanned) =>
            val (row, digest) = scanned
            for
              found <- done
              original <- Text.original(row.value.sha256)
              file <- original.fold[Either[Problems, Option[(Key, Files.Stat)]]](Right(None))(originalFile)
            yield found :+ SourceLine.of(
              row.value,
              body = digest,
              original = original,
              file.flatMap(value => Text.extension(value._1)),
              row.isbns
            )
          }
        for
          localSources <- existing
          localFindings <- captured.findings.foldLeft[Either[Problems, Vector[FindingLine]]](Right(Vector.empty)) {
            (done, row) =>
              for
                found <- done
                source <- localSources
                  .find(_.citekey == row.citekey)
                  .map(_.uid)
                  .toRight(NonEmptyVector.one(Source.Problem.Missing(row.citekey)))
              yield found :+ FindingLine.of(row, source)
          }
          localCitations <- captured.sources
            .foldLeft[Either[Problems, Vector[LibraryPlan.Citation]]](Right(Vector.empty)) { (done, row) =>
              row.wired.resolved
                .foldLeft(done) { (done, edge) =>
                  for
                    found <- done
                    target <- localSources
                      .find(_.citekey == edge.to)
                      .toRight(NonEmptyVector.one(Source.Problem.Missing(edge.to)))
                  yield found :+ LibraryPlan.Citation(
                    row.value.uid,
                    LibraryPlan.Citation.Target.Record(target.uid),
                    LibraryPlan.Citation.Kind.lift.carried(KindWord.of(edge.kind))
                  )
                }
                .map(
                  _ ++ row.wired.parked.map(edge =>
                    LibraryPlan.Citation(
                      row.value.uid,
                      LibraryPlan.Citation.Target.Name(edge.to),
                      LibraryPlan.Citation.Kind.lift.carried(KindWord.of(edge.kind))
                    )
                  )
                )
            }
          run <- LibraryExchange.planned(
            request,
            LibraryExchange.Snapshot(
              localSources,
              localFindings,
              captured.aliases.map(LibraryLine.Alias.of),
              Map.empty,
              citations = localCitations
            ),
            codec,
            bodyLength,
            texts
          )
        yield run
      case _ => refused(Bundle.Refused.ConcurrentSnapshot)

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
              file <- original.fold[Either[Problems, Option[(Key, Files.Stat)]]](Right(None))(originalFile)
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
    else if entry == Entry.Name("entities/assessments.ndjson") then
      Text.uid(after).flatMap { starting =>
        reader.snapshot(assessments.changed(scope.since, starting, size)).map { found =>
          val rows = found.map((uid, recorded, creator) => assessmentRow(uid, recorded, creator))
          Bundle.Page(rows, Option.when(rows.size == Limit.count(size))(rows.lastOption.map(_.cursor)).flatten)
        }
      }
    else if Set(Entry.Name("entities/edges.ndjson"), Entry.Name("entities/unresolved-edges.ndjson"))(entry) then
      related(entry, scope, after, size)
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
        while !ended && rows.size <= Limit.count(size) && result.isRight do
          val selected = if include then sources.source(at.get).map(_.toVector)
          else sources.sources(scope, at, Bundle.PageSize(1))
          include = false
          result = selected.flatMap {
            case Vector()           => ended = true; Right(())
            case Vector(source, _*) =>
              at = Some(source.uid)
              relatedRows(entry, source).map { found =>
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

  private def assessmentRow(uid: Id[Record], recorded: Assessment.Recorded, creator: Creator): Bundle.Row =
    val record = recorded.record
    val line = LibraryLine.Checked(
      uid,
      recorded.checked,
      record.retracted == Assessment.Flag.Flagged,
      readFromString[StoredNotices](StoredNotices.written(record.notices, record.updates)),
      record.citedBy,
      record.influential,
      record.verdict.wire,
      Some(StoredCreator.of(creator))
    )
    Bundle.Row(Text.cursor(uid), Text.payload(writeToString(line)), Vector.empty)

  private def relatedRows(entry: Entry.Name, source: Source)(using
      ReadTx
  ): Either[Problems, Vector[Bundle.Row]] =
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
              row.bodySha256.toVector ++ row.carriedOriginal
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
            def next(): Either[Problems, Option[Bundle.Part]] =
              chunks.next().map(_.map(content => Bundle.Part.of(IArray.wrapByteIArray(content.toBytes))))).map(Some(_))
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
                def next(): Either[Problems, Option[Bundle.Part]] =
                  Right(Option.when(!read.getAndSet(true))(Bundle.Part.from(bytes))))
                .map(Some(_))
        }
    }

  private def refused[A](problem: Bundle.Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

object LibraryExchange:
  final case class Snapshot(
      sources: Vector[SourceLine],
      findings: Vector[FindingLine],
      aliases: Vector[LibraryLine.Alias],
      bodies: Map[Bundle.Digest, Diff3.Text],
      citations: Vector[LibraryPlan.Citation] = Vector.empty
  )

  trait Bodies:
    def of(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]]

  object Bodies:
    def none: Bodies = new Bodies:
      def of(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]] =
        val _ = digests
        Right(Map.empty)

  def planned(
      request: MergePlanner.Request,
      snapshot: Snapshot,
      codec: Bundle.Codec,
      bodyLength: Body.Length,
      local: Bodies^
  ): Either[Problems, PlanRun] =
    for
      incomingSources <- read[SourceLine](request, Kind.Source.entry, codec)
      incomingFindings <- read[FindingLine](request, Kind.Finding.entry, codec)
      incomingAliases <- read[LibraryLine.Alias](request, Entry.Name("entities/aliases.ndjson"), codec)
      resolved <- read[LibraryLine.Resolved](request, Entry.Name("entities/edges.ndjson"), codec)
      parked <- read[LibraryLine.Unresolved](request, Entry.Name("entities/unresolved-edges.ndjson"), codec)
      references <- (resolved.map(row =>
        LibraryPlan.Citation(
          row.srcUid,
          LibraryPlan.Citation.Target.Record(row.dstUid),
          LibraryPlan.Citation.Kind.lift.carried(row.kind)
        )
      ) ++
        parked.map(row =>
          LibraryPlan.Citation(
            row.srcUid,
            LibraryPlan.Citation.Target.Name(row.dst),
            LibraryPlan.Citation.Kind.lift.carried(row.kind)
          )
        ))
        .foldLeft[Either[Problems, Vector[LibraryPlan.Citation]]](Right(Vector.empty)) { (done, reference) =>
          val name = reference.target match
            case LibraryPlan.Citation.Target.Record(_) => Entry.Name("entities/edges.ndjson")
            case LibraryPlan.Citation.Target.Name(_)   => Entry.Name("entities/unresolved-edges.ndjson")
          for
            found <- done
            _ <- KindWord.lift
              .carried(reference.kind)
              .kind
              .toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, Bundle.File.Lines(1))))
          yield found :+ reference
        }
      encoding = Encoding(codec, snapshot.sources ++ incomingSources, snapshot.findings ++ incomingFindings)
      related <- request.entries
        .filter(entry =>
          Set(
            Entry.Name("entities/assessments.ndjson")
          )(entry.name)
        )
        .foldLeft[Either[Problems, Vector[PlanMerge.Entry]]](Right(Vector.empty)) { (done, entry) =>
          for found <- done; next <- encoding.related(entry, Map.empty) yield found :+ next
        }
      locals <- snapshot.sources.foldLeft[Either[Problems, Vector[Source.Matcher.Candidate]]](Right(Vector.empty)) {
        (done, row) =>
          for
            found <- done
            next <- encoding.candidate(row, snapshot.aliases.filter(_.sourceUid == row.uid).map(_.alias).toSet)
          yield found :+ next
      }
      foreign <- incomingSources.foldLeft[Either[Problems, Vector[Source.Matcher.Candidate]]](Right(Vector.empty)) {
        (done, row) =>
          for
            found <- done
            next <- encoding.candidate(row, incomingAliases.filter(_.sourceUid == row.uid).map(_.alias).toSet)
          yield found :+ next
      }
      keys = (locals ++ foreign).map(value => value.value.uid -> value.value.citekey).toMap
      localFindings <- snapshot.findings.foldLeft[Either[Problems, Vector[LibraryPlan.Found]]](Right(Vector.empty)) {
        (done, row) =>
          for found <- done; next <- encoding.found(row, keys) yield found :+ next
      }
      foreignFindings <- incomingFindings.foldLeft[Either[Problems, Vector[LibraryPlan.Found]]](Right(Vector.empty)) {
        (done, row) =>
          for found <- done; next <- encoding.found(row, keys) yield found :+ next
      }
      localByUid = locals.map(value => value.value.uid -> value).toMap
      compared = Source.Matcher.sketchesWanted(right = foreign, left = locals) ++ foreign.flatMap(_.body) ++
        foreign.flatMap(offered => localByUid.get(offered.value.uid).flatMap(_.body))
      loaded <- local.of(compared -- request.bodies.keySet -- snapshot.bodies.keySet)
    yield
      val wanted = (locals ++ foreign).flatMap(_.body).toSet
      val bodies = request.bodies ++ snapshot.bodies ++ loaded
      LibraryPlan(
        LibraryPlan.Sides(right = foreign, left = locals),
        LibraryPlan.Sides(right = foreignFindings, left = localFindings),
        request.settings,
        request.editions,
        bodies
          .filter((digest, _) => compared(digest))
          .view
          .mapValues(body =>
            MinHash.Text.sketch(
              MinHash.Text.lift.carried(body),
              request.settings.minhashSize,
              MinHash.Shingle(5),
              request.settings.minhashSeed
            )
          )
          .toMap,
        bodies,
        encoding,
        aliases = incomingAliases.map(value =>
          value
            .into[LibraryPlan.Alias]
            .withFieldRenamed(_.alias, _.former)
            .withFieldRenamed(_.sourceUid, _.uid)
            .withFieldComputed(_.foreign, _.sourceUid)
            .withFieldRenamed(_.createdAt, _.created)
            .transform
        ),
        rawSources = foreign,
        citations = LibraryPlan.Sides(right = references, left = snapshot.citations),
        related = related,
        fragments = bodies
          .filter((digest, _) => wanted(digest) && compared(digest))
          .view
          .mapValues(body =>
            bodyLength.positive.toVector.flatMap(size =>
              Body.cut(Body.Text.lift.carried(body), size).chunks.map(chunk => Diff3.Text.lift.carried(chunk.text))
            )
          )
          .toMap
      )

  final private case class Captured(
      sources: Vector[Captured.Scanned],
      findings: Vector[Finding],
      aliases: Vector[SourceExchange.Alias]
  ) extends PlanRules.Detached

  private object Captured:
    final case class Scanned(
        value: Source,
        digest: Option[Bundle.Digest],
        isbns: Vector[Source.Isbn],
        wired: Edge.Wired
    )

  private def read[A: JsonValueCodec](
      request: MergePlanner.Request,
      name: Entry.Name,
      codec: Bundle.Codec
  ): Either[Problems, Vector[A]] =
    request.entries
      .filter(_.name == name)
      .zipWithIndex
      .foldLeft[Either[Problems, Vector[A]]](Right(Vector.empty)) { (done, row) =>
        val (entry, index) = row
        for
          found <- done
          line <- Limit.line(index + 1)
          _ <- codec.checked(LibraryProtocol.contribution.carried.find(_.name == entry.name).get, entry.payload, line)
          value <-
            try Right(readFromString[A](Text.raw(entry.payload)))
            catch
              case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
        yield found :+ value
      }

  final private case class Encoding(
      codec: Bundle.Codec,
      templates: Vector[SourceLine],
      findingTemplates: Vector[FindingLine]
  ) extends LibraryPlan.Encoding:
    def citation(value: LibraryPlan.Citation): Either[Problems, PlanMerge.Entry] =
      val (name, payload) = value.target match
        case LibraryPlan.Citation.Target.Record(uid) =>
          Entry.Name("entities/edges.ndjson") -> Text.payload(
            writeToString(LibraryLine.Resolved(value.source, uid, KindWord.lift.carried(value.kind)))
          )
        case LibraryPlan.Citation.Target.Name(target) =>
          Entry.Name("entities/unresolved-edges.ndjson") -> Text.payload(
            writeToString(LibraryLine.Unresolved(value.source, target, KindWord.lift.carried(value.kind)))
          )
      val definition = LibraryProtocol.contribution.carried.find(_.name == name).get
      codec.stamped(definition, payload, Bundle.File.Lines(1)).map(PlanMerge.Entry(name, _))
    private def entry(kind: Kind): Entry = LibraryProtocol.contribution.carried.find(_.record.contains(kind)).get
    def removed(alias: LibraryPlan.Alias, at: Bundle.Time): PlanQuestions.Text = Text.removed(alias, at)
    def related(
        value: PlanMerge.Entry,
        mapped: Map[Id[Record], Id[Record]]
    ): Either[Problems, PlanMerge.Entry] =
      def uid(value: Id[Record]): Id[Record] = mapped.getOrElse(value, value)
      val definition = LibraryProtocol.contribution.carried.find(_.name == value.name)
      for
        format <- definition.toRight(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(value.name)))
        _ <- codec.checked(format, value.payload, Bundle.File.Lines(1))
        changed <-
          try
            if value.name == Entry.Name("entities/edges.ndjson") then
              val row = readFromString[LibraryLine.Resolved](Text.raw(value.payload))
              if row.kind.kind.isEmpty then
                Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(value.name, Bundle.File.Lines(1))))
              else Right(Text.payload(writeToString(row.modify(_.srcUid).using(uid).modify(_.dstUid).using(uid))))
            else if value.name == Entry.Name("entities/unresolved-edges.ndjson") then
              val row = readFromString[LibraryLine.Unresolved](Text.raw(value.payload))
              if row.kind.kind.isEmpty then
                Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(value.name, Bundle.File.Lines(1))))
              else
                Right(
                  Text.payload(
                    writeToString(
                      row.modify(_.srcUid).using(uid)
                    )
                  )
                )
            else if value.name == Entry.Name("entities/assessments.ndjson") then
              val row = readFromString[LibraryLine.Checked](Text.raw(value.payload))
              Right(Text.payload(writeToString(row.modify(_.sourceUid).using(uid))))
            else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(value.name)))
          catch
            case _: JsonReaderException =>
              Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(value.name, Bundle.File.Lines(1))))
        stamped <- codec.stamped(format, changed, Bundle.File.Lines(1))
      yield PlanMerge.Entry(value.name, stamped)
    def alias(value: LibraryPlan.Alias): Either[Problems, PlanMerge.Entry] =
      val row = value
        .into[LibraryLine.Alias]
        .withFieldRenamed(_.former, _.alias)
        .withFieldRenamed(_.uid, _.sourceUid)
        .withFieldRenamed(_.created, _.createdAt)
        .transform
      val name = Entry.Name("entities/aliases.ndjson")
      codec
        .stamped(
          LibraryProtocol.contribution.carried.find(_.name == name).get,
          Text.payload(writeToString(row)),
          Bundle.File.Lines(1)
        )
        .map(payload => PlanMerge.Entry(name, payload))
    def folded(
        value: Source,
        left: Source.Matcher.Candidate,
        right: Source.Matcher.Candidate,
        body: LibraryPlan.Encoding.Body
    ): Either[Problems, Source.Matcher.Candidate] =
      try
        val l = readFromString[SourceLine](Text.raw(left.line.payload))
        val r = readFromString[SourceLine](Text.raw(right.line.payload))
        val digest = if body == LibraryPlan.Encoding.Body.Right then right.body else left.body.orElse(right.body)
        val extension = if body == LibraryPlan.Encoding.Body.Right then r.originalExt.orElse(l.originalExt)
        else l.originalExt.orElse(r.originalExt)
        for
          original <- Text.original(value.sha256)
          next <- candidate(
            SourceLine
              .of(value, body = digest, original = original, extension, right.isbns)
              .modify(_.creator)
              .using(_.filter(_ => l.creator.nonEmpty)),
            left.aliases ++ right.aliases
          )
        yield next
          .modify(_.line)
          .using(line =>
            line
              .modify(_.foreign)
              .setTo(right.line.foreign)
              .modify(_.foreignRev)
              .setTo(right.line.foreignRev)
          )
      catch
        case _: JsonReaderException =>
          Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Source.entry, Bundle.File.Lines(1))))
    def candidate(value: SourceLine, aliases: Set[Citekey]): Either[Problems, Source.Matcher.Candidate] =
      for
        payload <- codec.stamped(entry(Kind.Source), Text.payload(writeToString(value)), Bundle.File.Lines(1))
        stamped = readFromString[SourceLine](Text.raw(payload))
        model <- stamped.model(Bundle.File.Lines(1))
        revision <- stamped.rev.toRight(
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Source.entry, Bundle.File.Lines(1)))
        )
      yield Source.Matcher.Candidate(
        model,
        BundlePlan.Line(
          Kind.Source,
          foreign = value.uid,
          uid = value.uid,
          PlanRelabels.Label.lift.carried(value.citekey),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Presence.Live,
          Some(value.uid),
          Vector.empty,
          payload
        ),
        aliases,
        value.isbns.getOrElse(Vector.empty),
        value.bodySha256
      )

    def found(value: FindingLine, keys: Map[Id[Record], Citekey]): Either[Problems, LibraryPlan.Found] =
      for
        payload <- codec.stamped(entry(Kind.Finding), Text.payload(writeToString(value)), Bundle.File.Lines(1))
        stamped = readFromString[FindingLine](Text.raw(payload))
        key <- keys
          .get(value.sourceUid)
          .orElse(Finding.Id.source(value.id))
          .toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Finding.entry, Bundle.File.Lines(1))))
        model <- stamped.model(key, Bundle.File.Lines(1))
        revision <- stamped.rev.toRight(
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Finding.entry, Bundle.File.Lines(1)))
        )
      yield LibraryPlan.Found(
        model,
        BundlePlan.Line(
          Kind.Finding,
          foreign = value.uid,
          uid = value.uid,
          PlanRelabels.Label.lift.carried(value.id),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Rev.lift.carried(revision),
          BundlePlan.Presence.Live,
          Some(value.sourceUid),
          Vector(BundlePlan.Dependency(owner = value.uid, target = value.sourceUid, BundlePlan.Requirement.Required)),
          payload
        )
      )

    def source(line: BundlePlan.Line, template: Source.Matcher.Candidate): Either[Problems, Source.Matcher.Candidate] =
      try
        candidate(readFromString[SourceLine](Text.raw(line.payload)), template.aliases)
          .map(_.modify(_.line).setTo(line))
      catch
        case _: JsonReaderException =>
          Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Source.entry, Bundle.File.Lines(1))))

    def finding(line: BundlePlan.Line, template: LibraryPlan.Found): Either[Problems, LibraryPlan.Found] =
      val keys = line.source.map(uid => uid -> template.value.citekey).toMap
      try found(readFromString[FindingLine](Text.raw(line.payload)), keys).map(_.modify(_.line).setTo(line))
      catch
        case _: JsonReaderException =>
          Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Finding.entry, Bundle.File.Lines(1))))

    def source(value: Source, template: Source.Matcher.Candidate): Either[Problems, Source.Matcher.Candidate] =
      val previous =
        templates.find(_.uid == value.uid).getOrElse(readFromString[SourceLine](Text.raw(template.line.payload)))
      for
        original <- Text.original(value.sha256)
        extension = original.flatMap(digest => templates.find(_.originalSha256.contains(digest)).flatMap(_.originalExt))
        next <- candidate(
          SourceLine
            .of(value, body = template.body, original = original, extension, template.isbns)
            .modify(_.creator)
            .using(_.filter(_ => previous.creator.nonEmpty)),
          template.aliases
        )
      yield next
        .modify(_.line)
        .using(line =>
          line
            .modify(_.foreign)
            .setTo(template.line.foreign)
            .modify(_.foreignRev)
            .setTo(template.line.foreignRev)
        )

    def finding(
        value: Finding,
        template: LibraryPlan.Found,
        source: Option[Id[Record]]
    ): Either[Problems, LibraryPlan.Found] =
      val previous = findingTemplates
        .find(_.uid == value.uid)
        .getOrElse(readFromString[FindingLine](Text.raw(template.line.payload)))
      for
        uid <- source.toRight(
          NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Finding.entry, Bundle.File.Lines(1)))
        )
        next <- found(
          FindingLine.of(value, uid).modify(_.creator).using(_.filter(_ => previous.creator.nonEmpty)),
          Map(uid -> value.citekey)
        )
      yield next
        .modify(_.line)
        .using(line =>
          line
            .modify(_.foreign)
            .setTo(template.line.foreign)
            .modify(_.foreignRev)
            .setTo(template.line.foreignRev)
        )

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
      chunk: Bundle.Chunk,
      bodyLength: Body.Length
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
      chunk,
      bodyLength
    )

  def inMemory(
      state: SharedState[LibraryState],
      assessments: AssessmentService,
      originals: Files,
      codec: Bundle.Codec,
      pageSize: Bundle.PageSize,
      chunk: Bundle.Chunk,
      bodyLength: Body.Length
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
      chunk,
      bodyLength
    )

  private object Reader:
    final class Database(transactor: Transactor) extends Reader:
      def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = transactor.snapshot(work)
    final class Memory extends Reader:
      def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = work(using new ReadTx {})

  private object Moment extends Newtype[Instant, Pure]:
    def of(value: Bundle.Time): Instant = unwrap(lift.carried(value))

  private object Text extends Newtype[String, Pure]:
    def removed(alias: LibraryPlan.Alias, at: Bundle.Time): PlanQuestions.Text =
      val clock =
        DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC).format(Moment.of(at))
      PlanQuestions.Text.lift.carried(
        carry(s"old citekey ${alias.former}: dropped here (renamed back) on $clock — not brought back")
      )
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
    def line(value: Int): Either[Problems, Bundle.File.Lines] =
      Bundle.File.Lines.lift.parsed(carry(value)).left.map(_ => NonEmptyVector.one(Bundle.Refused.SizeExceeded))
    def count(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
    def chunk(value: Bundle.Chunk): Int = unwrap(lift.carried(value))
