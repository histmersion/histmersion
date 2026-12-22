package com.histmersion
package api.research.workflows

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.{description, encodedName}

object CompileAnswer:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Relevant = Relevant.T
  object Relevant extends Newtype[Boolean, Pure]

  @encodedName("ClaimAnswer")
  final case class Claim(
      @description("One atomic claim (one fact), in your words, that bears on the article's question") claim: Text,
      @description("The sentence of the record that states it, copied EXACTLY") quote: Text,
      @description("The date or period the claim is about, as the record gives it; null if none") date: Option[Text],
      @description("The place the claim is about, as the record names it; null if none") place: Option[Text],
      @description("high | medium | low | contested — how firmly the record states it") confidence: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ExtractAnswer")
  final case class Extract(
      @description("Does the record bear on the article's question at all?") relevant: Relevant,
      @description("If not relevant: why (wrong region, period or sub-problem). Otherwise what it contributes")
      reason: Text,
      @description("Every claim of the record that bears on the question; empty if not relevant") claims: Vector[Claim]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ReasonAnswer")
  final case class Reason(
      @description("The citekey of a source of the claim table the text does not cite") citekey: Text,
      @description("One plain sentence saying why it is left out") reason: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("DraftAnswer")
  final case class Draft(
      @description("The article's title (a new article); repeat the current title when extending") title: Text,
      @description("One or two plain sentences: what the article answers") summary: Text,
      @description("New article: the WHOLE body in Markdown. Extending: ONLY the new text to add") body: Text,
      @description(
        "Extending: the existing heading to add the text under (e.g. '## Disagreements'); null = at the end"
      ) section: Option[Text],
      @description(
        "For each source of the claim table you do NOT cite: one plain sentence saying why it is left out (code lists it under the generated Not used section)"
      ) reasons: Vector[Reason]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
