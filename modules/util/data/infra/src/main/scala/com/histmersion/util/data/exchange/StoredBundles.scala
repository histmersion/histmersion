package com.histmersion
package util.data.exchange

import domain.kernel.problem.{Problem, Problems}
import kernel.Newtype
import util.database.Schema
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key}

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.io.ByteArrayOutputStream
import java.nio.channels.Channels
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong, AtomicReference}

import scala.util.Try

final class StoredBundles(
    files: Files,
    source: Bundle.Source,
    settings: Bundle.Settings,
    server: Schema.Version,
    codec: Bundle.Codec,
    clock: Clock
) extends Bundle.Archives,
      MergePlans.Reader:
  import StoredBundles.*

  private val chunk = Bundle.Chunk.bounded(settings.chunk)
  private val fileChunk = Number.chunk(chunk)

  def write(scope: Bundle.Scope, output: Bundle.Output^): Either[Problems, Bundle.Manifest] =
    temporary {
      val staged = summon[Files]
      StoredTar.packing(output, chunk) { packing =>
        packed(staged, scope, packing)
      }
    }

  private def packed(
      staged: Files,
      scope: Bundle.Scope,
      packing: StoredTar.Packing
  ): Either[Problems, Bundle.Manifest] =
    for
      _ <- packing.beat()
      metadata <- source.metadata(scope)
      prepared <- stage(staged, scope, packing)
      listed = prepared.map(_._1)
      blobs = prepared.flatMap(_._2).distinctBy(_.sha256).sortBy(_.sha256)
      _ <- source.consistent(scope, metadata, listed)
      manifest = Bundle.Manifest(
        Bundle.Format.current,
        Bundle.Version.current,
        metadata.schemaVersion,
        codec.contentId(metadata, scope, listed, blobs),
        metadata.instance,
        since = scope.since,
        asOf = metadata.asOf,
        listed,
        Bundle.Blobs(Bundle.Blobs.Count.of(blobs.size), Number.bytes(blobs.map(blob => Number.size(blob.bytes)).sum)),
        metadata.reference
      )
      manifestBytes = codec.manifest(manifest)
      _ <- staged.write(manifestKey, Content.ofVector(manifestBytes))
      headers = Vector(StoredTar.Header(manifestName, Number.bytes(manifestBytes.size.toLong))) ++
        listed.map(_.transformInto[StoredTar.Header]) ++
        blobs.map(blob =>
          blob.into[StoredTar.Header].withFieldComputed(_.path, value => codec.blobPath(value.sha256)).transform
        )
      _ <-
        if manifestBytes.size.toLong > Number.size(settings.manifest) || headers.foldLeft(1024L)((total, header) =>
            total + 512L + Number.size(header.bytes) + (512L - Number.size(header.bytes) % 512L) % 512L
          ) > Number.size(settings.upload)
        then refused(Bundle.Refused.SizeExceeded)
        else Right(())
      sources = new StoredTar.Sources:
        def open[A](header: StoredTar.Header)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
          blobs.find(blob => codec.blobPath(blob.sha256) == header.path) match
            case Some(blob) =>
              source.blob(blob) { input =>
                val hash = MessageDigest.getInstance("SHA-256")
                val checked = new Bundle.Input:
                  def next(): Either[Problems, Option[Bundle.Part]] = input.next().flatMap {
                    case Some(bytes) =>
                      BundleEncoding.feed(hash, bytes)
                      Right(Some(bytes))
                    case None =>
                      if Hex.digest(hash.digest()) == blob.sha256 then Right(None)
                      else refused(Bundle.Refused.Checksum(header.path))
                  }
                work(checked)
              }
            case None => opened(staged, Text.key(header.path))(work)
      _ <- packing.pack(headers, sources)
    yield manifest

  private def stage(
      staged: Files,
      scope: Bundle.Scope,
      packing: StoredTar.Packing
  ): Either[Problems, Vector[(Bundle.File, Vector[Bundle.Blob])]] =
    val result = Vector.newBuilder[(Bundle.File, Vector[Bundle.Blob])]
    var status: Either[Problems, Unit] = Right(())
    var seen = Set.empty[Entry.Name]
    val stagedBytes = AtomicLong(0L)
    source.entries.sortBy(_._2.name)(using Entry.Name.bundled).foreach { (_, entry) =>
      if status.isRight then
        if !Entry.bundleOrder.contains(entry.name) then status = refused(Bundle.Refused.UnexpectedEntry(entry.name))
        else if seen(entry.name) then status = refused(Bundle.Refused.DuplicateEntry(entry.name))
        else
          seen += entry.name
          val digest = MessageDigest.getInstance("SHA-256")
          val blobs = AtomicReference(Map.empty[Bundle.Digest, Bundle.Blob])
          val count = AtomicInteger(0)
          val bytes = AtomicLong(0L)
          val producer = new Files.Producer:
            def produce(writer: Files.Writer^): Either[Problems, Unit] =
              var after = Option.empty[Bundle.Cursor]
              var ended = false
              var status: Either[Problems, Unit] = Right(())
              while !ended && status.isRight do
                source.page(entry.name, scope, after, settings.page) match
                  case Left(problems) => status = Left(problems)
                  case Right(page)    =>
                    if page.rows.size > Bundle.PageSize.first(settings.page, page.rows).size ||
                      page.next.exists(next => !page.rows.lastOption.exists(_.cursor == next)) ||
                      page.next.nonEmpty && page.rows.isEmpty
                    then status = refused(Bundle.Refused.InvalidPage)
                    else
                      page.rows.foreach { row =>
                        if status.isRight then
                          if after.exists(previous => !Bundle.Cursor.codepoint.lt(previous, row.cursor)) then
                            status = refused(Bundle.Refused.InvalidPage)
                          else
                            status = codec.stamped(entry, row.payload, Bundle.File.Lines.of(count.get() + 1)).flatMap {
                              payload =>
                                source.checked(entry, payload, Bundle.File.Lines.of(count.get() + 1)).flatMap {
                                  references =>
                                    val line = codec.bytes(payload)
                                    if references.blobs.toSet != row.blobs.map(_.sha256).toSet then
                                      refused(
                                        Bundle.Refused.InvalidRecord(entry.name, Bundle.File.Lines.of(count.get() + 1))
                                      )
                                    else if row.blobs
                                        .exists(blob => blobs.get().get(blob.sha256).exists(_.bytes != blob.bytes))
                                    then refused(Bundle.Refused.Checksum(entry.name))
                                    else if line.size.toLong > Number
                                        .size(settings.record) || line.size.toLong > Number.size(
                                        settings.upload
                                      ) - stagedBytes.get()
                                    then refused(Bundle.Refused.SizeExceeded)
                                    else
                                      writer.append(Content.ofVector(line)).map { _ =>
                                        BundleEncoding.feed(digest, line)
                                        val _ = bytes.addAndGet(line.size.toLong)
                                        val _ = stagedBytes.addAndGet(line.size.toLong)
                                        val _ = count.incrementAndGet()
                                        row.blobs.foreach { blob =>
                                          val _ = blobs.updateAndGet(_.updated(blob.sha256, blob))
                                        }
                                        after = Some(row.cursor)
                                      }
                                }
                            }
                      }
                      ended = page.next.isEmpty
                      status = status.flatMap(_ => packing.beat())
              status
          status = staged.writeStreaming(Text.key(entry.name), producer).map { _ =>
            result += ((
              Bundle.File(
                entry.name,
                Bundle.File.Lines.of(count.get()),
                Number.bytes(bytes.get()),
                Hex.digest(digest.digest())
              ),
              blobs.get().values.toVector.sortBy(_.sha256)
            ))
            ()
          }
    }
    status.map(_ => result.result())

  def verify(input: Bundle.Input^): Either[Problems, Bundle.Verified] =
    inspected(input, (_, _) => Right(()), (_, body) => hashed(body))

  def read[A](input: Bundle.Input^)(work: (MergePlans.Opened^ -> Either[Problems, A])^): Either[Problems, A] =
    temporary {
      val staged = summon[Files]
      val rows = Vector.newBuilder[PlanMerge.Entry]
      for
        _ <- staged.writeChunks(uploadKey, receiving(input, settings.upload))
        archiveDigest <- staged.sha256(uploadKey, fileChunk).map(Hex.fromFile)
        result <- opened(staged, uploadKey) { archive =>
          inspected(
            archive,
            (entry, payload) =>
              rows += PlanMerge.Entry(entry.name, payload)
              Right(())
            ,
            (header, body) =>
              val key = Text.key(header.path)
              staged
                .writeChunks(key, receiving(body, header.bytes))
                .flatMap(_ => staged.sha256(key, fileChunk))
                .map(Hex.fromFile)
          ).flatMap { verified =>
            verified.manifest match
              case None        => refused(Bundle.Refused.InvalidManifest)
              case Some(value) =>
                val captured = rows.result()
                val opened = new MergePlans.Opened:
                  def digest: Bundle.Digest = archiveDigest
                  def manifest: Bundle.Manifest = value
                  def entries: Vector[PlanMerge.Entry] = captured
                  def problems: Vector[Problems] = verified.problems
                  override def notes: Vector[PlanQuestions.Text] = verified.corrections.map(_.note)
                  def describe(digest: Bundle.Digest): Either[Problems, Bundle.Blob] =
                    staged.stat(Text.key(codec.blobPath(digest))).flatMap {
                      case Some(stat) => Right(Bundle.Blob(digest, Number.bytes(Number.count(stat.size))))
                      case None       => refused(Bundle.Refused.MissingBlob(digest))
                    }
                  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
                    val key = Text.key(codec.blobPath(blob.sha256))
                    staged.stat(key).flatMap {
                      case Some(stat) if Number.count(stat.size) == Number.size(blob.bytes) =>
                        StoredBundles.this.opened(staged, key)(work)
                      case _ => refused(Bundle.Refused.MissingBlob(blob.sha256))
                    }
                  def texts(digests: Set[Bundle.Digest]): Either[Problems, Map[Bundle.Digest, Diff3.Text]] =
                    digests.toVector.sorted
                      .foldLeft[Either[Problems, Map[Bundle.Digest, Diff3.Text]]](Right(Map.empty)) { (done, digest) =>
                        val key = Text.key(codec.blobPath(digest))
                        for
                          found <- done
                          text <-
                            if staged.exists(key) then staged.read(key).map(value => Some(Text.body(value)))
                            else Right(None)
                        yield text.fold(found)(value => found.updated(digest, value))
                      }
                work(opened)
          }
        }
      yield result
    }

  private def inspected(
      input: Bundle.Input^,
      row: (Entry, Bundle.Payload) => Either[Problems, Unit],
      blob: (StoredTar.Header, Bundle.Input^) => Either[Problems, Bundle.Digest]
  ): Either[Problems, Bundle.Verified] =
    val manifest = AtomicReference(Option.empty[Bundle.Manifest])
    val seen = AtomicReference(Set.empty[Entry.Name])
    val found = AtomicReference(Vector.empty[Bundle.File])
    val blobs = AtomicReference(Vector.empty[Bundle.Blob])
    val identities = AtomicReference(Set.empty[Bundle.Uid])
    val references = AtomicReference(Map.empty[Bundle.Uid, Entry.Name])
    val needed = AtomicReference(Set.empty[Bundle.Digest])
    val corrections = AtomicReference(Vector.empty[Bundle.Corrected.Change])
    val problems = Vector.newBuilder[Problems]
    val read = StoredTar.read(limited(input, settings.upload), chunk, settings.upload) { (header, body) =>
      val before = seen.get()
      if before(header.path) then refused(Bundle.Refused.DuplicateEntry(header.path))
      else if before.isEmpty && header.path != manifestName then refused(Bundle.Refused.ManifestFirst)
      else
        seen.set(before + header.path)
        if header.path == manifestName then
          if Number.size(header.bytes) > Number.size(settings.manifest) then refused(Bundle.Refused.SizeExceeded)
          else collect(body).flatMap(codec.manifest).map(value => manifest.set(Some(value)))
        else
          codec.blobDigest(header.path) match
            case Some(expected) =>
              blob(header, body).flatMap { actual =>
                if actual != expected then refused(Bundle.Refused.Checksum(header.path))
                else
                  val _ = blobs.updateAndGet(_ :+ Bundle.Blob(actual, header.bytes))
                  Right(())
              }
            case None =>
              source.entries.find(_._2.name == header.path) match
                case None             => refused(Bundle.Refused.UnexpectedEntry(header.path))
                case Some((_, entry)) =>
                  records(entry, body) { (corrected, links) =>
                    if links.uid.exists(identities.get().contains) then
                      refused(Bundle.Refused.DuplicateRecord(entry.name))
                    else
                      links.uid.foreach { uid =>
                        val _ = identities.updateAndGet(_ + uid)
                      }
                      links.targets.foreach { uid =>
                        val _ = references.updateAndGet(_.updated(uid, entry.name))
                      }
                      val _ = needed.updateAndGet(_ ++ links.blobs)
                      val _ = corrections.updateAndGet(_ ++ corrected.changes)
                      row(entry, corrected.payload)
                  }.map { measured =>
                    val file = header
                      .into[Bundle.File]
                      .withFieldConst(_.lines, measured._1)
                      .withFieldConst(_.sha256, measured._2)
                      .transform
                    val _ = found.updateAndGet(_ :+ file)
                  }
    }
    read.left.foreach(problems += _)
    manifest.get() match
      case None        => problems += NonEmptyVector.one(Bundle.Refused.InvalidManifest)
      case Some(value) =>
        problems ++= codec.compatibility(value, server)
        val listed = value.files.map(_.path)
        if listed.distinct.size != listed.size then problems += NonEmptyVector.one(Bundle.Refused.InvalidManifest)
        value.files.foreach { file =>
          found.get().find(_.path == file.path) match
            case None => problems += NonEmptyVector.one(Bundle.Refused.MissingEntry(file.path))
            case Some(actual) if actual != file => problems += NonEmptyVector.one(Bundle.Refused.Checksum(file.path))
            case Some(_)                        => ()
          ()
        }
        found
          .get()
          .filterNot(file => listed.contains(file.path))
          .foreach(file => problems += NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(file.path)))
        if value.blobs != Bundle.Blobs(
            Bundle.Blobs.Count.of(blobs.get().size),
            Number.bytes(blobs.get().map(blob => Number.size(blob.bytes)).sum)
          )
        then problems += NonEmptyVector.one(Bundle.Refused.InvalidManifest)
        val hashes = blobs.get().map(_.sha256).toSet
        needed
          .get()
          .diff(hashes)
          .toVector
          .sorted
          .foreach(hash => problems += NonEmptyVector.one(Bundle.Refused.MissingBlob(hash)))
        hashes
          .diff(needed.get())
          .toVector
          .sorted
          .foreach(hash => problems += NonEmptyVector.one(Bundle.Refused.UnusedBlob(hash)))
        if value.since.isEmpty then
          references
            .get()
            .iterator
            .filterNot((uid, _) => identities.get().contains(uid))
            .map(_._2)
            .toVector
            .distinct
            .sorted(using Entry.Name.codepoint)
            .foreach(name => problems += NonEmptyVector.one(Bundle.Refused.DanglingRecord(name)))
        val observation = value.transformInto[Bundle.Metadata]
        if codec.contentId(
            observation,
            Bundle.Scope(value.since),
            value.files,
            blobs.get().sortBy(_.sha256)
          ) != value.bundleId
        then problems += NonEmptyVector.one(Bundle.Refused.InvalidManifest)
    val refusals = problems.result()
    Right(
      Bundle.Verified(
        if refusals.isEmpty then Bundle.Check.Passed else Bundle.Check.Failed,
        manifest.get(),
        Bundle.Blobs.Count.of(blobs.get().size),
        refusals,
        corrections.get()
      )
    )

  private def records(entry: Entry, input: Bundle.Input^)(
      inspect: (Bundle.Corrected, Bundle.References) => Either[Problems, Unit]
  ): Either[Problems, (Bundle.File.Lines, Bundle.Digest)] =
    val hash = MessageDigest.getInstance("SHA-256")
    val pending = ByteArrayOutputStream()
    var length = 0
    var lines = 0
    def record(at: Int): Either[Problems, Unit] =
      if length == 0 then Right(())
      else
        val payload = Bundle.Payload.read(pending.toString(UTF_8))
        pending.reset()
        length = 0
        codec
          .checked(entry, payload, Bundle.File.Lines.of(at))
          .flatMap(_ => codec.corrected(entry, payload, Bundle.File.Lines.of(at)))
          .flatMap(corrected =>
            source
              .checked(entry, corrected.payload, Bundle.File.Lines.of(at))
              .flatMap(references => inspect(corrected, references))
          )
    consume(input) { bytes =>
      BundleEncoding.feed(hash, bytes)
      var result: Either[Problems, Unit] = Right(())
      Bundle.Part.content(bytes).foreach { byte =>
        if result.isRight then
          if byte == '\n'.toByte then
            lines += 1
            result = record(lines)
          else if length.toLong >= Number.size(settings.record) then result = refused(Bundle.Refused.SizeExceeded)
          else
            pending.write(byte.toInt)
            length += 1
      }
      result
    }.flatMap(_ => record(lines + 1)).map(_ => (Bundle.File.Lines.of(lines), Hex.digest(hash.digest())))

  def upload(input: Bundle.Input^): Either[Problems, Bundle.Upload] =
    temporary {
      val staged = summon[Files]
      for
        _ <- staged.writeChunks(uploadKey, receiving(input, settings.upload))
        verified <- opened(staged, uploadKey)(verify)
        _ <- NonEmptyVector.from(verified.problems.flatMap(_.toVector)).toLeft(())
        saved <- publish(staged, uploadKey, Retention.Kept, None)
      yield Bundle.Upload(saved._1, saved._2, verified.manifest, verified.problems)
    }

  def create(scope: Bundle.Scope): Either[Problems, Bundle.Export] =
    temporary {
      val staged = summon[Files]
      val manifest = AtomicReference(Option.empty[Bundle.Manifest])
      val producer = new Files.Producer:
        def produce(writer: Files.Writer^): Either[Problems, Unit] =
          val output = new Bundle.Output:
            def write(bytes: Bundle.Part): Either[Problems, Unit] =
              writer.append(Content.from(Bundle.Part.content(bytes)))
          StoredBundles.this.write(scope, output).map(value => manifest.set(Some(value)))
      for
        _ <- staged.writeStreaming(uploadKey, producer)
        saved <- publish(staged, uploadKey, Retention.Export, None)
        result <- manifest.get().toRight(NonEmptyVector.one(Bundle.Refused.InvalidManifest))
      yield (saved, result)
    }.map((saved, result) => Bundle.Export(saved._1, saved._2, result, prune(saved._3)))

  private def publish(
      staged: Files,
      key: Key,
      retention: Retention,
      expected: Option[Bundle.Digest]
  ): Either[Problems, (Bundle.Digest, Bundle.Bytes, Key)] =
    for
      digest <- staged.sha256(key, fileChunk).map(Hex.fromFile)
      _ <- if expected.exists(_ != digest) then refused(Bundle.Refused.Checksum(Text.entry(key))) else Right(())
      stat <- staged.stat(key).flatMap(_.toRight(NonEmptyVector.one(Bundle.Refused.Truncated)))
      bytes <- Bundle.Bytes.lift.parsed(stat.size).left.map(_ => NonEmptyVector.one(Bundle.Refused.SizeExceeded))
      _ <-
        if Number.size(bytes) <= Number.size(settings.upload) then Right(()) else refused(Bundle.Refused.SizeExceeded)
      target = retention match
        case Retention.Kept   => Text.archive(digest)
        case Retention.Export => Text.exported(digest, clock.instant())
      pending = Text.pending(digest, clock.instant())
      _ <-
        if files.exists(target) then
          files
            .sha256(target, fileChunk)
            .flatMap(actual =>
              if Hex.fromFile(actual) == digest then Right(()) else refused(Bundle.Refused.Checksum(Text.entry(target)))
            )
        else
          files.reserve(key = target, pending = pending) {
            val reserved = summon[Files.Reservation]
            staged
              .chunks(key, fileChunk)
              .flatMap(parts => files.writeChunks(pending, parts))
              .flatMap(_ => reserved.publish())
          }
    yield (digest, bytes, target)

  private[exchange] def retain(staged: Files, upload: Bundle.Upload): Either[Problems, Bundle.Upload] =
    publish(staged, Text.archive(upload.sha256), Retention.Kept, Some(upload.sha256)).map { saved =>
      Bundle.Upload(saved._1, saved._2, upload.manifest, upload.problems)
    }

  def download[A](digest: Bundle.Digest)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
    located(digest).flatMap(key => opened(files, key)(work))

  def describe(digest: Bundle.Digest): Either[Problems, Bundle.Export] =
    for
      key <- located(digest)
      actual <- files.sha256(key, fileChunk).map(Hex.fromFile)
      _ <- if actual == digest then Right(()) else refused(Bundle.Refused.Checksum(Text.entry(key)))
      stat <- files.stat(key).flatMap(_.toRight(NonEmptyVector.one(Bundle.Refused.Truncated)))
      bytes <- Bundle.Bytes.lift.parsed(stat.size).left.map(_ => NonEmptyVector.one(Bundle.Refused.SizeExceeded))
      manifest <- opened(files, key) { input =>
        StoredTar.first(input, chunk, settings.manifest).flatMap { first =>
          if first.header.path == manifestName then codec.manifest(first.bytes)
          else refused(Bundle.Refused.ManifestFirst)
        }
      }
      _ <- NonEmptyVector.from(codec.compatibility(manifest, server).flatMap(_.toVector)).toLeft(())
    yield Bundle.Export(digest, bytes, manifest, Vector.empty)

  private def temporary[A](work: Files^ ?=> Either[Problems, A]): Either[Problems, A] =
    files.temporary {
      val staged = summon[Files]
      staged.write(Text.lease(clock.instant()), Content.from(Vector.empty[Byte])).flatMap(_ => work(using staged))
    }.flatten

  private def located(digest: Bundle.Digest): Either[Problems, Key] =
    if files.exists(Text.archive(digest)) then Right(Text.archive(digest))
    else
      files.list(Key.Root).flatMap { keys =>
        keys
          .flatMap(key => Text.exportInfo(key).filter(_._1 == digest).map(info => (key, info._2)))
          .maxByOption(_._2)
          .map(_._1)
          .toRight(NonEmptyVector.one(Bundle.Refused.MissingEntry(Text.entry(Text.archive(digest)))))
      }

  private def prune(keeping: Key): Vector[Problems] = files.list(Key.Root) match
    case Left(problems) => Vector(problems)
    case Right(keys)    =>
      val warnings = Vector.newBuilder[Problems]
      val cutoff = clock.instant().minus(settings.stale).truncatedTo(ChronoUnit.SECONDS)
      keys.filterNot(_ == keeping).foreach { key =>
        Text.transientInfo(key) match
          case Some((_, at)) if at.isBefore(cutoff) => files.delete(key).left.foreach(warnings += _)
          case Some(_)                              => ()
          case None if Text.staging(key)            =>
            files.list(key) match
              case Left(problems)                      => warnings += problems
              case Right(children) if children.isEmpty => files.deleteEmpty(key).left.foreach(warnings += _)
              case Right(children)                     =>
                val leases = children.filter(files.plain).flatMap(Text.leaseTime)
                if leases.size != 1 then warnings += NonEmptyVector.one(Bundle.Refused.Orphan(Text.entry(key)))
                else if leases.exists(_.isBefore(cutoff)) then files.delete(key).left.foreach(warnings += _)
          case None => ()
        ()
      }
      warnings.result()

  private def opened[A](files: Files, key: Key)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
    files.chunks(key, fileChunk).flatMap { chunks =>
      val input = new Bundle.Input:
        def next(): Either[Problems, Option[Bundle.Part]] =
          chunks.next().map(_.map(part => Bundle.Part.of(IArray.wrapByteIArray(part.toBytes))))
      work(input)
    }

