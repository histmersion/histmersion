package com.histmersion
package api.library
import com.histmersion.util.json.JsonCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.Schema
import com.histmersion.api.given
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.api.catalogue.Year
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.catalogue.RegionNode

final case class Bucket(
    label: Bucket.Label,
    key: Bucket.Key,
    kind: Bucket.Kind,
    start: Option[Year] = None,
    end: Option[Year] = None,
    placeId: Option[Bucket.PlaceId] = None,
    count: Bucket.Count = Bucket.Count(0),
    overlap: Bucket.Overlap = Bucket.Overlap(0),
    contested: Bucket.Contested = Bucket.Contested.Settled,
    alsoUnder: List[Bucket.AlsoUnder] = Nil,
    children: List[Bucket] = Nil,
    samples: List[Bucket.Sample] = Nil
) derives JsonCodec,
      KindlingsSchema
object Bucket:
  type Label = Label.T
  object Label extends Newtype[String, Pure]
  type Key = Key.T
  object Key extends Newtype[String, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  export api.catalogue.Place.Id as PlaceId
  type Count = Count.T
  object Count extends Newtype[Int, Pure]
  type Overlap = Overlap.T
  object Overlap extends Newtype[Int, Pure]
  export RegionNode.Contested
  type AlsoUnder = AlsoUnder.T
  object AlsoUnder extends Newtype[String, Pure]

  def schema: Schema[Bucket] = summon[KindlingsSchema[Bucket]].schema

  final case class Sample(citekey: Citekey, title: Title) derives JsonCodec, KindlingsSchema, api.json.Schema
