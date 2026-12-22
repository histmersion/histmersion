package com.histmersion
package api.automation.managers

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.{description, encodedName}

@encodedName("HintAnswer")
final case class HintAnswer(
    @description("none | prioritise | hold | skip | config — what the hint asks the manager to do")
    action: HintAnswer.Action,
    @description("Which words of the hint ask for it, in one sentence") why: HintAnswer.Why,
    @description("prioritise, hold, skip: the items it names, exactly as listed (article slugs, citekeys, goals)")
    targets: Vector[HintAnswer.Target],
    @description("prioritise, hold, skip: or every listed article carrying this tag; null for none")
    tag: Option[HintAnswer.Tag],
    @description("hold: until this date (2026-11-01); null for none") until: Option[HintAnswer.Until],
    @description("hold: or until a source with this DOI or citekey is in the corpus; null for none")
    untilSource: Option[HintAnswer.Source],
    @description("prioritise: the priority (a person's enqueue is 10); null for the default")
    priority: Option[HintAnswer.Priority],
    @description("config: the settings to change as key=value, from the listed keys") settings: Vector[HintAnswer.Spec]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object HintAnswer:
  type Action = Action.T
  object Action extends Newtype[String, Pure]
  type Why = Why.T
  object Why extends Newtype[String, Pure]
  type Target = Target.T
  object Target extends Newtype[String, Pure]
  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]
  type Until = Until.T
  object Until extends Newtype[String, Pure]
  type Source = Source.T
  object Source extends Newtype[String, Pure]
  type Priority = Priority.T
  object Priority extends Newtype[Int, Pure]
  type Spec = Spec.T
  object Spec extends Newtype[String, Pure]
