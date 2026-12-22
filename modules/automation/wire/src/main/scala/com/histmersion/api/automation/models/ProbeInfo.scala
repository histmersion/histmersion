package com.histmersion
package api.automation.models

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

final case class ProbeInfo(
    model: ModelsInfo.Model,
    answer: Option[ProbeInfo.Answer],
    rawAnswer: ProbeInfo.Raw,
    matchesRecord: ProbeInfo.Matches,
    toolCalls: Vector[ProbeInfo.ToolCall],
    iterations: ProbeInfo.Count,
    finish: ProbeInfo.Finish,
    usage: ProbeInfo.Usage,
    costUsd: Option[ProbeInfo.Usd],
    millis: ProbeInfo.Millis,
    problems: Vector[ModelsInfo.Why],
    attempts: ProbeInfo.Count
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object ProbeInfo:
  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Year = Year.T
  object Year extends Newtype[Long, Pure]

  type Raw = Raw.T
  object Raw extends Newtype[String, Pure]

  type ToolCall = ToolCall.T
  object ToolCall extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[models] def many(count: Count): Boolean = unwrap(count) > 1

  type Tokens = Tokens.T
  object Tokens extends Newtype[Long, Pure]

  type Usd = Usd.T
  object Usd extends Newtype[BigDecimal, Pure]:
    private[models] def text(usd: Usd): String = unwrap(usd).underlying.stripTrailingZeros.toPlainString
    def markdown(usd: Usd): Markdown = Markdown.lines(Vector(s"${text(usd)} USD"))

  type Millis = Millis.T
  object Millis extends Newtype[Long, Pure]

  enum Matches derives CanEqual:
    case Matches, Differs

  enum Finish derives CanEqual:
    case Answered, IterationLimit, TokenLimit, Forced

  @encodedName("ProbeAnswer")
  final case class Answer(citekey: Citekey, title: Title, year: Option[Year])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ProbeUsage")
  final case class Usage(input: Tokens, output: Tokens, cacheRead: Tokens, cacheWrite: Tokens)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    @encodedName("ProbeRequest")
    final case class Probe(citekey: Citekey, model: Option[ModelsInfo.Model])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

  type Probe = Asked.Probe

  def markdown(probe: ProbeInfo): Markdown =
    val verdict =
      if probe.answer.isEmpty then
        "**no typed answer**" + (if probe.problems.isEmpty then ""
                                 else s": ${probe.problems.map(_.shown).mkString("; ")}")
      else if probe.problems.nonEmpty then s"answer is **incomplete**: ${probe.problems.map(_.shown).mkString("; ")}"
      else if probe.matchesRecord == Matches.Matches then "answer **matches** the record"
      else "answer does **not** match the record"
    val tries = if Count.many(probe.attempts) then s" · ${probe.attempts.shown} attempts" else ""
    val cost = probe.costUsd.fold(" · unpriced")(usd => s" · ${Usd.text(usd)} USD")
    val tokens = s"${probe.usage.input.shown} in / ${probe.usage.output.shown} out tokens"
    Markdown.lines(
      Vector(
        s"# Probe — ${probe.model.shown}",
        "",
        s"$verdict$tries · ${probe.iterations.shown} iteration(s) · ${finished(probe.finish)} · " +
          s"${probe.millis.shown} ms · $tokens$cost",
        ""
      ) ++
        (if probe.toolCalls.isEmpty then Vector("No tool was called.")
         else probe.toolCalls.map(call => s"- tool: `${call.shown}`")) ++
        Vector("", "```json", probe.rawAnswer.shown, "```")
    )

  private def finished(finish: Finish): String = finish match
    case Finish.Answered       => "answered"
    case Finish.IterationLimit => "iteration limit"
    case Finish.TokenLimit     => "token limit"
    case Finish.Forced         => "stopped"
