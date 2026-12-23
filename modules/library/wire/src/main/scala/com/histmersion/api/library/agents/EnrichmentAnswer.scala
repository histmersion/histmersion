package com.histmersion
package api.library.agents

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{Schema, SchemaType}
import sttp.tapir.Schema.annotations.{customise, description, encodedName}

object EnrichmentAnswer:
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Number = Number.T
  object Number extends Newtype[Long, Pure]

  private def omittableCollection[A](schema: Schema[?]): Schema[?] = schema.schemaType match
    case optional: SchemaType.SOption[?, ?] =>
      val collection = optional.element.as[Option[Vector[A]]].default(None)
      schema.description.fold(collection)(collection.description)
    case _ => schema

  @encodedName("StatedYear")
  final case class Year(
      @description("The number as written, always positive (3300 for 3300 BCE)") value: Number,
      @description("BCE | CE | calBP (calibrated years before 1950) | BP (UNcalibrated radiocarbon years)") unit: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("StatedPeriod")
  final case class Period(start: Year, end: Year, name: Option[Text]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("Classification")
  final case class Classification(
      @description("3-6 sentences: what the source argues and on what evidence") summary: Text,
      @customise(omittableCollection[Text]) topics: Option[Vector[Text]],
      @customise(omittableCollection[Text]) regions: Option[Vector[Text]],
      @customise(omittableCollection[Text])
      @description("lowercase_snake_case; prefer tags the facets tool lists") tags: Option[Vector[Text]],
      @description("The deep-time span the source is ABOUT (not its publication date); null if none") period: Option[
        Period
      ],
      @description("foundational | current | contested | superseded | debunked | retracted | unassessed") status: Text,
      @description("Why that status, from the text; empty if unassessed") statusEvidence: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("FindingProposal")
  final case class Finding(
      @description("One claim the source makes, in your words, one sentence") claim: Text,
      @description("The sentence(s) of the text that state it, copied EXACTLY, 8-60 words") quote: Text,
      @description("The place the claim is about, as a gazetteer would name it; null if none") place: Option[Text],
      @description(
        "What kind of place `place` is: site (a city, settlement or excavated site) | region (a country, landscape or province) | polity (a state, kingdom or empire) | water (a sea, lake or river) | unknown; null if no place"
      ) placeKind: Option[Text],
      start: Option[Year],
      end: Option[Year],
      periodName: Option[Text],
      @customise(omittableCollection[Text]) tags: Option[Vector[Text]],
      @description("high | medium | low | contested — how firmly the SOURCE states it") confidence: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("Findings")
  final case class Findings(@customise(omittableCollection[Finding]) findings: Option[Vector[Finding]])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("Notes")
  final case class Notes(notes: Text) derives KindlingsJsonValueCodec, KindlingsSchema