object StoredBundles:
  private enum Retention:
    case Kept, Export
  private def manifestName: Entry.Name = Entry.Name("manifest.json")
  private def manifestKey: Key = Key("manifest.json")
  private def uploadKey: Key = Key("upload.hmx")

  private def refused[A](problem: Problem): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  private def consume(input: Bundle.Input^)(work: Bundle.Part => Either[Problems, Unit]): Either[Problems, Unit] =
    var result: Either[Problems, Unit] = Right(())
    var ended = false
    while !ended && result.isRight do
      input.next() match
        case Left(problems)     => result = Left(problems)
        case Right(None)        => ended = true
        case Right(Some(bytes)) => result = work(bytes)
    result

  private def collect(input: Bundle.Input^): Either[Problems, Vector[Byte]] =
    val bytes = ByteArrayOutputStream()
    val channel = Channels.newChannel(bytes)
    consume(input) { part =>
      val _ = channel.write(Bundle.Part.buffer(part))
      Right(())
    }.map(_ => bytes.toByteArray.toVector)

  private def hashed(input: Bundle.Input^): Either[Problems, Bundle.Digest] =
    val hash = MessageDigest.getInstance("SHA-256")
    consume(input) { part => BundleEncoding.feed(hash, part); Right(()) }.map(_ => Hex.digest(hash.digest()))

  private def limited(input: Bundle.Input^, limit: Bundle.Bytes): Bundle.Input^ = new Bundle.Input:
    private val size = AtomicReference(0L)
    def next(): Either[Problems, Option[Bundle.Part]] = input.next().flatMap {
      case None        => Right(None)
      case Some(bytes) =>
        val before = size.get()
        val length = Bundle.Part.content(bytes).length.toLong
        if length > Number.size(limit) - before then refused(Bundle.Refused.SizeExceeded)
        else
          size.set(before + length)
          Right(Some(bytes))
    }

  private def receiving(input: Bundle.Input^, limit: Bundle.Bytes): Files.Chunks^ =
    val parts = limited(input, limit)
    new Files.Chunks:
      def next(): Either[Problems, Option[Content]] =
        parts.next().map(_.map(part => Content.from(Bundle.Part.content(part))))

  private object Number extends Newtype[Long, Pure]:
    def count(value: Files.Count): Long = unwrap(lift.carried(value))
    def chunk(chunk: Bundle.Chunk): Files.Count = Files.Count.lift.carried(carry(Bundle.Chunk.count(chunk).toLong))
    def size(bytes: Bundle.Bytes): Long = unwrap(lift.carried(bytes))
    def bytes(size: Long): Bundle.Bytes =
      Bundle.Bytes.lift.parsed(carry(size)).fold(refusal => throw IllegalStateException(refusal.toString), identity)

  private object Hex extends Newtype[String, Pure]:
    def digest(bytes: Array[Byte]): Bundle.Digest =
      Bundle.Digest.lift
        .parsed(carry(bytes.iterator.map(byte => f"${byte & 255}%02x").mkString))
        .fold(refusal => throw IllegalStateException(refusal.toString), identity)
    def fromFile(digest: Files.Digest): Bundle.Digest =
      Bundle.Digest.lift.parsed(digest).fold(refusal => throw IllegalStateException(refusal.toString), identity)

  private object Text extends Newtype[String, Pure]:
    def body(value: Content): Diff3.Text = Diff3.Text.lift.carried(carry(value.text))
    private def raw(key: Key): String = unwrap(lift.carried(key))
    private def parsed(value: String): Key =
      Key.lift.parsed(carry(value)).fold(refusal => throw IllegalStateException(refusal.toString), identity)
    def exported(digest: Bundle.Digest, at: Instant): Key = parsed(
      "export-" + at.getEpochSecond.toString + "-" + unwrap(lift.carried(digest)) + ".hmx"
    )
    def exportInfo(key: Key): Option[(Bundle.Digest, Instant)] =
      timed(key, prefix = "export-", suffix = ".hmx")
    def transientInfo(key: Key): Option[(Bundle.Digest, Instant)] =
      exportInfo(key).orElse(timed(key, prefix = "pending-", suffix = ".part"))
    private def timed(key: Key, prefix: String, suffix: String): Option[(Bundle.Digest, Instant)] =
      val value = raw(key)
      if !value.startsWith(prefix) || !value.endsWith(suffix) then None
      else
        val split = value.lastIndexOf('-')
        for
          at <- value
            .slice(prefix.length, split)
            .toLongOption
            .flatMap(seconds => Try(Instant.ofEpochSecond(seconds)).toOption)
          digest <- Bundle.Digest.lift.parsed(carry(value.slice(split + 1, value.length - suffix.length))).toOption
        yield (digest, at)
    def lease(at: Instant): Key = parsed(".lease-" + at.getEpochSecond.toString)
    def leaseTime(key: Key): Option[Instant] =
      val value = raw(key.name)
      Option
        .when(value.startsWith(".lease-"))(value.drop(7))
        .flatMap(_.toLongOption)
        .flatMap(seconds => Try(Instant.ofEpochSecond(seconds)).toOption)
    def staging(key: Key): Boolean = raw(key).startsWith(".temporary-")
    def entry(key: Key): Entry.Name = Entry.Name.lift.carried(key)
    def key(name: Entry.Name): Key =
      Key.lift.parsed(name).fold(refusal => throw IllegalStateException(refusal.toString), identity)
    def archive(digest: Bundle.Digest): Key = Key.lift
      .parsed(carry(unwrap(lift.carried(digest)) + ".hmx"))
      .fold(refusal => throw IllegalStateException(refusal.toString), identity)
    def pending(digest: Bundle.Digest, at: Instant): Key = parsed(
      "pending-" + at.getEpochSecond.toString + "-" + unwrap(lift.carried(digest)) + ".part"
    )
