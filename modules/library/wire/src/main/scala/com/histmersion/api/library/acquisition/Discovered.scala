package com.histmersion.api.library.acquisition

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Discovered(count: Discovered.Count, query: Discovered.Text, works: Vector[Discovered.Work])
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Discovered:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]
  type Doi = Doi.T
  object Doi extends Newtype[String, Pure]
  type Held = Held.T
  object Held extends Newtype[Boolean, Pure]
  type Open = Open.T
  object Open extends Newtype[Boolean, Pure]
  type Retracted = Retracted.T
  object Retracted extends Newtype[Boolean, Pure]
  type Sort = Sort.T
  object Sort extends Newtype[String, Pure]
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  final case class Work(
      abstractText: Option[Text],
      arxivId: Option[Text],
      authors: Vector[Text],
      citedByCount: Option[Count],
      citekey: Option[Citekey],
      doi: Option[Doi],
      inDb: Held,
      isOa: Open,
      isRetracted: Retracted,
      oaLicence: Option[Text],
      oaLocations: Vector[Text],
      oaStatus: Option[Text],
      oaUrl: Option[Text],
      openalexId: Option[Text],
      referencedWorks: Vector[Text],
      title: Option[Text],
      venue: Option[Text],
      workType: Option[Text],
      year: Option[Year]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Wikirefs(
      article: Text,
      arxiv: Vector[Text],
      doiCount: Count,
      dois: Vector[Doi],
      known: Vector[Doi],
      url: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
