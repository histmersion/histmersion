package com.histmersion
package api.media.links

import api.kernel.Markdown
import api.kernel.creator.Creation
import api.media.assets.Asset
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class AssetLink(
    id: AssetLink.Id,
    citekey: Asset.Source,
    assetName: Asset.Name,
    relation: AssetLink.Relation,
    targetType: AssetLink.Kind,
    targetId: AssetLink.Key,
    xywh: Option[AssetLink.Region],
    notes: Option[AssetLink.Notes]
) derives KindlingsJsonValueCodec,
      KindlingsSchema:
  private[links] def line: String =
    val region = xywh.fold("")(value => s" xywh=${value.shown}")
    s"- **${relation.word}** ${targetType.word}:${targetId.shown} ← ${citekey.shown}/${assetName.shown}$region"

  private[links] def markdown: Markdown =
    val fields = Vector(
      s"**Relation:** ${relation.word}",
      s"**Target:** ${targetType.word}:${targetId.shown}",
      s"**Asset:** ${citekey.shown}/${assetName.shown}"
    ) ++ xywh.map(region => s"**Region:** ${region.shown}") ++ notes.map(_.shown)
    Markdown.lines(Vector(s"# Link #${id.shown}", "", fields.mkString("  \n")))

object AssetLink:
  export Write.Create

  type Id = Id.T
  object Id extends Newtype[Long, Pure]
  type Key = Key.T
  object Key extends Newtype[String, Pure]
  type Region = Region.T
  object Region extends Newtype[String, Pure]
  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]
  type Filter = Filter.T
  object Filter extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[links] def of(links: Vector[AssetLink]): Count = carry(links.size)
  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]

  enum Relation derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("depicts") case Depicts
    @named("taken_at") case TakenAt
    @named("illustrates") case Illustrates
    @named("page_of") case PageOf

    private[links] def word: String = this match
      case Depicts     => "depicts"
      case TakenAt     => "taken_at"
      case Illustrates => "illustrates"
      case PageOf      => "page_of"

  enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("place") case Place
    @named("event") case Event
    @named("finding") case Finding
    @named("source") case Source
    @named("article") case Article

    private[links] def word: String = this match
      case Place   => "place"
      case Event   => "event"
      case Finding => "finding"
      case Source  => "source"
      case Article => "article"

  final case class Page(total: Count, links: Vector[AssetLink], offset: Offset, next: Option[Offset])
      derives KindlingsJsonValueCodec,
        KindlingsSchema:
    private[links] def markdown: Markdown =
      if links.isEmpty then Markdown.lines(Vector("_No asset links._"))
      else Markdown.lines(Vector(s"### ${total.shown} link(s)", "") ++ links.map(_.line))

  object Page:
    def of(links: Vector[AssetLink]): Page = Page(Count.of(links), links, Offset(0), None)

  final case class Deleted(id: Id, deleted: Deleted.Value) derives KindlingsJsonValueCodec, KindlingsSchema

  object Deleted:
    type Value = Value.T
    object Value extends Newtype[Boolean, Pure]

  object Write:
    import kernel.boundary.json.WireConfig.Strict.given

    final case class Create(
        citekey: Asset.Source,
        assetName: Asset.Name,
        relation: Relation,
        targetType: Kind,
        targetId: Key,
        xywh: Option[Region],
        notes: Option[Notes],
        createdBy: Option[Creation.By],
        via: Option[Creation.Via]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema
