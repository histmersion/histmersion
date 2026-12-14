package com.histmersion
package domain.media.links.stored

import domain.kernel.entity.Id
import domain.kernel.problem.{Problem, Problems}
import domain.media.assets.{Asset, Name}
import domain.media.links.AssetLink
import util.database.{DatabaseProblem, Schema}
import util.database.stored.StoredCreator
import util.identity.Origin
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

final private[links] case class AssetLinkRow(
    number: AssetLink.Number,
    uid: Id[AssetLink],
    source: Asset.Source,
    name: Name,
    relation: AssetLink.Relation.Word,
    targetType: AssetLink.Kind.Word,
    target: AssetLink.Key,
    region: Option[AssetLink.Region],
    notes: Option[AssetLink.Notes],
    creator: String,
    created: Option[Asset.Time],
    updated: Asset.Time,
    origin: Id[Origin]
):
  def link: Either[Schema.Column, AssetLink] =
    for
      classified <- AssetLink.Relation.from(relation).toRight(Schema.Column("relation"))
      kind <- AssetLink.Kind.from(targetType).toRight(Schema.Column("target_type"))
      attributed <- StoredCreator.read(creator).toRight(Schema.Column("creator"))
    yield AssetLink(
      number,
      AssetLink.Prepared(
        uid,
        AssetLink.Input(source, name, classified, AssetLink.Target(kind, target), region, notes),
        Asset.Provenance(creator = attributed, created = created, updated = updated, origin = origin)
      )
    )

private[links] object AssetLinkRow:
  type Columns = (
      (AssetLink.Number, Id[AssetLink], Asset.Source, Name),
      (AssetLink.Relation.Word, AssetLink.Kind.Word, AssetLink.Key, Option[AssetLink.Region]),
      (Option[AssetLink.Notes], String, Option[Asset.Time]),
      (Asset.Time, Id[Origin])
  )

  def fromTuple(columns: Columns): AssetLinkRow = AssetLinkRow(
    number = columns._1._1,
    uid = columns._1._2,
    source = columns._1._3,
    name = columns._1._4,
    relation = columns._2._1,
    targetType = columns._2._2,
    target = columns._2._3,
    region = columns._2._4,
    notes = columns._3._1,
    creator = columns._3._2,
    created = columns._3._3,
    updated = columns._4._1,
    origin = columns._4._2
  )

  def columns: Frag =
    sql"id, uid, citekey, asset_name, relation, target_type, target_id, xywh, notes, creator::text, created_at, updated_at, origin"

  def decoded(rows: Vector[AssetLinkRow]): Either[Problems, Vector[AssetLink]] =
    val read = rows.map(_.link)
    val problems: Vector[Problem] = read.collect { case Left(column) =>
      DatabaseProblem.Unreadable(table = Schema.Table("asset_links"), column = column)
    }
    NonEmptyVector.from(problems).toLeft(read.collect { case Right(link) => link })
