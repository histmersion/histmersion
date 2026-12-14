package com.histmersion
package domain.media.links.stored

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.media.assets.{Asset, Name}
import domain.media.links.AssetLink
import util.database.Schema
import util.database.stored.StoredCreator
import util.identity.Origin

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class AssetLinkRowSuite extends FunSuite:
  private def row: AssetLinkRow = AssetLinkRow(
    number = AssetLink.Number(7L),
    uid = Id.of[AssetLink](UUID.fromString("00000000-0000-0000-0000-000000000001")),
    source = Asset.Source("source2001_x"),
    name = Name("figure.png"),
    relation = AssetLink.Relation.Word("taken_at"),
    targetType = AssetLink.Kind.Word("finding"),
    target = AssetLink.Key("source2001_x#0"),
    region = Some(AssetLink.Region("0,0,1,1")),
    notes = Some(AssetLink.Notes("Synthetic annotation")),
    creator = StoredCreator.written(Creator.Manual(Creator.Part.Known(Creator.Surface.Mcp))),
    created = Some(at),
    updated = at,
    origin = Id.of[Origin](UUID.fromString("00000000-0000-0000-0000-000000000002"))
  )

  private def at: Asset.Time = Asset.Time.of(Clock.fixed(Instant.parse("2026-12-05T10:15:30.123456Z"), ZoneOffset.UTC))

  test("every adopted relation and target kind retains identity, optional values and provenance"):
    AssetLink.Relation.values.foreach { relation =>
      AssetLink.Kind.values.foreach { kind =>
        val stored = row.modify(_.relation).setTo(relation.word).modify(_.targetType).setTo(kind.word)
        val link = stored.link.fold(column => fail(column.toString), identity)
        assertEquals(link.number, stored.number)
        assertEquals(link.prepared.uid, stored.uid)
        assertEquals(
          link.prepared.input,
          AssetLink.Input(
            stored.source,
            stored.name,
            relation,
            AssetLink.Target(kind, stored.target),
            stored.region,
            stored.notes
          )
        )
        assertEquals(
          link.prepared.provenance,
          Asset.Provenance(Creator.Manual(Creator.Part.Known(Creator.Surface.Mcp)), Some(at), at, stored.origin)
        )
      }
    }
    val absent = row.modify(_.region).setTo(None).modify(_.notes).setTo(None).modify(_.created).setTo(None)
    val link = absent.link.getOrElse(fail("optional columns were refused"))
    assertEquals(link.prepared.input.region, None)
    assertEquals(link.prepared.input.notes, None)
    assertEquals(link.prepared.provenance.created, None)

  test("unknown vocabulary or malformed creator refuses the whole stored read"):
    val relation = row.modify(_.relation).setTo(AssetLink.Relation.Word("unknown"))
    val kind = row.modify(_.targetType).setTo(AssetLink.Kind.Word("unknown"))
    val creator = row.modify(_.creator).setTo("{\"kind\":\"made-up\"}")
    assertEquals(relation.link.left.toOption, Some(Schema.Column("relation")))
    assertEquals(kind.link.left.toOption, Some(Schema.Column("target_type")))
    assertEquals(creator.link.left.toOption, Some(Schema.Column("creator")))
    Vector(relation, kind, creator).foreach(invalid => assert(AssetLinkRow.decoded(Vector(row, invalid)).isLeft))
