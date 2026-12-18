package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import kernel.boundary.json.NewtypeJson.given
import util.database.Schema
import util.identity.Origin
import util.storage.Content

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant
import java.util.UUID

final class BundleEncodingSuite extends FunSuite:
  private def metadata: Bundle.Metadata = Bundle.Metadata(
    schemaVersion = Schema.Version("116"),
    instance = Bundle.Instance(Id.of[Origin](UUID.fromString("01910000-0000-7000-8000-0000000000aa")), None),
    asOf = Some(Bundle.Time.at(Instant.parse("2026-12-13T00:00:00Z"))),
    reference = Bundle.Reference(
      places = Bundle.Reference.Count(0),
      placesDigest = None,
      periods = Bundle.Reference.Count(0),
      periodsDigest = None
    )
  )
  private def scope: Bundle.Scope = Bundle.Scope(None)
  private def entry: Entry = Entry(
    Entry.Name("entities/sources.ndjson"),
    Some(Kind.Source),
    Some(Schema.Table("sources")),
    Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(10))),
    Vector.empty
  )
  private def first: Bundle.Payload = Bundle.Payload(
    """{"uid":"01920000-0000-7000-8000-000000000001","origin":"01910000-0000-7000-8000-0000000000aa","updatedAt":"2026-12-13T00:00:00Z","title":"é","extra":{"z":null,"a":1},"creator":{"kind":"manual"}}"""
  )
  private def later: Bundle.Payload = Bundle.Payload(
    """{"title":"é","extra":{"a":1},"uid":"01920000-0000-7000-8000-000000000001","origin":"01910000-0000-7000-8000-0000000000aa","updatedAt":"2030-01-01T00:00:00Z","creator":{"kind":"unknown"},"rev":"ignored"}"""
  )

  private def stamped(payload: Bundle.Payload): Bundle.Payload =
    BundleEncoding.stamped(entry, payload, Bundle.File.Lines(1)).fold(problems => fail(problems.toString), identity)

  test("canonical record revisions exclude clocks and creators and drop nested null fields"):
    val one = stamped(first)
    val two = stamped(later)
    def rev(payload: Bundle.Payload): String = Bundle.Payload.text(payload).split("\"rev\":\"")(1).take(64)
    assertEquals(rev(one), rev(two))
    assert(!Bundle.Payload.text(one).contains("\"z\""))
    assert(Bundle.Payload.text(one).startsWith("{\"creator\":"))
    assertEquals(BundleEncoding.checked(entry, one, Bundle.File.Lines(1)), Right(()))
    val damaged = Bundle.Payload.read(Bundle.Payload.text(one).replace("é", "changed"))
    assertEquals(
      BundleEncoding.checked(entry, damaged, Bundle.File.Lines(1)).left.toOption.map(_.head),
      Some(Bundle.Refused.Checksum(entry.name))
    )

  test("record envelopes refuse missing identifiers, clocks and revisions"):
    assert(BundleEncoding.stamped(entry, Bundle.Payload("{}"), Bundle.File.Lines(1)).isLeft)
    assert(BundleEncoding.stamped(entry, Bundle.Payload("[]"), Bundle.File.Lines(1)).isLeft)
    assert(BundleEncoding.checked(entry, first, Bundle.File.Lines(1)).isLeft)

  test("manifest encoding preserves typed metadata and the legacy empty reference digests"):
    val manifest = Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      metadata.schemaVersion,
      BundleEncoding.contentId(metadata, scope, Vector.empty, Vector.empty),
      metadata.instance.modify(_.label).setTo(Some(Origin.Label("archive source"))),
      since = Some(Bundle.Time.at(Instant.parse("2026-12-01T00:00:00Z"))),
      asOf = metadata.asOf,
      Vector(Bundle.File(entry.name, Bundle.File.Lines(3), Bundle.Bytes(120L), BundleEncoding.sha256(Vector[Byte](1)))),
      Bundle.Blobs(Bundle.Blobs.Count(2), Bundle.Bytes(42L)),
      metadata.reference
        .modify(_.places)
        .setTo(Bundle.Reference.Count(4))
        .modify(_.periodsDigest)
        .setTo(
          Some(Bundle.Reference.Digest("period digest"))
        )
    )
    val bytes = BundleEncoding.manifest(manifest)
    assertEquals(BundleEncoding.manifest(bytes), Right(manifest))
    val text = Content.from(bytes.iterator).text
    assert(text.contains("\"placesDigest\":\"\""))
    assertEquals("\"reference\":".r.findAllMatchIn(text).size, 1, text)
    assert(
      text.contains(
        "\"reference\":{\"periods\":0,\"periodsDigest\":\"period digest\",\"places\":4,\"placesDigest\":\"\"}"
      ),
      text
    )
    assert(text.contains("\"since\":\"2026-12-01T00:00:00Z\""))
    assertEquals(BundleEncoding.compatibility(manifest, Schema.Version("116")), Vector.empty)
    assert(
      BundleEncoding
        .compatibility(manifest.modify(_.schemaVersion).setTo(Schema.Version("117")), Schema.Version("116"))
        .nonEmpty
    )
    assert(
      BundleEncoding
        .compatibility(manifest.modify(_.formatVersion).setTo(Bundle.Version(3)), Schema.Version("116"))
        .nonEmpty
    )

  test("content UUIDs have version 8 and ignore the export observation time"):
    val id = BundleEncoding.contentId(metadata, scope, Vector.empty, Vector.empty)
    val later = metadata.modify(_.asOf).setTo(Some(Bundle.Time.at(Instant.parse("2030-01-01T00:00:00Z"))))
    assertEquals(BundleEncoding.contentId(later, scope, Vector.empty, Vector.empty), id)
    val raw = UUID.fromString(writeToString(id).drop(1).dropRight(1))
    assertEquals(raw.version(), 8)
    assertEquals(raw.variant(), 2)

  test("blob paths require the complete content hash and its matching fanout"):
    val digest = BundleEncoding.sha256(Vector[Byte](1, 2, 3))
    val path = BundleEncoding.blobPath(digest)
    assertEquals(BundleEncoding.blobDigest(path), Some(digest))
    assertEquals(BundleEncoding.blobDigest(Entry.Name("blobs/sha256/zz/invalid")), None)
    assertEquals(BundleEncoding.blobDigest(Entry.Name("../escape")), None)
