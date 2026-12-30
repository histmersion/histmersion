package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.data.registry.Contribution
import util.data.stored.StoredBundleReferences
import util.database.Schema
import util.identity.Origin
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.security.MessageDigest
import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}

import scala.concurrent.duration.DurationInt

final class BundleVolumeSuite extends FunSuite:
  override val munitTimeout = 5.minutes

  test("paged NDJSON and a generated blob each exceed a 192 MiB heap without accumulating archive bodies"):
    Files
      .temporary(Location.Bundles) {
        val total = 262144
        val bodySize = 268435456
        val part = Vector.fill(65536)(51.toByte)
        val chunk = Bundle.Part.from(part)
        val hash = MessageDigest.getInstance("SHA-256")
        (0 until bodySize / part.size).foreach(_ => part.foreach(hash.update))
        val shared = Bundle.Blob(Text.digest(hash.digest()), Bundle.Bytes(268435456L))
        val largest = AtomicInteger(0)
        val pages = AtomicInteger(0)
        val source = new Bundle.Source:
          def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines)
              : Either[Problems, Bundle.References] = StoredBundleReferences.read(entry, payload, line)
          def entries: Vector[(Contribution.Owner, Entry)] = Vector(
            Contribution.Owner("library") -> Entry(
              Kind.Source.entry,
              Some(Kind.Source),
              Some(Schema.Table("sources")),
              Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(10))),
              Vector(Entry.Blob.Body)
            )
          )
          def metadata(scope: Bundle.Scope): Either[Problems, Bundle.Metadata] =
            val _ = scope
            Right(
              Bundle.Metadata(
                Schema.Version("116"),
                Bundle.Instance(Id.of[Origin](UUID(0L, 1L)), None),
                Some(Bundle.Time.at(Instant.parse("2026-12-13T00:00:00Z"))),
                Bundle.Reference(
                  places = Bundle.Reference.Count(0),
                  placesDigest = None,
                  periods = Bundle.Reference.Count(0),
                  periodsDigest = None
                )
              )
            )
          def page(entry: Entry.Name, scope: Bundle.Scope, after: Option[Bundle.Cursor], size: Bundle.PageSize)
              : Either[Problems, Bundle.Page] =
            val _ = (entry, scope)
            val start = after.fold(0)(Text.offset)
            val indices = Bundle.PageSize.first(size, Vector.range(start, (start + 256).min(total)))
            val rows =
              indices
                .map(index => Bundle.Row(Text.cursor(index + 1), Text.payload(index, shared.sha256), Vector(shared)))
            val _ = largest.accumulateAndGet(rows.size, math.max)
            val _ = pages.incrementAndGet()
            Right(Bundle.Page(rows, Option.when(start + rows.size < total)(rows.lastOption.map(_.cursor)).flatten))
          def consistent(scope: Bundle.Scope, metadata: Bundle.Metadata, files: Vector[Bundle.File])
              : Either[Problems, Unit] =
            val _ = (scope, metadata, files)
            Right(())
          def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
            val _ = blob
            val at = AtomicInteger(0)
            work(new Bundle.Input:
              def next(): Either[Problems, Option[Bundle.Part]] =
                Right(Option.when(at.getAndAdd(part.size) < bodySize)(chunk)))
        val settings = Bundle.Settings(
          Root("bundles"),
          Duration.ofHours(1),
          Bundle.PageSize(64),
          Bundle.Chunk(65536),
          upload = Bundle.Bytes(2147483648L),
          record = Bundle.Bytes(1048576L),
          manifest = Bundle.Bytes(1048576L)
        )
        val output = AtomicLong(0L)
        val sink = new Bundle.Output:
          def write(bytes: Bundle.Part): Either[Problems, Unit] =
            val _ = output.addAndGet(Bundle.Part.content(bytes).length.toLong)
            Right(())
        val result = StoredBundles(
          summon[Files],
          source,
          settings,
          Schema.Version("116"),
          BundleEncoding,
          Clock.fixed(Instant.parse("2026-12-13T00:00:00Z"), ZoneOffset.UTC)
        )
          .write(Bundle.Scope(None), sink)
          .fold(problems => fail(problems.toString), identity)
        assertEquals(result.files.map(_.lines), Vector(Bundle.File.Lines(262144)))
        assertEquals(result.blobs, Bundle.Blobs(Bundle.Blobs.Count(1), Bundle.Bytes(268435456L)))
        assertEquals(pages.get(), 4096)
        assertEquals(largest.get(), 64)
        assert(output.get() > 0L)
      }
      .fold(problems => fail(problems.toString), identity)

  private object Text extends Newtype[String, Pure]:
    def offset(cursor: Bundle.Cursor): Int = unwrap(lift.carried(cursor)).toInt
    def cursor(offset: Int): Bundle.Cursor =
      Bundle.Cursor.lift.carried(carry(offset.toString.reverse.padTo(9, '0').reverse))
    def digest(bytes: Array[Byte]): Bundle.Digest = Bundle.Digest.lift
      .parsed(carry(bytes.iterator.map(byte => Integer.toHexString((byte & 255) | 256).drop(1)).mkString))
      .fold(refusal => throw AssertionError(refusal.toString), identity)
    def payload(index: Int, digest: Bundle.Digest): Bundle.Payload = Bundle.Payload.lift.carried(
      carry(
        "{\"uid\":\"" + UUID(
          0L,
          index.toLong + 1L
        ).toString + "\",\"origin\":\"00000000-0000-0000-0000-000000000001\",\"updatedAt\":\"2026-12-13T00:00:00Z\",\"bodySha256\":" + writeToString(
          digest
        ) + ",\"title\":\"" + "x" * 2048 + "\"}"
      )
    )
